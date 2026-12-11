package com.example.chatnova.ui.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.example.chatnova.databinding.ActivitySettingsBinding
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
                auth.signOut()
                startActivity(
                    Intent(this, LoginActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                )
                finish()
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
