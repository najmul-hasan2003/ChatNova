package com.example.chatnova.ui.profile

import com.example.chatnova.ThemePalette

import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.chatnova.data.network.CloudinaryUploader
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.databinding.ActivityProfileBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.launch

class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding
    private val userRepository = UserRepository()
    private val auth = FirebaseAuth.getInstance()
    private var currentUid = ""
    private var selectedPhotoUrl: String = ""

    private val imagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { uploadProfileImage(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemePalette.apply(this, binding.root)
        setupBioEditor()

        val currentUser = auth.currentUser
        if (currentUser == null) {
            finish()
            return
        }

        currentUid = currentUser.uid

        binding.tvProfileEmail.text = currentUser.email ?: "—"
        binding.tvProfileUid.text = currentUser.uid
        updateProfileInitial(currentUser.displayName.orEmpty())

        loadProfile()

        binding.layoutAvatarContainer.setOnClickListener {
            imagePickerLauncher.launch("image/*")
        }

        binding.btnChangePhoto.setOnClickListener {
            imagePickerLauncher.launch("image/*")
        }

        binding.btnSaveProfile.setOnClickListener {
            saveProfile()
        }

        binding.btnBackHome.setOnClickListener {
            finish()
        }
    }

    private fun loadProfile() {
        binding.progressProfile.visibility = View.VISIBLE
        binding.btnSaveProfile.isEnabled = false

        userRepository.getUserProfile(
            uid = currentUid,
            onSuccess = { profile ->
                runOnUiThread {
                    binding.progressProfile.visibility = View.GONE
                    binding.btnSaveProfile.isEnabled = true

                    val profileName = profile?.name
                        ?.takeIf { it.isNotBlank() }
                        ?: auth.currentUser?.displayName.orEmpty()
                    binding.etProfileName.setText(profileName)
                    binding.etProfileBio.setText(profile?.bio.orEmpty())
                    updateProfileInitial(profileName)

                    val photoUrl = profile?.photoUrl
                        ?.takeIf { it.isNotBlank() }
                        ?: auth.currentUser?.photoUrl?.toString().orEmpty()

                    if (photoUrl.isNotBlank()) {
                        displayProfileImage(photoUrl)
                    }
                }
            },
            onError = { error ->
                runOnUiThread {
                    binding.progressProfile.visibility = View.GONE
                    binding.btnSaveProfile.isEnabled = true

                    binding.etProfileName.setText(
                        auth.currentUser?.displayName ?: ""
                    )

                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun uploadProfileImage(imageUri: Uri) {
        binding.progressProfile.visibility = View.VISIBLE
        binding.btnSaveProfile.isEnabled = false
        binding.btnChangePhoto.isEnabled = false

        lifecycleScope.launch {
            CloudinaryUploader.uploadImage(
                context = this@ProfileActivity,
                imageUri = imageUri,
                onSuccess = { uploadedUrl ->
                    selectedPhotoUrl = uploadedUrl
                    displayProfileImage(uploadedUrl)
                    saveProfileImageToBackend(uploadedUrl)
                },
                onError = { errorMsg ->
                    binding.progressProfile.visibility = View.GONE
                    binding.btnSaveProfile.isEnabled = true
                    binding.btnChangePhoto.isEnabled = true
                    Toast.makeText(
                        this@ProfileActivity,
                        "Image upload failed: $errorMsg",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    private fun displayProfileImage(url: String) {
        binding.ivProfileImage.visibility = View.VISIBLE
        binding.tvProfileInitial.visibility = View.GONE

        Glide.with(this)
            .load(url)
            .circleCrop()
            .into(binding.ivProfileImage)
    }

    private fun saveProfileImageToBackend(url: String) {
        userRepository.updateUserProfileImage(
            uid = currentUid,
            photoUrl = url,
            onSuccess = {
                val currentUser = auth.currentUser
                if (currentUser != null) {
                    val request = UserProfileChangeRequest.Builder()
                        .setPhotoUri(Uri.parse(url))
                        .build()
                    currentUser.updateProfile(request)
                }
                binding.progressProfile.visibility = View.GONE
                binding.btnSaveProfile.isEnabled = true
                binding.btnChangePhoto.isEnabled = true
                Toast.makeText(this, "Profile picture updated successfully!", Toast.LENGTH_SHORT).show()
            },
            onError = { error ->
                binding.progressProfile.visibility = View.GONE
                binding.btnSaveProfile.isEnabled = true
                binding.btnChangePhoto.isEnabled = true
                Toast.makeText(this, "Failed to save photo URL: $error", Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun saveProfile() {
        val newName = binding.etProfileName.text.toString().trim()

        if (newName.isEmpty()) {
            binding.etProfileName.error = "Enter your name"
            return
        }

        if (newName.length < 2) {
            binding.etProfileName.error = "Name must contain at least 2 characters"
            return
        }

        val bio = binding.etProfileBio.text.toString().trim()
        if (countWords(bio) > MAX_BIO_WORDS) {
            binding.etProfileBio.error = "Bio can contain up to $MAX_BIO_WORDS words."
            return
        }

        binding.progressProfile.visibility = View.VISIBLE
        binding.btnSaveProfile.isEnabled = false

        userRepository.updateUserProfileDetails(
            uid = currentUid,
            name = newName,
            bio = bio,
            onSuccess = {
                val currentUser = auth.currentUser
                if (currentUser == null) {
                    finishSaving(false, "Profile saved, but login session was lost.")
                    return@updateUserProfileDetails
                }

                val requestBuilder = UserProfileChangeRequest.Builder()
                    .setDisplayName(newName)

                if (selectedPhotoUrl.isNotBlank()) {
                    requestBuilder.setPhotoUri(Uri.parse(selectedPhotoUrl))
                }

                currentUser.updateProfile(requestBuilder.build())
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            finishSaving(true, "Profile updated successfully!")
                        } else {
                            finishSaving(true, "Firestore updated. Authentication name may need refreshing.")
                        }
                    }
            },
            onError = { error ->
                finishSaving(false, error)
            }
        )
    }

    private fun setupBioEditor() {
        val wordLimitFilter = InputFilter { source, start, end, dest, dstart, dend ->
            val candidate = buildString {
                append(dest, 0, dstart)
                append(source, start, end)
                append(dest, dend, dest.length)
            }
            if (countWords(candidate) > MAX_BIO_WORDS) "" else null
        }
        binding.etProfileBio.filters =
            binding.etProfileBio.filters + wordLimitFilter

        binding.etProfileBio.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                text: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) = Unit

            override fun onTextChanged(
                text: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {
                val words = countWords(text?.toString().orEmpty())
                binding.tvProfileBioWordCount.text = "$words / $MAX_BIO_WORDS words"
            }

            override fun afterTextChanged(editable: Editable?) = Unit
        })
    }

    private fun countWords(text: String): Int =
        text.trim()
            .takeIf(String::isNotEmpty)
            ?.split(Regex("\\s+"))
            ?.count(String::isNotBlank)
            ?: 0

    private fun updateProfileInitial(name: String) {
        binding.tvProfileInitial.text = name.trim()
            .firstOrNull()
            ?.uppercaseChar()
            ?.toString() ?: "U"
    }

    private companion object {
        const val MAX_BIO_WORDS = 150
    }

    private fun finishSaving(success: Boolean, message: String) {
        runOnUiThread {
            binding.progressProfile.visibility = View.GONE
            binding.btnSaveProfile.isEnabled = true

            Toast.makeText(this, message, Toast.LENGTH_LONG).show()

            if (success) {
                val savedName = binding.etProfileName.text.toString().trim()
                binding.etProfileName.setText(savedName)
                updateProfileInitial(savedName)
            }
        }
    }
}
