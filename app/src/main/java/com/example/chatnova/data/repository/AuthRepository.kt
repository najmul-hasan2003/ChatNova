package com.example.chatnova.data.repository

import com.example.chatnova.data.model.ChatUser
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest

class AuthRepository {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val userRepository = UserRepository()

    fun login(
        email: String,
        password: String,
        callback: (Boolean, String?) -> Unit
    ) {
        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    callback(true, null)
                } else {
                    callback(
                        false,
                        task.exception?.localizedMessage
                            ?: "Login failed. Please try again."
                    )
                }
            }
    }

    fun signup(
        name: String,
        email: String,
        password: String,
        callback: (Boolean, String?) -> Unit
    ) {
        auth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->

                if (!task.isSuccessful) {
                    callback(
                        false,
                        task.exception?.localizedMessage
                            ?: "Signup failed. Please try again."
                    )
                    return@addOnCompleteListener
                }

                val firebaseUser = auth.currentUser

                if (firebaseUser == null) {
                    callback(
                        false,
                        "Account created, but user session was not found."
                    )
                    return@addOnCompleteListener
                }

                val profileUpdates =
                    UserProfileChangeRequest.Builder()
                        .setDisplayName(name)
                        .build()

                // Save the Firebase Auth display name first.
                firebaseUser.updateProfile(profileUpdates)
                    .addOnCompleteListener { profileTask ->

                        // Save the Firestore profile even if
                        // updating the Auth display name fails.
                        val chatUser = ChatUser(
                            uid = firebaseUser.uid,
                            name = name,
                            email = email,
                            createdAt = System.currentTimeMillis()
                        )

                        userRepository.saveUserProfile(
                            user = chatUser,
                            onSuccess = {
                                val message =
                                    if (profileTask.isSuccessful) {
                                        null
                                    } else {
                                        "Account created. Firestore profile saved, but Auth display name could not be updated."
                                    }

                                callback(true, message)
                            },
                            onError = { error ->
                                callback(
                                    true,
                                    "Account created, but Firestore profile could not be saved: $error"
                                )
                            }
                        )
                    }
            }
    }

    fun resetPassword(
        email: String,
        callback: (Boolean, String?) -> Unit
    ) {
        auth.sendPasswordResetEmail(email)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    callback(true, null)
                } else {
                    callback(
                        false,
                        task.exception?.localizedMessage
                            ?: "Password reset failed."
                    )
                }
            }
    }

    fun getCurrentUser() = auth.currentUser

    fun logout() {
        auth.signOut()
    }
}
