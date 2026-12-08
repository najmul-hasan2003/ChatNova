package com.example.chatnova.data.model


data class User(
    val uid: String = "",
    val name: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val bio: String = "",
    val online: Boolean = false
)
