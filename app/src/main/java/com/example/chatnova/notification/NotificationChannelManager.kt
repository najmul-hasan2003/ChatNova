package com.example.chatnova.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object NotificationChannelManager {

    const val CHANNEL_ID = "chatnova_messages_v3"
    const val CALL_CHANNEL_ID = "chatnova_calls_v1"
    const val PRESENCE_CHANNEL_ID = "chatnova_presence_v1"

    private const val CHANNEL_NAME = "ChatNova Messages"
    private const val CALL_CHANNEL_NAME = "ChatNova Calls"
    private const val PRESENCE_CHANNEL_NAME = "ChatNova Presence"

    fun create(context: Context) {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(
            NotificationManager::class.java
        )

        // Message notification channel
        val messageSound = RingtoneManager.getDefaultUri(
            RingtoneManager.TYPE_NOTIFICATION
        )

        val messageAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val messageChannel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sound and vibration for ChatNova messages"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 200, 300)
            setSound(messageSound, messageAttributes)
        }

        // Incoming call notification channel
        val callSound = RingtoneManager.getDefaultUri(
            RingtoneManager.TYPE_RINGTONE
        )

        val callAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val callChannel = NotificationChannel(
            CALL_CHANNEL_ID,
            CALL_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Incoming audio and video calls"
            enableVibration(true)
            vibrationPattern = longArrayOf(
                0, 1000, 500, 1000, 500, 1000
            )
            setSound(callSound, callAttributes)
            lockscreenVisibility =
                android.app.Notification.VISIBILITY_PUBLIC
        }

        val presenceChannel = NotificationChannel(
            PRESENCE_CHANNEL_ID,
            PRESENCE_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps your ChatNova availability active while signed in"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        manager.createNotificationChannel(messageChannel)
        manager.createNotificationChannel(callChannel)
        manager.createNotificationChannel(presenceChannel)
    }
}
