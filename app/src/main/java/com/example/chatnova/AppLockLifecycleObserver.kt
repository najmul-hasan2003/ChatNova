package com.example.chatnova

import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.chatnova.ui.settings.AppLockActivity

class AppLockLifecycleObserver(
    private val application: ChatNovaApp
) : DefaultLifecycleObserver {

    private var lockOnNextForeground =
        LocalFeaturePreferences.appLockEnabled(application)

    override fun onStop(owner: LifecycleOwner) {
        if (!AppLockGuard.lockActivityActive) {
            lockOnNextForeground = LocalFeaturePreferences.appLockEnabled(application)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (AppLockGuard.lockActivityActive) {
            lockOnNextForeground = false
            return
        }
        if (!lockOnNextForeground || !LocalFeaturePreferences.appLockEnabled(application)) {
            lockOnNextForeground = false
            return
        }

        lockOnNextForeground = false
        AppLockGuard.lockActivityActive = true
        application.startActivity(
            Intent(application, AppLockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
