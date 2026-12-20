package com.example.chatnova.data.model

import androidx.annotation.Keep

@Keep
data class ChatMessage(
    val id: String = "",
    val senderId: String = "",
    val text: String = "",
    val timestamp: Long = 0L,

    // Delivery status
    val delivered: Boolean = false,
    val deliveredAt: Long = 0L,

    // Seen status
    val seen: Boolean = false,
    val seenAt: Long = 0L,

    // Edit status
    val edited: Boolean = false,
    val editedAt: Long = 0L,

    // Reply information
    val replyToMessageId: String = "",
    val replyToText: String = "",
    val replyToSenderId: String = "",

    // Forward information
    val forwarded: Boolean = false,
    val forwardedFromSenderId: String = "",

    // System and media message metadata.
    val messageType: String = "TEXT",
    val callType: String = "",
    val callDurationMs: Long = 0L,
    val callId: String = ""
)
