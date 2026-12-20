package com.example.chatnova.data.repository

import com.example.chatnova.data.model.ChatUser
import com.google.firebase.firestore.FirebaseFirestore

class UserRepository {

    private val firestore = FirebaseFirestore.getInstance()

    fun saveUserProfile(
        user: ChatUser,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val profile = hashMapOf(
            "uid" to user.uid,
            "name" to user.name,
            "email" to user.email,
            "photoUrl" to user.photoUrl,
            "createdAt" to user.createdAt,
            "bio" to user.bio
        )

        firestore.collection("users")
            .document(user.uid)
            .set(profile)
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage
                        ?: "Profile save failed."
                )
            }
    }

    fun getUsers(
        currentUid: String,
        onSuccess: (List<ChatUser>) -> Unit,
        onError: (String) -> Unit
    ) {
        firestore.collection("users")
            .get()
            .addOnSuccessListener { result ->

                val users = result.documents.mapNotNull { document ->
                    document.toObject(ChatUser::class.java)
                }.filter { user ->
                    user.uid != currentUid
                }

                onSuccess(users)
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage
                        ?: "Unable to load users."
                )
            }
    }

    fun getUserProfile(
        uid: String,
        onSuccess: (ChatUser?) -> Unit,
        onError: (String) -> Unit
    ) {
        firestore.collection("users")
            .document(uid)
            .get()
            .addOnSuccessListener { document ->
                onSuccess(document.toObject(ChatUser::class.java))
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage ?: "Unable to load profile."
                )
            }
    }

    fun updateUserProfileDetails(
        uid: String,
        name: String,
        bio: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanName = name.trim()
        val cleanBio = bio.trim()
        val wordCount = cleanBio.split(Regex("\\s+")).count { it.isNotBlank() }

        if (cleanName.isEmpty() || cleanName.length > 80) {
            onError("Name must contain 1 to 80 characters.")
            return
        }
        if (wordCount > 150) {
            onError("Bio can contain up to 150 words.")
            return
        }

        firestore.collection("users")
            .document(uid)
            .update(mapOf("name" to cleanName, "bio" to cleanBio))
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { exception ->
                onError(exception.localizedMessage ?: "Profile update failed.")
            }
    }

    fun updateUserName(
        uid: String,
        name: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanName = name.trim()

        if (cleanName.isEmpty() || cleanName.length > 80) {
            onError("Name must contain 1 to 80 characters.")
            return
        }

        firestore.collection("users")
            .document(uid)
            .update("name", cleanName)
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage ?: "Name update failed."
                )
            }
    }

    fun updateUserProfileImage(
        uid: String,
        photoUrl: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        firestore.collection("users")
            .document(uid)
            .update("photoUrl", photoUrl)
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage ?: "Photo update failed."
                )
            }
    }
}
