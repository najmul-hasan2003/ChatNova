package com.example.chatnova.data.model

import androidx.annotation.Keep

@Keep
data class GroupChat(
    val id: String = "",
    val name: String = "",
    val createdBy: String = "",
    val members: List<String> = emptyList(),
    val admins: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastMessage: String = "",
    val lastMessageAt: Long = 0L
)
