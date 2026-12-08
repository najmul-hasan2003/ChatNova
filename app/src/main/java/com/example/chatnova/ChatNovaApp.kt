package com.example.chatnova

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.notification.FcmTokenManager
import com.example.chatnova.notification.NotificationChannelManager
import com.google.firebase.auth.FirebaseAuth

class ChatNovaApp : Application(), DefaultLifecycleObserver {

    private lateinit var auth: FirebaseAuth
    private var isForeground = false

    private val authListener =
        FirebaseAuth.AuthStateListener {
            updatePresence()
            FcmTokenManager.syncCurrentUser(applicationContext)
        }

    override fun onCreate() {
        super<Application>.onCreate()

        // Create notification channel before receiving FCM messages
        NotificationChannelManager.create(this)

        auth = FirebaseAuth.getInstance()
        auth.addAuthStateListener(authListener)

        ProcessLifecycleOwner.get()
            .lifecycle
            .addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        isForeground = true
        updatePresence()
    }

    override fun onStop(owner: LifecycleOwner) {
        isForeground = false
        PresenceManager.stop()
    }

    private fun updatePresence() {

        if (!::auth.isInitialized) return

        val uid = auth.currentUser?.uid

        if (isForeground && uid != null) {
            PresenceManager.start(uid)
        } else {
            PresenceManager.stop()
        }
    }

    override fun onTerminate() {

        if (::auth.isInitialized) {
            auth.removeAuthStateListener(authListener)
        }

        PresenceManager.stop()

        super<Application>.onTerminate()
    }
}
