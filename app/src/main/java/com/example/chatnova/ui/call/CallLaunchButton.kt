package com.example.chatnova.ui.call

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.util.AttributeSet
import android.widget.Toast
import com.example.chatnova.data.call.CallSession
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth

class CallLaunchButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int =
        com.google.android.material.R.attr.materialButtonStyle
) : MaterialButton(context, attrs, defStyleAttr) {

    init {
        isClickable = true
        isFocusable = true

        setOnClickListener {
            launchCall()
        }
    }

    private fun findActivity(): Activity? {

        var currentContext = context

        while (currentContext is ContextWrapper) {

            if (currentContext is Activity) {
                return currentContext
            }

            val nextContext = currentContext.baseContext

            if (nextContext === currentContext) {
                break
            }

            currentContext = nextContext
        }

        return null
    }

    private fun launchCall() {

        val activity = findActivity()

        if (activity == null) {
            Toast.makeText(
                context,
                "Unable to open calling screen.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (activity.isFinishing || activity.isDestroyed) {
            return
        }

        val currentUser =
            FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            Toast.makeText(
                activity,
                "Please login first.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val otherUid = activity.intent
            .getStringExtra("otherUserUid")
            .orEmpty()

        val otherName = activity.intent
            .getStringExtra("otherUserName")
            .orEmpty()

        if (otherUid.isBlank()) {

            Toast.makeText(
                activity,
                "Receiver user information is missing.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        if (otherUid == currentUser.uid) {

            Toast.makeText(
                activity,
                "You cannot call yourself.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val callType = when (
            tag?.toString()?.uppercase()
        ) {
            "VIDEO" -> CallSession.TYPE_VIDEO
            else -> CallSession.TYPE_AUDIO
        }

        val callIntent = Intent(
            activity,
            CallActivity::class.java
        ).apply {

            putExtra(
                CallActivity.EXTRA_IS_CALLER,
                true
            )

            putExtra(
                CallActivity.EXTRA_CALL_ID,
                ""
            )

            putExtra(
                CallActivity.EXTRA_OTHER_UID,
                otherUid
            )

            putExtra(
                CallActivity.EXTRA_OTHER_NAME,
                otherName.ifBlank {
                    "ChatNova User"
                }
            )

            putExtra(
                CallActivity.EXTRA_CALL_TYPE,
                callType
            )
        }

        try {

            activity.startActivity(callIntent)

        } catch (exception: Exception) {

            Toast.makeText(
                activity,
                "Unable to start call: ${exception.localizedMessage}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
