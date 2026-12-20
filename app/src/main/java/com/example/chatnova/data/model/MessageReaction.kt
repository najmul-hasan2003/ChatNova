package com.example.chatnova.data.model

import androidx.annotation.Keep

@Keep
data class MessageReaction(
    val userId: String = "",
    val emoji: String = "",
    val timestamp: Long = 0L
)