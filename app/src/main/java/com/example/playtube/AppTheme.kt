package com.example.playtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

data class GlassPalette(
    val isDark: Boolean,
    val bg: Int,
    val barTop: Int,
    val barBot: Int,
    val barStroke: Int,
    val cardTop: Int,
    val cardBot: Int,
    val cardStroke: Int,
    val chipTop: Int,
    val chipBot: Int,
    val chipStroke: Int,
    val chipSelBg: Int,
    val chipSelText: Int,
    val iconTop: Int,
    val iconBot: Int,
    val iconStroke: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val inputBg: Int,
    val sheetBg: Int,
    val avatarBg: Int,
    val thumbBg: Int
)

object AppTheme {
    val dark = GlassPalette(
        isDark = true,
        bg = Color.parseColor("#0A0C12"),
        barTop = Color.parseColor("#9C1C1F2B"),
        barBot = Color.parseColor("#8812141E"),
        barStroke = Color.parseColor("#38FFFFFF"),
        cardTop = Color.parseColor("#7E1B1E2A"),
        cardBot = Color.parseColor("#6E13151F"),
        cardStroke = Color.parseColor("#28FFFFFF"),
        chipTop = Color.parseColor("#24FFFFFF"),
        chipBot = Color.parseColor("#12FFFFFF"),
        chipStroke = Color.parseColor("#30FFFFFF"),
        chipSelBg = Color.parseColor("#3D0A84FF"),
        chipSelText = Color.parseColor("#7CC0FF"),
        iconTop = Color.parseColor("#28FFFFFF"),
        iconBot = Color.parseColor("#14FFFFFF"),
        iconStroke = Color.parseColor("#3AFFFFFF"),
        textPrimary = Color.parseColor("#F5F5F7"),
        textSecondary = Color.parseColor("#A1A1AA"),
        textMuted = Color.parseColor("#71717A"),
        inputBg = Color.parseColor("#1CFFFFFF"),
        sheetBg = Color.parseColor("#B814161F"),
        avatarBg = Color.parseColor("#222532"),
        thumbBg = Color.parseColor("#14161E")
    )

    val light = GlassPalette(
        isDark = false,
        bg = Color.parseColor("#F2F2F7"),
        barTop = Color.parseColor("#C8FFFFFF"),
        barBot = Color.parseColor("#B0F5F6FA"),
        barStroke = Color.parseColor("#A8FFFFFF"),
        cardTop = Color.parseColor("#BEFFFFFF"),
        cardBot = Color.parseColor("#A6F6F7FB"),
        cardStroke = Color.parseColor("#99FFFFFF"),
        chipTop = Color.parseColor("#A6FFFFFF"),
        chipBot = Color.parseColor("#82F3F4F8"),
        chipStroke = Color.parseColor("#99FFFFFF"),
        chipSelBg = Color.parseColor("#24007AFF"),
        chipSelText = Color.parseColor("#007AFF"),
        iconTop = Color.parseColor("#B5FFFFFF"),
        iconBot = Color.parseColor("#8CF3F5FA"),
        iconStroke = Color.parseColor("#A8FFFFFF"),
        textPrimary = Color.parseColor("#1C1C1E"),
        textSecondary = Color.parseColor("#636366"),
        textMuted = Color.parseColor("#8E8E93"),
        inputBg = Color.parseColor("#85FFFFFF"),
        sheetBg = Color.parseColor("#CCF8F9FC"),
        avatarBg = Color.parseColor("#E5E5EA"),
        thumbBg = Color.parseColor("#E5E5EA")
    )

    fun palette(isDark: Boolean): GlassPalette = if (isDark) dark else light
    fun of(ctx: Context): GlassPalette = palette(AppPrefs.isDarkMode(ctx))
    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun glassRect(top: Int, bot: Int, stroke: Int, radiusPx: Float, strokePx: Int = 2): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            cornerRadius = radiusPx
            setStroke(strokePx, stroke)
        }

    fun glassOval(top: Int, bot: Int, stroke: Int, strokePx: Int = 2): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            shape = GradientDrawable.OVAL
            setStroke(strokePx, stroke)
        }

    @SuppressLint("ClickableViewAccessibility")
    fun attachBounce(v: View, pressScale: Float = 0.94f) {
        val downInterp = DecelerateInterpolator(1.6f)
        val upInterp = android.view.animation.OvershootInterpolator(1.15f)
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    TouchSoundEngine.playForView(view)
                    view.animate().scaleX(pressScale).scaleY(pressScale).setDuration(85L).setInterpolator(downInterp).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(190L).setInterpolator(upInterp).start()
            }
            false
        }
    }
}
