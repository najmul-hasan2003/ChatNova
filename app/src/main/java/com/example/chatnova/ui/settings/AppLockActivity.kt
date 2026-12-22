package com.example.chatnova.ui.settings

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import com.example.chatnova.AppLockGuard
import androidx.appcompat.app.AppCompatActivity
import com.example.chatnova.databinding.ActivityAppLockBinding

class AppLockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppLockBinding
    private var promptLaunched = false

    private val credentialLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                finish()
            } else {
                binding.tvLockStatus.text = "Unlock your device to continue to ChatNova."
                binding.btnUnlock.text = "Try again"
                promptLaunched = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLockGuard.lockActivityActive = true
        binding = ActivityAppLockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Keep the lock screen in front until device authentication succeeds.
            }
        })

        binding.btnUnlock.setOnClickListener { requestDeviceCredential() }
        requestDeviceCredential()
    }

    override fun onDestroy() {
        AppLockGuard.lockActivityActive = false
        super.onDestroy()
    }

    private fun requestDeviceCredential() {
        if (promptLaunched) return
        promptLaunched = true

        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isDeviceSecure) {
            binding.tvLockStatus.text =
                "A secure screen lock is no longer set. Set one in Android Settings to unlock ChatNova."
            binding.btnUnlock.text = "Open security settings"
            promptLaunched = false
            binding.btnUnlock.setOnClickListener {
                startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
            }
            return
        }

        val confirmation = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock ChatNova",
            "Confirm your screen lock to continue"
        )
        if (confirmation == null) {
            promptLaunched = false
            Toast.makeText(this, "Device authentication is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }

        credentialLauncher.launch(confirmation)
    }
}
