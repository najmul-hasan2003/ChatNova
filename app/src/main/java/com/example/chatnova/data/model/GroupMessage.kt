package com.example.chatnova.data.model

data class GroupMessage(
    val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val timestamp: Long = 0L,
    val edited: Boolean = false,
    val editedAt: Long = 0L
)
