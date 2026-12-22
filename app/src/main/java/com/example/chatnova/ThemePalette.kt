package com.example.chatnova

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

object ThemePalette {

    private data class Palette(
        val background: Int,
        val headerStart: Int,
        val headerEnd: Int,
        val surface: Int,
        val stroke: Int,
        val accent: Int,
        val lightSystemBars: Boolean
    )

    fun apply(activity: Activity, root: View) {
        val palette = paletteFor(activity)
        root.setBackgroundColor(palette.background)
        styleViewTree(activity, root, palette)

        activity.window.statusBarColor = palette.background
        activity.window.navigationBarColor = palette.background
        activity.window.decorView.systemUiVisibility =
            if (palette.lightSystemBars) {
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    } else {
                        0
                    }
            } else {
                0
            }
    }

    fun applyComponents(activity: Activity, root: View) {
        styleViewTree(activity, root, paletteFor(activity))
    }

    private fun paletteFor(activity: Activity): Palette =
        when (LocalFeaturePreferences.appTheme(activity)) {
            "lavender" -> Palette(
                background = Color.rgb(243, 237, 255),
                headerStart = Color.rgb(224, 209, 255),
                headerEnd = Color.rgb(244, 237, 255),
                surface = Color.WHITE,
                stroke = Color.rgb(218, 205, 240),
                accent = Color.rgb(89, 54, 184),
                lightSystemBars = true
            )
            "ocean" -> Palette(
                background = Color.rgb(222, 242, 255),
                headerStart = Color.rgb(174, 220, 250),
                headerEnd = Color.rgb(224, 246, 255),
                surface = Color.rgb(248, 252, 255),
                stroke = Color.rgb(194, 223, 244),
                accent = Color.rgb(7, 89, 213),
                lightSystemBars = true
            )
            else -> Palette(
                background = Color.rgb(7, 19, 68),
                headerStart = Color.rgb(7, 19, 68),
                headerEnd = Color.rgb(24, 59, 114),
                surface = Color.rgb(14, 31, 76),
                stroke = Color.rgb(41, 66, 116),
                accent = Color.rgb(139, 154, 255),
                lightSystemBars = false
            )
        }

    private fun styleViewTree(activity: Activity, view: View, palette: Palette) {
        when (view.tag as? String) {
            TAG_HEADER -> view.background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(palette.headerStart, palette.headerEnd)
            )
            TAG_CARD -> view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f * activity.resources.displayMetrics.density
                setColor(palette.surface)
                setStroke(
                    (1f * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                    palette.stroke
                )
            }
            TAG_SURFACE -> view.setBackgroundColor(palette.surface)
            TAG_INPUT -> view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * activity.resources.displayMetrics.density
                setColor(palette.surface)
                setStroke(
                    (1f * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                    palette.stroke
                )
            }
        }

        val basePrimary = ContextCompat.getColor(activity, R.color.primary)
        val baseAccent = ContextCompat.getColor(activity, R.color.accent)
        val baseNav = ContextCompat.getColor(activity, R.color.nav_icon_active)
        val baseReply = ContextCompat.getColor(activity, R.color.chat_reply_accent)

        if (view is TextView && view.currentTextColor in setOf(basePrimary, baseAccent, baseNav, baseReply)) {
            view.setTextColor(palette.accent)
        }

        if (view is ImageView) {
            val tint = view.imageTintList?.defaultColor
            if (tint != null && tint in setOf(basePrimary, baseAccent, baseNav, baseReply)) {
                view.imageTintList = ColorStateList.valueOf(palette.accent)
            }
        }

        if (view is MaterialButton) {
            val tint = view.iconTint?.defaultColor
            if (tint != null && tint in setOf(basePrimary, baseAccent, baseNav, baseReply)) {
                view.iconTint = ColorStateList.valueOf(palette.accent)
            }

            when (view.id) {
                R.id.btnChat -> {
                    view.backgroundTintList = ColorStateList.valueOf(palette.accent)
                    view.setTextColor(Color.WHITE)
                    view.iconTint = ColorStateList.valueOf(Color.WHITE)
                }
                R.id.btnRecentChats, R.id.btnAllPeople -> {
                    if (view.isChecked) {
                        view.backgroundTintList = ColorStateList.valueOf(palette.accent)
                        view.setTextColor(Color.WHITE)
                    } else {
                        view.backgroundTintList = ColorStateList.valueOf(palette.surface)
                        view.setTextColor(
                            if (palette.lightSystemBars) Color.rgb(24, 32, 51)
                            else Color.rgb(225, 232, 255)
                        )
                    }
                }
            }
        }

        if (view is ProgressBar) {
            view.indeterminateTintList = ColorStateList.valueOf(palette.accent)
        }

        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                styleViewTree(activity, view.getChildAt(index), palette)
            }
        }
    }

    const val TAG_HEADER = "chatnova_palette_header"
    const val TAG_CARD = "chatnova_palette_card"
    const val TAG_SURFACE = "chatnova_palette_surface"
    const val TAG_INPUT = "chatnova_palette_input"
}