package com.example.playtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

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
        bg = Color.parseColor("#080B12"),
        barTop = Color.parseColor("#78181D2B"),
        barBot = Color.parseColor("#660E121D"),
        barStroke = Color.parseColor("#44FFFFFF"),
        cardTop = Color.parseColor("#62181C2A"),
        cardBot = Color.parseColor("#5210131E"),
        cardStroke = Color.parseColor("#32FFFFFF"),
        chipTop = Color.parseColor("#24FFFFFF"),
        chipBot = Color.parseColor("#12FFFFFF"),
        chipStroke = Color.parseColor("#38FFFFFF"),
        chipSelBg = Color.parseColor("#3D0A84FF"),
        chipSelText = Color.parseColor("#7CC0FF"),
        iconTop = Color.parseColor("#26FFFFFF"),
        iconBot = Color.parseColor("#12FFFFFF"),
        iconStroke = Color.parseColor("#42FFFFFF"),
        textPrimary = Color.parseColor("#F5F7FA"),
        textSecondary = Color.parseColor("#B0B4C0"),
        textMuted = Color.parseColor("#7A7F8E"),
        inputBg = Color.parseColor("#1CFFFFFF"),
        sheetBg = Color.parseColor("#8E121520"),
        avatarBg = Color.parseColor("#222636"),
        thumbBg = Color.parseColor("#12151F")
    )

    val light = GlassPalette(
        isDark = false,
        bg = Color.parseColor("#EDF1F9"),
        barTop = Color.parseColor("#A4FFFFFF"),
        barBot = Color.parseColor("#84F3F6FC"),
        barStroke = Color.parseColor("#D6FFFFFF"),
        cardTop = Color.parseColor("#9CFFFFFF"),
        cardBot = Color.parseColor("#7EF4F7FD"),
        cardStroke = Color.parseColor("#C8FFFFFF"),
        chipTop = Color.parseColor("#98FFFFFF"),
        chipBot = Color.parseColor("#74F2F5FB"),
        chipStroke = Color.parseColor("#C4FFFFFF"),
        chipSelBg = Color.parseColor("#24007AFF"),
        chipSelText = Color.parseColor("#0066E5"),
        iconTop = Color.parseColor("#A2FFFFFF"),
        iconBot = Color.parseColor("#7AF2F5FC"),
        iconStroke = Color.parseColor("#D0FFFFFF"),
        textPrimary = Color.parseColor("#12141A"),
        textSecondary = Color.parseColor("#42454E"),
        textMuted = Color.parseColor("#6A6E7A"),
        inputBg = Color.parseColor("#78FFFFFF"),
        sheetBg = Color.parseColor("#9EF7F9FE"),
        avatarBg = Color.parseColor("#DFE5F2"),
        thumbBg = Color.parseColor("#DFE5F2")
    )

    fun palette(isDark: Boolean): GlassPalette = if (isDark) dark else light
    fun of(ctx: Context): GlassPalette {
        if (!AppPrefs.glassSynced) AppPrefs.syncGlassCache(ctx)
        return palette(AppPrefs.isDarkMode(ctx))
    }
    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    // Soft iOS Ambient Mesh-Tinted Glass Backdrop so translucent cards, bars & docks glow with subtle depth
    fun backdrop(isDark: Boolean): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (isDark) intArrayOf(
            Color.parseColor("#0B1020"),
            Color.parseColor("#080B12"),
            Color.parseColor("#0E1324")
        ) else intArrayOf(
            Color.parseColor("#E8EFFC"),
            Color.parseColor("#F4F6FB"),
            Color.parseColor("#EBF0FA")
        )
    )

    fun glassRect(top: Int, bot: Int, stroke: Int, radiusPx: Float, strokePx: Int = 1): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            cornerRadius = radiusPx
            setStroke(strokePx.coerceAtMost(2), stroke)
        }

    fun glassOval(top: Int, bot: Int, stroke: Int, strokePx: Int = 1): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            shape = GradientDrawable.OVAL
            setStroke(strokePx.coerceAtMost(2), stroke)
        }

    private val bounceDownInterp = DecelerateInterpolator(1.6f)
    private val bounceUpInterp = OvershootInterpolator(1.1f)

    @SuppressLint("ClickableViewAccessibility")
    fun attachBounce(v: View, pressScale: Float = 0.94f) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    TouchSoundEngine.playForView(view)
                    view.animate().scaleX(pressScale).scaleY(pressScale).setDuration(75L).setInterpolator(bounceDownInterp).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(165L).setInterpolator(bounceUpInterp).start()
            }
            false
        }
    }
}
