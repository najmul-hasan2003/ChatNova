package com.example.chatnova.ui.settings

import android.app.AlertDialog
import android.app.KeyguardManager
import android.widget.GridLayout
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.example.chatnova.LocalFeaturePreferences
import com.example.chatnova.ThemePalette
import com.example.chatnova.R
import com.example.chatnova.data.presence.PresenceManager
import com.example.chatnova.databinding.ActivitySettingsBinding
import com.example.chatnova.databinding.DialogWallpaperGalleryBinding
import com.example.chatnova.databinding.ItemWallpaperOptionBinding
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
        ThemePalette.apply(this, binding.root)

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
        val appThemes = wallpaperOptions.take(3)
        val themeCards = linkedMapOf<String, ItemWallpaperOptionBinding>()

        appThemes.forEach { option ->
            val item = ItemWallpaperOptionBinding.inflate(
                layoutInflater,
                binding.gridAppThemes,
                false
            )
            item.ivWallpaperThumbnail.setImageResource(option.drawableRes)
            item.tvWallpaperName.text = option.name
            item.tvWallpaperCategory.text = when (option.id) {
                "default" -> "Navy signature"
                "lavender" -> "Soft floral"
                else -> "Blue ocean"
            }

            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(104)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            binding.gridAppThemes.addView(item.root, params)
            themeCards[option.id] = item
        }

        fun renderSelectedTheme(selectedId: String) {
            themeCards.forEach { (id, item) ->
                val selected = id == selectedId
                val accent = when (selectedId) {
                    "lavender" -> android.graphics.Color.rgb(89, 54, 184)
                    "ocean" -> android.graphics.Color.rgb(7, 89, 213)
                    else -> android.graphics.Color.rgb(8, 185, 216)
                }
                item.root.strokeColor = if (selected) accent else
                    androidx.core.content.ContextCompat.getColor(this, R.color.border)
                item.root.strokeWidth = dp(if (selected) 2 else 1)
                item.tvWallpaperSelected.visibility =
                    if (selected) android.view.View.VISIBLE else android.view.View.GONE
            }
        }

        renderSelectedTheme(LocalFeaturePreferences.appTheme(this))
        themeCards.forEach { (id, item) ->
            item.root.setOnClickListener {
                LocalFeaturePreferences.setAppTheme(this, id)
                AppCompatDelegate.setDefaultNightMode(
                    if (id == "default") AppCompatDelegate.MODE_NIGHT_YES
                    else AppCompatDelegate.MODE_NIGHT_NO
                )
                ThemePalette.apply(this, binding.root)
                renderSelectedTheme(id)
                updateWallpaperSummary()
            }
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

        updateWallpaperSummary()
        binding.btnChooseWallpaper.setOnClickListener {
            showWallpaperGallery()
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

    private data class WallpaperOption(
        val id: String,
        val name: String,
        val category: String,
        val drawableRes: Int
    )

    private val wallpaperOptions = listOf(
        WallpaperOption("default", "Default", "Abstract", R.drawable.wallpaper_default),
        WallpaperOption("lavender", "Lavender", "Floral", R.drawable.wallpaper_lavender),
        WallpaperOption("ocean", "Ocean", "Beach", R.drawable.wallpaper_ocean),
        WallpaperOption("mountains", "Mountains", "Nature", R.drawable.wallpaper_mountains),
        WallpaperOption("galaxy", "Galaxy", "Space", R.drawable.wallpaper_galaxy),
        WallpaperOption("sunset", "Sunset", "Nature", R.drawable.wallpaper_sunset),
        WallpaperOption("forest", "Forest", "Nature", R.drawable.wallpaper_forest),
        WallpaperOption("minimal", "Minimal Dark", "Minimal", R.drawable.wallpaper_minimal)
    )

    private fun updateWallpaperSummary() {
        val selectedId = LocalFeaturePreferences.chatWallpaper(this)
        val selected = wallpaperOptions.firstOrNull { it.id == selectedId }
            ?: wallpaperOptions.first()
        binding.tvCurrentWallpaper.text = "Current wallpaper · " + selected.name
        binding.btnChooseWallpaper.text = "Browse wallpapers"
    }

    private fun showWallpaperGallery() {
        val dialogBinding = DialogWallpaperGalleryBinding.inflate(layoutInflater)
        val cardBindings = mutableMapOf<String, ItemWallpaperOptionBinding>()
        var selected = wallpaperOptions.firstOrNull {
            it.id == LocalFeaturePreferences.chatWallpaper(this)
        } ?: wallpaperOptions.first()

        fun renderPreview(option: WallpaperOption) {
            selected = option
            dialogBinding.previewWallpaper.setBackgroundResource(option.drawableRes)
            dialogBinding.tvPreviewWallpaperName.text =
                option.name + " · " + option.category
            cardBindings.forEach { (id, item) ->
                val isSelected = id == option.id
                item.root.strokeColor = androidx.core.content.ContextCompat.getColor(
                    this,
                    if (isSelected) R.color.primary else R.color.border
                )
                item.root.strokeWidth = dp(if (isSelected) 2 else 1)
                item.tvWallpaperSelected.visibility =
                    if (isSelected) android.view.View.VISIBLE else android.view.View.GONE
            }
        }

        wallpaperOptions.forEach { option ->
            val item = ItemWallpaperOptionBinding.inflate(
                layoutInflater,
                dialogBinding.gridWallpaper,
                false
            )
            item.ivWallpaperThumbnail.setImageResource(option.drawableRes)
            item.tvWallpaperName.text = option.name
            item.tvWallpaperCategory.text = option.category
            item.root.setOnClickListener { renderPreview(option) }

            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(104)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            dialogBinding.gridWallpaper.addView(item.root, params)
            cardBindings[option.id] = item
        }
        renderPreview(selected)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Chat wallpaper")
            .setView(dialogBinding.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                LocalFeaturePreferences.setChatWallpaper(this, selected.id)
                updateWallpaperSummary()
                Toast.makeText(
                    this,
                    selected.name + " wallpaper applied to your chats.",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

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
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        }
        startActivity(intent)
    }
}
