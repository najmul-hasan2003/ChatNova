package com.example.chatnova.data.model

import androidx.annotation.Keep

@Keep
data class PresenceStatus(
    val online: Boolean = false,
    val lastSeen: Long = 0L,
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true
)
