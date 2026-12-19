package com.example.chatnova.ui.profile

import android.net.Uri
import android.os.Bundle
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

        binding.progressProfile.visibility = View.VISIBLE
        binding.btnSaveProfile.isEnabled = false

        userRepository.updateUserName(
            uid = currentUid,
            name = newName,
            onSuccess = {
                val currentUser = auth.currentUser
                if (currentUser == null) {
                    finishSaving(false, "Profile saved, but login session was lost.")
                    return@updateUserName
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

    private fun updateProfileInitial(name: String) {
        binding.tvProfileInitial.text = name.trim()
            .firstOrNull()
            ?.uppercaseChar()
            ?.toString() ?: "U"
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
