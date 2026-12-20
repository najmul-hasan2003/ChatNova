package com.example.chatnova.data.repository

import android.util.Log
import com.example.chatnova.data.model.ChatMessage
import com.example.chatnova.notification.NotificationRepository
import com.example.chatnova.notification.InAppNotificationRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ListenerRegistration

class ChatRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val inAppNotifications = InAppNotificationRepository()

    fun createChatId(firstUid: String, secondUid: String): String {
        val sortedUids = listOf(firstUid, secondUid).sorted()
        return "chat_${sortedUids[0]}_${sortedUids[1]}"
    }

    fun ensureChatExists(
        chatId: String,
        participants: List<String>,
        callback: (Boolean, String?) -> Unit
    ) {
        if (chatId.isBlank() || participants.size != 2 || participants.distinct().size != 2) {
            callback(false, "Invalid chat participants.")
            return
        }
        val sorted = participants.sorted()
        firestore.collection("chats").document(chatId).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    callback(true, null)
                } else {
                    firestore.collection("chats").document(chatId)
                        .set(
                            mapOf(
                                "participants" to sorted,
                                "createdAt" to System.currentTimeMillis()
                            )
                        )
                        .addOnSuccessListener { callback(true, null) }
                        .addOnFailureListener {
                            callback(false, it.localizedMessage ?: "Could not open chat.")
                        }
                }
            }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not open chat.")
            }
    }

    fun listenMessages(
        chatId: String,
        onMessages: (List<ChatMessage>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {

        return firestore.collection("chats")
            .document(chatId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->

                if (error != null) {
                    onError(error.localizedMessage ?: "Unable to load messages.")
                    return@addSnapshotListener
                }

                val messages = snapshot?.documents?.mapNotNull { document ->
                    document.toObject(ChatMessage::class.java)
                        ?.copy(id = document.id)
                } ?: emptyList()

                onMessages(messages)
            }
    }

    // Send normal, reply or forwarded message
    fun sendMessage(
        chatId: String,
        participants: List<String>,
        senderId: String,
        messageText: String,
        replyToMessageId: String = "",
        replyToText: String = "",
        replyToSenderId: String = "",
        forwarded: Boolean = false,
        forwardedFromSenderId: String = "",
        callback: (Boolean, String?) -> Unit
    ) {

        val text = messageText.trim()

        if (text.isEmpty()) {
            callback(false, "Message cannot be empty.")
            return
        }

        if (text.length > 4000) {
            callback(false, "Message is too long.")
            return
        }

        if (
            participants.size != 2 ||
            senderId !in participants ||
            chatId.isBlank()
        ) {
            callback(false, "Invalid chat participants.")
            return
        }

        if (replyToText.length > 500) {
            callback(false, "Reply preview is too long.")
            return
        }

        val chatRef = firestore.collection("chats")
            .document(chatId)

        fun saveMessage() {

            val message = hashMapOf(
                "senderId" to senderId,
                "text" to text,
                "timestamp" to System.currentTimeMillis(),

                "delivered" to false,
                "deliveredAt" to 0L,

                "seen" to false,
                "seenAt" to 0L,

                "replyToMessageId" to replyToMessageId,
                "replyToText" to replyToText.take(500),
                "replyToSenderId" to replyToSenderId,

                "forwarded" to forwarded,
                "forwardedFromSenderId" to forwardedFromSenderId
            )

            chatRef.collection("messages")
                .add(message)
                .addOnSuccessListener { messageDocument ->

                    val recipientUid = participants.firstOrNull { it != senderId }
                    if (!recipientUid.isNullOrBlank()) {
                        inAppNotifications.save(
                            recipientUid = recipientUid,
                            id = "message_${chatId}_${messageDocument.id}",
                            category = "NEW_MESSAGE",
                            actorUid = senderId,
                            relatedId = messageDocument.id,
                            chatId = chatId,
                            messageId = messageDocument.id,
                            title = "New message",
                            body = text
                        )
                    }

                    // Keep the existing authenticated backend push flow.
                    NotificationRepository.sendMessageNotification(
                        chatId = chatId,
                        messageId = messageDocument.id
                    )

                    callback(true, null)
                }
                .addOnFailureListener { exception ->

                    callback(
                        false,
                        exception.localizedMessage ?: "Message sending failed."
                    )
                }
        }

        chatRef.get()
            .addOnSuccessListener { document ->

                if (document.exists()) {

                    saveMessage()

                } else {

                    val chatData = hashMapOf(
                        "participants" to participants.sorted(),
                        "createdAt" to System.currentTimeMillis()
                    )

                    chatRef.set(chatData)
                        .addOnSuccessListener {
                            saveMessage()
                        }
                        .addOnFailureListener { exception ->

                            callback(
                                false,
                                exception.localizedMessage ?: "Could not create chat."
                            )
                        }
                }
            }
            .addOnFailureListener { exception ->

                callback(
                    false,
                    exception.localizedMessage ?: "Could not access chat."
                )
            }
    }

    fun sendCallLog(
        chatId: String,
        participants: List<String>,
        senderId: String,
        callId: String,
        callType: String,
        durationMs: Long,
        resultLabel: String,
        callback: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        if (chatId.isBlank() || senderId.isBlank() || callId.isBlank() || senderId !in participants) {
            callback(false, "Invalid call log information.")
            return
        }

        val chatRef = firestore.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document("call_$callId")
        val durationSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val text = if (durationSeconds > 0L) {
            "$resultLabel · ${durationSeconds / 60}:${(durationSeconds % 60).toString().padStart(2, '0')}"
        } else resultLabel

        val callMessage = hashMapOf<String, Any>(
            "senderId" to senderId,
            "text" to text,
            "timestamp" to System.currentTimeMillis(),
            "delivered" to false,
            "deliveredAt" to 0L,
            "seen" to false,
            "seenAt" to 0L,
            "messageType" to "CALL",
            "callType" to callType,
            "callDurationMs" to durationMs.coerceAtLeast(0L),
            "callId" to callId
        )

        fun saveCallLogMessage() {
            messageRef.get().addOnSuccessListener { existing ->
                if (existing.exists()) {
                    callback(true, null)
                } else {
                    messageRef.set(callMessage)
                        .addOnSuccessListener { callback(true, null) }
                        .addOnFailureListener {
                            callback(false, it.localizedMessage ?: "Could not save call log.")
                        }
                }
            }.addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not check call log.")
            }
        }

        chatRef.get()
            .addOnSuccessListener { chat ->
                if (chat.exists()) {
                    saveCallLogMessage()
                } else {
                    chatRef.set(
                        mapOf(
                            "participants" to participants.sorted(),
                            "createdAt" to System.currentTimeMillis()
                        )
                    ).addOnSuccessListener {
                        saveCallLogMessage()
                    }.addOnFailureListener {
                        callback(false, it.localizedMessage ?: "Could not create chat.")
                    }
                }
            }
            .addOnFailureListener {
                callback(false, it.localizedMessage ?: "Could not access chat.")
            }
    }

    // Edit own message
    fun editMessage(
        chatId: String,
        messageId: String,
        currentUid: String,
        newText: String,
        callback: (Boolean, String?) -> Unit
    ) {

        val text = newText.trim()

        if (text.isEmpty()) {
            callback(false, "Message cannot be empty.")
            return
        }

        if (text.length > 4000) {
            callback(false, "Message is too long.")
            return
        }

        if (chatId.isBlank() || messageId.isBlank() || currentUid.isBlank()) {
            callback(false, "Invalid message information.")
            return
        }

        val messageRef = firestore.collection("chats")
            .document(chatId)
            .collection("messages")
            .document(messageId)

        messageRef.update(
            mapOf(
                "text" to text,
                "edited" to true,
                "editedAt" to System.currentTimeMillis()
            )
        )
            .addOnSuccessListener {
                callback(true, null)
            }
            .addOnFailureListener { exception ->

                Log.e("ChatRepository", "Message edit failed", exception)

                callback(
                    false,
                    exception.localizedMessage ?: "Message edit failed."
                )
            }
    }

    // Delete own message
    fun deleteMessage(
        chatId: String,
        messageId: String,
        callback: (Boolean, String?) -> Unit
    ) {

        if (chatId.isBlank() || messageId.isBlank()) {
            callback(false, "Invalid message information.")
            return
        }

        firestore.collection("chats")
            .document(chatId)
            .collection("messages")
            .document(messageId)
            .delete()
            .addOnSuccessListener {
                callback(true, null)
            }
            .addOnFailureListener { exception ->

                Log.e("ChatRepository", "Message delete failed", exception)

                callback(
                    false,
                    exception.localizedMessage ?: "Message delete failed."
                )
            }
    }

    // Mark incoming messages as delivered
    fun markMessagesDelivered(
        chatId: String,
        currentUid: String
    ) {

        val messagesRef = firestore.collection("chats")
            .document(chatId)
            .collection("messages")

        messagesRef.get()
            .addOnSuccessListener { snapshot ->

                val currentTime = System.currentTimeMillis()

                snapshot.documents.forEach { document ->

                    val senderId = document.getString("senderId") ?: ""
                    val delivered = document.getBoolean("delivered") ?: false

                    if (senderId != currentUid && !delivered) {

                        document.reference.update(
                            mapOf(
                                "delivered" to true,
                                "deliveredAt" to currentTime
                            )
                        ).addOnFailureListener { exception ->

                            Log.e(
                                "ChatRepository",
                                "Delivery update failed",
                                exception
                            )
                        }
                    }
                }
            }
            .addOnFailureListener { exception ->

                Log.e(
                    "ChatRepository",
                    "Could not load messages for delivery",
                    exception
                )
            }
    }

    // Mark incoming messages as seen
    fun markMessagesSeen(
        chatId: String,
        currentUid: String
    ) {

        val messagesRef = firestore.collection("chats")
            .document(chatId)
            .collection("messages")

        messagesRef.get()
            .addOnSuccessListener { snapshot ->

                val currentTime = System.currentTimeMillis()

                snapshot.documents.forEach { document ->

                    val senderId = document.getString("senderId") ?: ""
                    val seen = document.getBoolean("seen") ?: false

                    if (senderId != currentUid && !seen) {

                        document.reference.update(
                            mapOf(
                                "delivered" to true,
                                "deliveredAt" to currentTime,
                                "seen" to true,
                                "seenAt" to currentTime
                            )
                        ).addOnFailureListener { exception ->

                            Log.e(
                                "ChatRepository",
                                "Seen update failed",
                                exception
                            )
                        }
                    }
                }
            }
            .addOnFailureListener { exception ->

                Log.e(
                    "ChatRepository",
                    "Could not load messages for seen status",
                    exception
                )
            }
    }
}
