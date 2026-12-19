package com.example.chatnova.data.model

data class ChatUser(
    val uid: String = "",
    val name: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val createdAt: Long = 0L
)
