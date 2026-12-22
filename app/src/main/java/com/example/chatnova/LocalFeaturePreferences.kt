package com.example.chatnova

import android.content.Context

object LocalFeaturePreferences {
    private const val FILE = "local_features"

    private fun preferences(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun appTheme(context: Context): String =
        preferences(context).getString("app_theme", "default")
            ?.takeIf { it in setOf("default", "lavender", "ocean") }
            ?: "default"

    fun setAppTheme(context: Context, theme: String) {
        val selected = theme.takeIf { it in setOf("default", "lavender", "ocean") } ?: "default"
        preferences(context).edit()
            .putString("app_theme", selected)
            .putString("chat_wallpaper", selected)
            .apply()
    }

    fun appLockEnabled(context: Context): Boolean =
        preferences(context).getBoolean("app_lock_enabled", false)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("app_lock_enabled", enabled).apply()
    }

    fun messageTextScale(context: Context): Float =
        preferences(context).getFloat("message_text_scale", 1f).coerceIn(0.8f, 1.4f)

    fun setMessageTextScale(context: Context, scale: Float) {
        preferences(context).edit()
            .putFloat("message_text_scale", scale.coerceIn(0.8f, 1.4f))
            .apply()
    }

    fun chatWallpaper(context: Context): String =
        preferences(context).getString("chat_wallpaper", "default") ?: "default"

    fun setChatWallpaper(context: Context, wallpaper: String) {
        preferences(context).edit().putString("chat_wallpaper", wallpaper).apply()
    }

    fun chatWallpaperDrawable(context: Context): Int =
        when (chatWallpaper(context)) {
            "lavender" -> R.drawable.wallpaper_lavender
            "ocean" -> R.drawable.wallpaper_ocean
            "mountains" -> R.drawable.wallpaper_mountains
            "galaxy" -> R.drawable.wallpaper_galaxy
            "sunset" -> R.drawable.wallpaper_sunset
            "forest" -> R.drawable.wallpaper_forest
            "minimal" -> R.drawable.wallpaper_minimal
            else -> R.drawable.wallpaper_default
        }

    fun chatSentBubbleDrawable(context: Context): Int =
        when (chatWallpaper(context)) {
            "lavender" -> R.drawable.bg_message_sent_lavender
            "ocean" -> R.drawable.bg_message_sent_ocean
            else -> R.drawable.bg_message_sent
        }

    fun chatReceivedBubbleDrawable(context: Context): Int =
        if (chatWallpaper(context) == "ocean") {
            R.drawable.bg_message_received_ocean
        } else {
            R.drawable.bg_message_received
        }

    fun groupSentBubbleDrawable(context: Context): Int =
        when (chatWallpaper(context)) {
            "lavender" -> R.drawable.bg_group_message_sent_lavender
            "ocean" -> R.drawable.bg_group_message_sent_ocean
            else -> R.drawable.bg_group_message_sent
        }

    fun muteMessageNotifications(context: Context): Boolean =
        preferences(context).getBoolean("mute_message_notifications", false)

    fun setMuteMessageNotifications(context: Context, muted: Boolean) {
        preferences(context).edit().putBoolean("mute_message_notifications", muted).apply()
    }

    fun hideNotificationPreview(context: Context): Boolean =
        preferences(context).getBoolean("hide_notification_preview", false)

    fun setHideNotificationPreview(context: Context, hidden: Boolean) {
        preferences(context).edit().putBoolean("hide_notification_preview", hidden).apply()
    }

    fun pinnedMessageId(context: Context, chatId: String): String =
        preferences(context).getString("pinned_id_$chatId", "").orEmpty()

    fun pinnedMessageText(context: Context, chatId: String): String =
        preferences(context).getString("pinned_text_$chatId", "").orEmpty()

    fun pinMessage(context: Context, chatId: String, messageId: String, text: String) {
        preferences(context).edit()
            .putString("pinned_id_$chatId", messageId)
            .putString("pinned_text_$chatId", text)
            .apply()
    }

    fun unpinMessage(context: Context, chatId: String) {
        preferences(context).edit()
            .remove("pinned_id_$chatId")
            .remove("pinned_text_$chatId")
            .apply()
    }
}
