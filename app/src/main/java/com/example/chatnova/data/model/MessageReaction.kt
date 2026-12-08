package com.example.chatnova.data.model

data class MessageReaction(
    val userId: String = "",
    val emoji: String = "",
    val timestamp: Long = 0L
)