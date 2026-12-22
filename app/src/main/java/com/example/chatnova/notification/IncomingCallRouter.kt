package com.example.chatnova.notification

import android.content.Context
import android.content.Intent
import com.example.chatnova.data.call.CallSession
import com.example.chatnova.ui.call.CallActivity

/**
 * Routes FCM data forwarded through the launcher into the incoming-call screen.
 */
object IncomingCallRouter {

    fun createIntent(context: Context, source: Intent): Intent? {
        val messageType = source.getStringExtra("type")
        val callId = (
            source.getStringExtra("callId")
                ?: source.getStringExtra("call_id")
            )?.trim().orEmpty()
        val callerUid = (
            source.getStringExtra("callerUid")
                ?: source.getStringExtra("otherUid")
            )?.trim().orEmpty()

        if (callId.isBlank() || callerUid.isBlank()) return null
        if (!messageType.isNullOrBlank() && messageType != "CHATNOVA_CALL") return null

        val callerName = (
            source.getStringExtra("callerName")
                ?: source.getStringExtra("senderName")
                ?: source.getStringExtra("title")
            )?.takeIf(String::isNotBlank) ?: "ChatNova User"

        val callType = source.getStringExtra("callType")
            ?.uppercase()
            ?.takeIf { it == CallSession.TYPE_AUDIO || it == CallSession.TYPE_VIDEO }
            ?: CallSession.TYPE_AUDIO

        val action = (
            source.getStringExtra("callAction")
                ?: source.getStringExtra("action")
            )?.uppercase()
        val shouldAccept = action == "ACCEPT" ||
            source.getBooleanExtra(CallActivity.EXTRA_NOTIFICATION_ACCEPT, false) ||
            source.getStringExtra(CallActivity.EXTRA_NOTIFICATION_ACCEPT)
                .equals("true", ignoreCase = true)
        val shouldDecline = action == "DECLINE" ||
            source.getBooleanExtra(CallActivity.EXTRA_NOTIFICATION_DECLINE, false) ||
            source.getStringExtra(CallActivity.EXTRA_NOTIFICATION_DECLINE)
                .equals("true", ignoreCase = true)

        return Intent(context, CallActivity::class.java).apply {
            putExtra(CallActivity.EXTRA_IS_CALLER, false)
            putExtra(CallActivity.EXTRA_CALL_ID, callId)
            putExtra(CallActivity.EXTRA_OTHER_UID, callerUid)
            putExtra(CallActivity.EXTRA_OTHER_NAME, callerName)
            putExtra(CallActivity.EXTRA_CALL_TYPE, callType)
            if (shouldAccept) putExtra(CallActivity.EXTRA_NOTIFICATION_ACCEPT, true)
            if (shouldDecline) putExtra(CallActivity.EXTRA_NOTIFICATION_DECLINE, true)
        }
    }
}
