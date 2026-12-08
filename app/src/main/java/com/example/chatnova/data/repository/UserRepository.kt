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
            "createdAt" to user.createdAt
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

    fun updateUserName(
        uid: String,
        name: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanName = name.trim()

        if (cleanName.isEmpty()) {
            onError("Name cannot be empty.")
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
}
