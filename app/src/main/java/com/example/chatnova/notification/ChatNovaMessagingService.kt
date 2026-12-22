package com.example.chatnova.notification

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.example.chatnova.LocalFeaturePreferences
import androidx.core.content.ContextCompat
import com.example.chatnova.ui.call.CallActivity
import com.example.chatnova.ui.home.HomeActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class ChatNovaMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)

        FcmTokenManager.saveNewToken(
            applicationContext,
            token
        )
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val data = message.data

        when (data["type"]) {

            "CHATNOVA_CALL" -> {
                showIncomingCallNotification(data, message)
            }

            "CHATNOVA_CALL_STATUS" -> {
                showCallStatusNotification(data, message)
            }

            else -> {
                if (LocalFeaturePreferences.muteMessageNotifications(this)) return

                val hidePreview =
                    LocalFeaturePreferences.hideNotificationPreview(this)
                val title = if (hidePreview) {
                    "ChatNova"
                } else {
                    message.notification?.title
                        ?: data["title"]
                        ?: data["senderName"]
                        ?: "ChatNova"
                }
                val body = if (hidePreview) {
                    "New message"
                } else {
                    message.notification?.body
                        ?: data["body"]
                        ?: "You have a new message."
                }

                showMessageNotification(title, body)
            }
        }
    }

    private fun hasNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
    }

    private fun showMessageNotification(
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission()) return

        NotificationChannelManager.create(this)

        val intent = Intent(
            this,
            HomeActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            NotificationChannelManager.CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(body)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        getSystemService(NotificationManager::class.java)
            .notify(System.currentTimeMillis().toInt(), notification)
    }

    private fun showIncomingCallNotification(
        data: Map<String, String>,
        message: RemoteMessage
    ) {
        if (!hasNotificationPermission()) return

        val callId = data["callId"].orEmpty()
        val callerUid = data["callerUid"].orEmpty()
        val callerName = data["callerName"] ?: "ChatNova User"
        val callType = data["callType"] ?: "AUDIO"

        if (callId.isBlank() || callerUid.isBlank()) return

        // Do not show the sender's own call as an incoming call on another
        // device signed in to the same account.
        if (FirebaseAuth.getInstance().currentUser?.uid == callerUid) {
            getSystemService(NotificationManager::class.java)
                .cancel(callId.hashCode())
            return
        }

        NotificationChannelManager.create(this)

        val title = message.notification?.title
            ?: if (callType == "VIDEO") {
                "Incoming Video Call"
            } else {
                "Incoming Audio Call"
            }

        val body = message.notification?.body
            ?: "$callerName is calling you"

        val intent = Intent(
            this,
            CallActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP

            putExtra(CallActivity.EXTRA_IS_CALLER, false)
            putExtra(CallActivity.EXTRA_CALL_ID, callId)
            putExtra(CallActivity.EXTRA_OTHER_UID, callerUid)
            putExtra(CallActivity.EXTRA_OTHER_NAME, callerName)
            putExtra(CallActivity.EXTRA_CALL_TYPE, callType)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val acceptIntent = Intent(intent).putExtra(CallActivity.EXTRA_NOTIFICATION_ACCEPT, true)
        val acceptPendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode() + 1,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declineIntent = Intent(intent).putExtra(CallActivity.EXTRA_NOTIFICATION_DECLINE, true)
        val declinePendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode() + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(
            this,
            NotificationChannelManager.CALL_CHANNEL_ID
        )
            .setSmallIcon(com.example.chatnova.R.drawable.ic_call_audio)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(true)
            .setFullScreenIntent(pendingIntent, true)
            .setContentIntent(pendingIntent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val caller = Person.Builder()
                .setName(callerName)
                .setImportant(true)
                .build()
            builder.setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    caller,
                    declinePendingIntent,
                    acceptPendingIntent
                ).setIsVideo(callType == "VIDEO")
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val notification = builder.build()

        getSystemService(NotificationManager::class.java)
            .notify(callId.hashCode(), notification)
    }

    private fun showCallStatusNotification(
        data: Map<String, String>,
        message: RemoteMessage
    ) {
        val status = data["status"]?.trim().orEmpty()
        val callId = data["callId"].orEmpty()
        val manager = getSystemService(NotificationManager::class.java)
        val normalizedStatus = status.uppercase()

        // Any status update ends the incoming-call alert. Only missed/rejected/busy
        // should create a follow-up notification; a normal hang-up stays silent.
        if (callId.isNotBlank() && normalizedStatus in setOf("ACCEPTED", "ENDED", "REJECTED", "MISSED", "BUSY")) {
            manager.cancel(callId.hashCode())
        }
        if (normalizedStatus == "ENDED" || normalizedStatus == "ACCEPTED") return
        if (normalizedStatus !in setOf("REJECTED", "MISSED", "BUSY")) return
        if (!hasNotificationPermission()) return

        val title = message.notification?.title ?: "ChatNova Call"
        val body = message.notification?.body ?: status

        NotificationChannelManager.create(this)

        val intent = Intent(
            this,
            HomeActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode() + 10,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            NotificationChannelManager.CALL_CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        getSystemService(NotificationManager::class.java)
            .notify(callId.hashCode() + 10, notification)
    }
}
