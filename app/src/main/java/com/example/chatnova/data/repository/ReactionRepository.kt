package com.example.chatnova.data.repository

import com.example.chatnova.data.model.MessageReaction
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

class ReactionRepository {

    private val db = FirebaseFirestore.getInstance()

    private fun reactionRef(chatId: String, messageId: String) =
        db.collection("chats")
            .document(chatId)
            .collection("messages")
            .document(messageId)
            .collection("reactions")

    fun setReaction(
        chatId: String,
        messageId: String,
        userId: String,
        emoji: String,
        callback: (Boolean, String?) -> Unit
    ) {
        if (chatId.isBlank() || messageId.isBlank() || userId.isBlank()) {
            callback(false, "Invalid reaction information.")
            return
        }

        val ref = reactionRef(chatId, messageId).document(userId)

        if (emoji == "REMOVE") {
            ref.delete()
                .addOnSuccessListener {
                    callback(true, null)
                }
                .addOnFailureListener {
                    callback(false, it.localizedMessage ?: "Could not remove reaction.")
                }
            return
        }

        if (emoji.isBlank() || emoji.length > 8) {
            callback(false, "Invalid emoji.")
            return
        }

        val reaction = hashMapOf(
            "userId" to userId,
            "emoji" to emoji,
            "timestamp" to System.currentTimeMillis()
        )

        ref.set(reaction)
            .addOnSuccessListener {
                callback(true, null)
            }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not save reaction.")
            }
    }

    fun listenReactions(
        chatId: String,
        messageId: String,
        onChanged: (List<MessageReaction>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return reactionRef(chatId, messageId)
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    onError(error.localizedMessage ?: "Reaction listener error.")
                    return@addSnapshotListener
                }

                val reactions = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(MessageReaction::class.java)
                } ?: emptyList()

                onChanged(reactions)
            }
    }
}