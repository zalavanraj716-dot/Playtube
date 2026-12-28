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
        bg = Color.parseColor("#191D28"),
        barTop = Color.parseColor("#E3242432"),
        barBot = Color.parseColor("#D6151520"),
        barStroke = Color.parseColor("#36FFFFFF"),
        cardTop = Color.parseColor("#CC1B1B25"),
        cardBot = Color.parseColor("#C213131B"),
        cardStroke = Color.parseColor("#22FFFFFF"),
        chipTop = Color.parseColor("#2BFFFFFF"),
        chipBot = Color.parseColor("#14FFFFFF"),
        chipStroke = Color.parseColor("#33FFFFFF"),
        chipSelBg = Color.parseColor("#272F4D"),
        chipSelText = Color.parseColor("#A5ACFF"),
        iconTop = Color.parseColor("#30FFFFFF"),
        iconBot = Color.parseColor("#16FFFFFF"),
        iconStroke = Color.parseColor("#40FFFFFF"),
        textPrimary = Color.parseColor("#F6F6FA"),
        textSecondary = Color.parseColor("#A8A8B6"),
        textMuted = Color.parseColor("#7D7D8C"),
        inputBg = Color.parseColor("#26FFFFFF"),
        sheetBg = Color.parseColor("#F2171721"),
        avatarBg = Color.parseColor("#2C2C3A"),
        thumbBg = Color.parseColor("#1B1B24")
    )

    val light = GlassPalette(
        isDark = false,
        bg = Color.parseColor("#EDF1F7"),
        barTop = Color.parseColor("#EBFFFFFF"),
        barBot = Color.parseColor("#D9F2F5FB"),
        barStroke = Color.parseColor("#FFFFFFFF"),
        cardTop = Color.parseColor("#F2FFFFFF"),
        cardBot = Color.parseColor("#E3F6F8FC"),
        cardStroke = Color.parseColor("#FFFFFFFF"),
        chipTop = Color.parseColor("#E0FFFFFF"),
        chipBot = Color.parseColor("#B8EEF2F9"),
        chipStroke = Color.parseColor("#FFFFFFFF"),
        chipSelBg = Color.parseColor("#E4E9FF"),
        chipSelText = Color.parseColor("#4750EB"),
        iconTop = Color.parseColor("#E8FFFFFF"),
        iconBot = Color.parseColor("#C4EDF1F8"),
        iconStroke = Color.parseColor("#FFFFFFFF"),
        textPrimary = Color.parseColor("#12121A"),
        textSecondary = Color.parseColor("#545668"),
        textMuted = Color.parseColor("#7A7D90"),
        inputBg = Color.parseColor("#E6FFFFFF"),
        sheetBg = Color.parseColor("#F5F5F7FC"),
        avatarBg = Color.parseColor("#DCE2EE"),
        thumbBg = Color.parseColor("#DDE2EC")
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
    fun attachBounce(v: View, pressScale: Float = 0.93f) {
        val interp = DecelerateInterpolator()
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    TouchSoundEngine.playForView(view)
                    view.animate().scaleX(pressScale).scaleY(pressScale).setDuration(90L).setInterpolator(interp).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(130L).setInterpolator(interp).start()
            }
            false
        }
    }
}
