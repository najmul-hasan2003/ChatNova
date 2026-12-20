package com.example.chatnova.ui.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import com.example.chatnova.R
import com.example.chatnova.data.call.CallRepository
import com.example.chatnova.data.call.CallSession
import com.example.chatnova.ui.home.HomeActivity
import com.example.chatnova.webrtc.WebRtcCallClient
import com.google.firebase.firestore.ListenerRegistration

class CallForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "ongoing_call"
        private const val NOTIFICATION_ID = 4101
        private const val END_CALL_REQUEST_CODE = 4102
        private const val EXTRA_VIDEO = "video"
        private const val EXTRA_OTHER_NAME = "otherName"
        private const val EXTRA_CALL_ID = "callId"
        private const val EXTRA_OTHER_UID = "otherUid"
        private const val EXTRA_IS_CALLER = "isCaller"
        private const val ACTION_END_CALL = "com.example.chatnova.action.END_CALL"
        private const val ACTION_SCREEN_SHARE_MODE = "com.example.chatnova.action.SCREEN_SHARE_MODE"
        private const val EXTRA_SCREEN_SHARE = "screenShare"

        @Suppress("StaticFieldLeak")
        @Volatile
        private var retainedCallClient: WebRtcCallClient? = null

        fun retainClient(client: WebRtcCallClient) {
            retainedCallClient = client
        }

        fun releaseRetainedClient() {
            retainedCallClient?.release()
            retainedCallClient = null
        }

        fun reattachRetainedClient(
            listener: WebRtcCallClient.Listener,
            localView: android.view.SurfaceView?,
            remoteView: android.view.SurfaceView?
        ): WebRtcCallClient? {
            val client = retainedCallClient ?: return null
            return client.takeIf { it.reattachUi(listener, localView as? org.webrtc.SurfaceViewRenderer,
                remoteView as? org.webrtc.SurfaceViewRenderer) }
        }

        fun start(
            context: Context,
            isVideo: Boolean,
            otherName: String,
            otherUid: String,
            isCaller: Boolean,
            callId: String = ""
        ) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                putExtra(EXTRA_VIDEO, isVideo)
                putExtra(EXTRA_OTHER_NAME, otherName)
                putExtra(EXTRA_OTHER_UID, otherUid)
                putExtra(EXTRA_IS_CALLER, isCaller)
                putExtra(EXTRA_CALL_ID, callId)
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallForegroundService::class.java))
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }

        fun setScreenShareMode(context: Context, enabled: Boolean) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_SCREEN_SHARE_MODE
                putExtra(EXTRA_SCREEN_SHARE, enabled)
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }

    private var activeCallId = ""
    private var callStatusListener: ListenerRegistration? = null
    private var activeIsVideo = false
    private var screenShareActive = false
    private var activeOtherName = ""
    private var activeOtherUid = ""
    private var activeIsCaller = false

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Ongoing calls",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_CALL) {
            if (activeCallId.isNotBlank()) {
                CallRepository().updateCallStatus(
                    activeCallId,
                    CallSession.STATUS_ENDED
                )
            }
            stopCallService()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_SCREEN_SHARE_MODE) {
            screenShareActive = intent.getBooleanExtra(EXTRA_SCREEN_SHARE, false)
        } else {
            activeIsVideo = intent?.getBooleanExtra(EXTRA_VIDEO, false) == true
            activeOtherName = intent?.getStringExtra(EXTRA_OTHER_NAME).orEmpty()
            activeOtherUid = intent?.getStringExtra(EXTRA_OTHER_UID).orEmpty()
            activeIsCaller = intent?.getBooleanExtra(EXTRA_IS_CALLER, false) == true
        }
        val isVideo = activeIsVideo
        val otherName = activeOtherName
        val callId = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        if (callId.isNotBlank()) {
            activeCallId = callId
            watchCallEnd(callId)
        }

        val homeIntent = Intent(this, CallActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(CallActivity.EXTRA_IS_CALLER, activeIsCaller)
            putExtra(CallActivity.EXTRA_CALL_ID, activeCallId)
            putExtra(CallActivity.EXTRA_OTHER_UID, activeOtherUid)
            putExtra(CallActivity.EXTRA_OTHER_NAME, activeOtherName)
            putExtra(CallActivity.EXTRA_CALL_TYPE, if (activeIsVideo) CallSession.TYPE_VIDEO else CallSession.TYPE_AUDIO)
            putExtra(CallActivity.EXTRA_RESTORE_ACTIVE_CALL, true)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            homeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val endIntent = Intent(this, CallForegroundService::class.java).apply {
            action = ACTION_END_CALL
        }
        val endPendingIntent = PendingIntent.getService(
            this,
            END_CALL_REQUEST_CODE,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_video)
            .setContentTitle(if (isVideo) "Video call in progress" else "Call in progress")
            .setContentText(
                if (otherName.isBlank()) "Call continues in background" else "With $otherName · running in background"
            )
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_call_end, "End call", endPendingIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        val serviceType = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    (if (isVideo) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or
                    (if (screenShareActive) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                (if (isVideo) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or
                    (if (screenShareActive) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            }
            else -> 0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        return START_NOT_STICKY
    }

    private fun watchCallEnd(callId: String) {
        if (activeCallId == callId && callStatusListener != null) return

        callStatusListener?.remove()
        activeCallId = callId
        callStatusListener = CallRepository().listenCall(
            callId = callId,
            onCallUpdated = { session ->
                val status = session?.status
                if (
                    status == CallSession.STATUS_ENDED ||
                    status == CallSession.STATUS_REJECTED ||
                    status == CallSession.STATUS_MISSED ||
                    status == CallSession.STATUS_BUSY
                ) {
                    stopCallService()
                }
            },
            onError = { error ->
                Log.e("ChatNovaCallService", "Call status listener failed: $error")
            }
        )
    }

    private fun stopCallService() {
        callStatusListener?.remove()
        callStatusListener = null
        releaseRetainedClient()
        stopForeground(true)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        callStatusListener?.remove()
        callStatusListener = null
        releaseRetainedClient()
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
