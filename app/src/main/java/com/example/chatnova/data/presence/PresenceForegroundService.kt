package com.example.chatnova.data.presence

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.chatnova.R
import com.example.chatnova.notification.NotificationChannelManager
import com.example.chatnova.ui.home.HomeActivity
import com.google.firebase.auth.FirebaseAuth

/**
 * Keeps Firebase Realtime Database presence connected while a signed-in user
 * leaves the app UI. Android requires an ongoing foreground-service notification.
 */
class PresenceForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        NotificationChannelManager.create(this)
        startAsForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            PresenceManager.stop()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        PresenceManager.start(uid)
        return START_STICKY
    }

    private fun startAsForeground() {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, HomeActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            NotificationChannelManager.PRESENCE_CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("ChatNova stays available while you are signed in")
            .setContentIntent(openAppIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()

        val foregroundServiceType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            foregroundServiceType
        )
    }

    override fun onDestroy() {
        PresenceManager.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ChatNovaPresence"
        private const val NOTIFICATION_ID = 4201

        fun start(context: Context) {
            val intent = Intent(context, PresenceForegroundService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (exception: IllegalStateException) {
                // Android may reject starting a foreground service from a
                // background-only launch. Keep presence for as long as this
                // process remains alive in that case.
                Log.w(TAG, "Foreground presence service could not start", exception)
                FirebaseAuth.getInstance().currentUser?.uid?.let(PresenceManager::start)
            } catch (exception: SecurityException) {
                Log.w(TAG, "Foreground presence service permission was unavailable", exception)
                FirebaseAuth.getInstance().currentUser?.uid?.let(PresenceManager::start)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PresenceForegroundService::class.java))
        }
    }
}
