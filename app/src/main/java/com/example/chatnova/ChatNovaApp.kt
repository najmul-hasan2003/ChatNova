package com.example.chatnova

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.chatnova.data.presence.PresenceForegroundService
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.notification.FcmTokenManager
import com.example.chatnova.notification.NotificationChannelManager
import com.google.firebase.auth.FirebaseAuth

class ChatNovaApp : Application() {

    private lateinit var auth: FirebaseAuth

    private val authListener =
        FirebaseAuth.AuthStateListener {
            updatePresence()
            FcmTokenManager.syncCurrentUser(applicationContext)
        }

    override fun onCreate() {
        super<Application>.onCreate()

        val savedTheme = getSharedPreferences("appearance", MODE_PRIVATE)
            .getString("theme_mode", "system")
        AppCompatDelegate.setDefaultNightMode(
            when (savedTheme) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )

        // Create notification channel before receiving FCM messages
        NotificationChannelManager.create(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            AppLockLifecycleObserver(this)
        )

        auth = FirebaseAuth.getInstance()
        auth.addAuthStateListener(authListener)

    }

    private fun updatePresence() {
        if (!::auth.isInitialized) return

        val uid = auth.currentUser?.uid
        if (uid != null) {
            PresenceForegroundService.start(applicationContext)
        } else {
            PresenceManager.stop()
            PresenceForegroundService.stop(applicationContext)
        }
    }

    override fun onTerminate() {

        if (::auth.isInitialized) {
            auth.removeAuthStateListener(authListener)
        }

        PresenceManager.stop()
        PresenceForegroundService.stop(applicationContext)

        super<Application>.onTerminate()
    }
}
