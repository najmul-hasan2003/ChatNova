package com.example.chatnova

object AppLockGuard {
    @Volatile
    var lockActivityActive: Boolean = false
}
