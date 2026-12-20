package com.example.chatnova.data.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class TypingRepository {

    private val firestore = FirebaseFirestore.getInstance()

    private fun typingRef(chatId: String, uid: String) =
        firestore.collection("chats")
            .document(chatId)
            .collection("typing")
            .document(uid)

    fun setTypingStatus(
        chatId: String,
        uid: String,
        isTyping: Boolean
    ) {
        if (chatId.isBlank() || uid.isBlank()) return
        typingRef(chatId, uid).set(
            mapOf(
                "isTyping" to isTyping,
                "updatedAt" to System.currentTimeMillis()
            )
        )
    }

    fun listenTypingStatus(
        chatId: String,
        otherUid: String,
        onTypingChanged: (Boolean) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration =
        typingRef(chatId, otherUid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                onError(error.localizedMessage ?: "Typing status listener failed.")
                return@addSnapshotListener
            }
            onTypingChanged(snapshot?.getBoolean("isTyping") ?: false)
        }

    fun removeTypingListener(listener: ListenerRegistration) {
        listener.remove()
    }

    fun clearTypingStatus(
        chatId: String,
        uid: String
    ) {
        if (chatId.isBlank() || uid.isBlank()) return
        typingRef(chatId, uid).set(
            mapOf(
                "isTyping" to false,
                "updatedAt" to System.currentTimeMillis()
            )
        )
    }
}
