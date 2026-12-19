package com.example.chatnova.ui.settings

import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.example.chatnova.LocalFeaturePreferences
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.databinding.ActivitySettingsBinding
import com.example.chatnova.notification.FcmTokenManager
import com.example.chatnova.ui.auth.LoginActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private var currentUid = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        currentUid = auth.currentUser?.uid.orEmpty()

        if (currentUid.isBlank()) {
            finish()
            return
        }

        binding.btnBack.setOnClickListener {
            finish()
        }

        setupAppearanceSettings()
        setupLocalFeatures()

        binding.btnOpenNotificationSettings.setOnClickListener {
            openNotificationSettings()
        }

        binding.btnSaveSettings.setOnClickListener {
            saveSettings()
        }

        binding.btnLogout.setOnClickListener {
            confirmLogout()
        }

        loadSettings()
    }

    private fun setupAppearanceSettings() {
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        when (preferences.getString("theme_mode", "system")) {
            "light" -> binding.radioThemeLight.isChecked = true
            "dark" -> binding.radioThemeDark.isChecked = true
            else -> binding.radioThemeSystem.isChecked = true
        }

        binding.radioThemeGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                binding.radioThemeLight.id -> "light"
                binding.radioThemeDark.id -> "dark"
                else -> "system"
            }
            preferences.edit().putString("theme_mode", mode).apply()
            AppCompatDelegate.setDefaultNightMode(
                when (mode) {
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            )
        }
    }

    private fun setupLocalFeatures() {
        binding.switchAppLock.isChecked = LocalFeaturePreferences.appLockEnabled(this)
        binding.switchAppLock.setOnCheckedChangeListener { _, enabled ->
            if (enabled) {
                val keyguard = getSystemService(KeyguardManager::class.java)
                if (keyguard?.isDeviceSecure != true) {
                    binding.switchAppLock.isChecked = false
                    Toast.makeText(
                        this,
                        "Set a screen lock on your device first.",
                        Toast.LENGTH_LONG
                    ).show()
                    startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    return@setOnCheckedChangeListener
                }
            }
            LocalFeaturePreferences.setAppLockEnabled(this, enabled)
        }

        val initialScale = LocalFeaturePreferences.messageTextScale(this)
        binding.seekMessageTextSize.progress =
            ((initialScale - 0.8f) * 100f).toInt().coerceIn(0, 60)
        updateFontScaleLabel(binding.seekMessageTextSize.progress)
        binding.seekMessageTextSize.setOnSeekBarChangeListener(
            object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: android.widget.SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    updateFontScaleLabel(progress)
                    if (fromUser) {
                        LocalFeaturePreferences.setMessageTextScale(
                            this@SettingsActivity,
                            0.8f + progress / 100f
                        )
                    }
                }

                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
            }
        )

        when (LocalFeaturePreferences.chatWallpaper(this)) {
            "lavender" -> binding.radioWallpaperLavender.isChecked = true
            "ocean" -> binding.radioWallpaperOcean.isChecked = true
            else -> binding.radioWallpaperDefault.isChecked = true
        }
        binding.radioChatWallpaper.setOnCheckedChangeListener { _, checkedId ->
            val wallpaper = when (checkedId) {
                binding.radioWallpaperLavender.id -> "lavender"
                binding.radioWallpaperOcean.id -> "ocean"
                else -> "default"
            }
            LocalFeaturePreferences.setChatWallpaper(this, wallpaper)
        }

        binding.switchMuteChatNotifications.isChecked =
            LocalFeaturePreferences.muteMessageNotifications(this)
        binding.switchMuteChatNotifications.setOnCheckedChangeListener { _, muted ->
            LocalFeaturePreferences.setMuteMessageNotifications(this, muted)
        }

        binding.switchHideNotificationPreview.isChecked =
            LocalFeaturePreferences.hideNotificationPreview(this)
        binding.switchHideNotificationPreview.setOnCheckedChangeListener { _, hidden ->
            LocalFeaturePreferences.setHideNotificationPreview(this, hidden)
        }
    }

    private fun updateFontScaleLabel(progress: Int) {
        val scalePercent = (80 + progress).coerceIn(80, 140)
        binding.tvFontScaleValue.text = "Message text size: $scalePercent%"
    }

    private fun setControlsEnabled(enabled: Boolean) {
        binding.switchShowOnline.isEnabled = enabled
        binding.switchShowLastSeen.isEnabled = enabled
        binding.switchReadReceipts.isEnabled = enabled
        binding.switchTypingIndicator.isEnabled = enabled
        binding.btnSaveSettings.isEnabled = enabled
    }

    private fun loadSettings() {

        setControlsEnabled(false)

        firestore.collection("userSettings")
            .document(currentUid)
            .get()
            .addOnSuccessListener { document ->

                binding.switchShowOnline.isChecked =
                    document.getBoolean("showOnlineStatus") ?: true

                binding.switchShowLastSeen.isChecked =
                    document.getBoolean("showLastSeen") ?: true

                binding.switchReadReceipts.isChecked =
                    document.getBoolean("readReceipts") ?: true

                binding.switchTypingIndicator.isChecked =
                    document.getBoolean("typingIndicator") ?: true

                setControlsEnabled(true)
            }
            .addOnFailureListener { error ->

                setControlsEnabled(true)

                Toast.makeText(
                    this,
                    error.localizedMessage ?: "Unable to load settings.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun saveSettings() {

        setControlsEnabled(false)

        val settings = hashMapOf(
            "showOnlineStatus" to binding.switchShowOnline.isChecked,
            "showLastSeen" to binding.switchShowLastSeen.isChecked,
            "readReceipts" to binding.switchReadReceipts.isChecked,
            "typingIndicator" to binding.switchTypingIndicator.isChecked,
            "updatedAt" to System.currentTimeMillis()
        )

        firestore.collection("userSettings")
            .document(currentUid)
            .set(settings)
            .addOnSuccessListener {

                setControlsEnabled(true)

                Toast.makeText(
                    this,
                    "Settings saved successfully.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .addOnFailureListener { error ->

                setControlsEnabled(true)

                Toast.makeText(
                    this,
                    error.localizedMessage ?: "Settings save failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Sign out of ChatNova?")
            .setMessage("You can sign in again anytime with your account.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Sign out") { _, _ ->
                FcmTokenManager.removeCurrentToken(this) {
                    PresenceManager.stop {
                        auth.signOut()
                        startActivity(
                            Intent(this, LoginActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TASK
                            }
                        )
                        finish()
                    }
                }
            }
            .show()
    }

    private fun openNotificationSettings() {

        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }

        startActivity(intent)
    }
}
