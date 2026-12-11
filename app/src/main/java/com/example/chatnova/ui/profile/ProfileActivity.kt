package com.example.chatnova.ui.profile

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.chatnova.data.repository.UserRepository
import com.example.chatnova.databinding.ActivityProfileBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest

class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding

    private val userRepository = UserRepository()

    private val auth = FirebaseAuth.getInstance()

    private var currentUid = ""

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

        binding.tvProfileEmail.text = currentUser.email ?: ""

        loadProfile()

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

                    if (profile != null) {
                        binding.etProfileName.setText(profile.name)
                    } else {
                        binding.etProfileName.setText(
                            auth.currentUser?.displayName ?: ""
                        )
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

                    Toast.makeText(
                        this,
                        error,
                        Toast.LENGTH_LONG
                    ).show()
                }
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
            binding.etProfileName.error =
                "Name must contain at least 2 characters"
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
                    finishSaving(
                        false,
                        "Profile saved, but login session was lost."
                    )
                    return@updateUserName
                }

                val request = UserProfileChangeRequest.Builder()
                    .setDisplayName(newName)
                    .build()

                currentUser.updateProfile(request)
                    .addOnCompleteListener { task ->

                        if (task.isSuccessful) {
                            finishSaving(
                                true,
                                "Profile updated successfully!"
                            )
                        } else {
                            finishSaving(
                                true,
                                "Firestore updated. Authentication name may need refreshing."
                            )
                        }
                    }
            },
            onError = { error ->
                finishSaving(false, error)
            }
        )
    }

    private fun finishSaving(
        success: Boolean,
        message: String
    ) {
        runOnUiThread {
            binding.progressProfile.visibility = View.GONE
            binding.btnSaveProfile.isEnabled = true

            Toast.makeText(
                this,
                message,
                Toast.LENGTH_LONG
            ).show()

            if (success) {
                binding.etProfileName.setText(
                    binding.etProfileName.text.toString().trim()
                )
            }
        }
    }
}
