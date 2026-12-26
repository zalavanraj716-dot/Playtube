package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

enum class RepeatMode { OFF, ALL, ONE }

object UiIcons {
    fun isLandscape(ctx: Context): Boolean =
        ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun compactDialogWidth(ctx: Context): Int {
        val dm = ctx.resources.displayMetrics
        val dpW = AppTheme.dp(ctx, if (isLandscape(ctx)) 332 else 318)
        val frac = if (isLandscape(ctx)) 0.48f else 0.84f
        return (dm.widthPixels * frac).toInt().coerceAtMost(dpW)
    }

    fun compactDialogMaxHeight(ctx: Context): Int {
        val dm = ctx.resources.displayMetrics
        val frac = if (isLandscape(ctx)) 0.78f else 0.64f
        return (dm.heightPixels * frac).toInt()
    }

    // Aligns popups cleanly to the RIGHT side in landscape for easy thumb reach!
    fun applyDialogPosition(ctx: Context, window: Window?) {
        window ?: return
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setLayout(compactDialogWidth(ctx), ViewGroup.LayoutParams.WRAP_CONTENT)
        if (isLandscape(ctx)) {
            window.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
            window.attributes = window.attributes.apply {
                x = AppTheme.dp(ctx, 14)
            }
        } else {
            window.setGravity(Gravity.CENTER)
        }
    }

    private fun vector(sizePx: Int, drawBlock: (Canvas, Float, Float, Float) -> Unit): Drawable =
        object : Drawable() {
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(canvas: Canvas) {
                val b = bounds
                val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
                val ox = b.left + (b.width() - s) / 2f
                val oy = b.top + (b.height() - s) / 2f
                drawBlock(canvas, ox, oy, s)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(cf: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }

    private fun strokePaint(color: Int, size: Float, ratio: Float = 0.095f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = (size * ratio).coerceAtLeast(1.8f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fillPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    fun musicNote(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val fp = fillPaint(color)
        c.drawLine(ox + s * 0.36f, oy + s * 0.72f, ox + s * 0.36f, oy + s * 0.24f, sp)
        c.drawLine(ox + s * 0.78f, oy + s * 0.64f, ox + s * 0.78f, oy + s * 0.17f, sp)
        c.drawLine(ox + s * 0.36f, oy + s * 0.24f, ox + s * 0.78f, oy + s * 0.17f, sp)
        c.drawCircle(ox + s * 0.28f, oy + s * 0.74f, s * 0.11f, fp)
        c.drawCircle(ox + s * 0.70f, oy + s * 0.66f, s * 0.11f, fp)
    }

    fun video(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val fp = fillPaint(color)
        val rect = RectF(ox + s * 0.12f, oy + s * 0.22f, ox + s * 0.88f, oy + s * 0.78f)
        c.drawRoundRect(rect, s * 0.14f, s * 0.14f, sp)
        val tri = Path().apply {
            moveTo(ox + s * 0.43f, oy + s * 0.37f)
            lineTo(ox + s * 0.65f, oy + s * 0.50f)
            lineTo(ox + s * 0.43f, oy + s * 0.63f)
            close()
        }
        c.drawPath(tri, fp)
    }

    fun heart(sizePx: Int, color: Int, filled: Boolean): Drawable = vector(sizePx) { c, ox, oy, s ->
        val path = Path().apply {
            moveTo(ox + s * 0.50f, oy + s * 0.82f)
            cubicTo(ox + s * 0.16f, oy + s * 0.60f, ox + s * 0.10f, oy + s * 0.34f, ox + s * 0.26f, oy + s * 0.22f)
            cubicTo(ox + s * 0.37f, oy + s * 0.14f, ox + s * 0.47f, oy + s * 0.21f, ox + s * 0.50f, oy + s * 0.30f)
            cubicTo(ox + s * 0.53f, oy + s * 0.21f, ox + s * 0.63f, oy + s * 0.14f, ox + s * 0.74f, oy + s * 0.22f)
            cubicTo(ox + s * 0.90f, oy + s * 0.34f, ox + s * 0.84f, oy + s * 0.60f, ox + s * 0.50f, oy + s * 0.82f)
            close()
        }
        if (filled) c.drawPath(path, fillPaint(color)) else c.drawPath(path, strokePaint(color, s, 0.09f))
    }

    fun equalizer(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        val fp = fillPaint(color)
        val xs = floatArrayOf(0.24f, 0.50f, 0.76f)
        val knobs = floatArrayOf(0.62f, 0.34f, 0.52f)
        for (i in 0..2) {
            val x = ox + s * xs[i]
            c.drawLine(x, oy + s * 0.18f, x, oy + s * 0.82f, sp)
            c.drawCircle(x, oy + s * knobs[i], s * 0.095f, fp)
        }
    }

    fun shuffle(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val p1 = Path().apply {
            moveTo(ox + s * 0.14f, oy + s * 0.30f)
            lineTo(ox + s * 0.34f, oy + s * 0.30f)
            lineTo(ox + s * 0.64f, oy + s * 0.70f)
            lineTo(ox + s * 0.84f, oy + s * 0.70f)
        }
        val p2 = Path().apply {
            moveTo(ox + s * 0.14f, oy + s * 0.70f)
            lineTo(ox + s * 0.34f, oy + s * 0.70f)
            lineTo(ox + s * 0.64f, oy + s * 0.30f)
            lineTo(ox + s * 0.84f, oy + s * 0.30f)
        }
        c.drawPath(p1, sp); c.drawPath(p2, sp)
        c.drawLine(ox + s * 0.74f, oy + s * 0.21f, ox + s * 0.86f, oy + s * 0.30f, sp)
        c.drawLine(ox + s * 0.74f, oy + s * 0.39f, ox + s * 0.86f, oy + s * 0.30f, sp)
        c.drawLine(ox + s * 0.74f, oy + s * 0.61f, ox + s * 0.86f, oy + s * 0.70f, sp)
        c.drawLine(ox + s * 0.74f, oy + s * 0.79f, ox + s * 0.86f, oy + s * 0.70f, sp)
    }

    fun repeat(sizePx: Int, color: Int, repeatOne: Boolean): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val top = Path().apply {
            moveTo(ox + s * 0.18f, oy + s * 0.44f)
            lineTo(ox + s * 0.18f, oy + s * 0.34f)
            quadTo(ox + s * 0.18f, oy + s * 0.24f, ox + s * 0.30f, oy + s * 0.24f)
            lineTo(ox + s * 0.80f, oy + s * 0.24f)
        }
        val bot = Path().apply {
            moveTo(ox + s * 0.82f, oy + s * 0.56f)
            lineTo(ox + s * 0.82f, oy + s * 0.66f)
            quadTo(ox + s * 0.82f, oy + s * 0.76f, ox + s * 0.70f, oy + s * 0.76f)
            lineTo(ox + s * 0.20f, oy + s * 0.76f)
        }
        c.drawPath(top, sp); c.drawPath(bot, sp)
        c.drawLine(ox + s * 0.71f, oy + s * 0.15f, ox + s * 0.82f, oy + s * 0.24f, sp)
        c.drawLine(ox + s * 0.71f, oy + s * 0.33f, ox + s * 0.82f, oy + s * 0.24f, sp)
        c.drawLine(ox + s * 0.29f, oy + s * 0.67f, ox + s * 0.18f, oy + s * 0.76f, sp)
        c.drawLine(ox + s * 0.29f, oy + s * 0.85f, ox + s * 0.18f, oy + s * 0.76f, sp)
        if (repeatOne) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = s * 0.36f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            c.drawText("1", ox + s * 0.50f, oy + s * 0.61f, tp)
        }
    }

    fun autoplay(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val path = Path().apply {
            moveTo(ox + s * 0.56f, oy + s * 0.12f)
            lineTo(ox + s * 0.24f, oy + s * 0.54f)
            lineTo(ox + s * 0.49f, oy + s * 0.54f)
            lineTo(ox + s * 0.42f, oy + s * 0.88f)
            lineTo(ox + s * 0.76f, oy + s * 0.45f)
            lineTo(ox + s * 0.51f, oy + s * 0.45f)
            close()
        }
        c.drawPath(path, fillPaint(color))
    }

    fun moon(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val path = Path().apply {
            moveTo(ox + s * 0.64f, oy + s * 0.18f)
            cubicTo(ox + s * 0.34f, oy + s * 0.18f, ox + s * 0.18f, oy + s * 0.44f, ox + s * 0.26f, oy + s * 0.68f)
            cubicTo(ox + s * 0.36f, oy + s * 0.88f, ox + s * 0.66f, oy + s * 0.88f, ox + s * 0.82f, oy + s * 0.68f)
            cubicTo(ox + s * 0.58f, oy + s * 0.72f, ox + s * 0.42f, oy + s * 0.50f, ox + s * 0.64f, oy + s * 0.18f)
            close()
        }
        c.drawPath(path, sp)
    }

    fun lock(sizePx: Int, color: Int, unlocked: Boolean = false): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        val body = RectF(ox + s * 0.22f, oy + s * 0.45f, ox + s * 0.78f, oy + s * 0.86f)
        c.drawRoundRect(body, s * 0.12f, s * 0.12f, sp)
        val shackle = RectF(ox + s * 0.32f, oy + s * 0.16f, ox + s * 0.68f, oy + s * 0.54f)
        if (unlocked) {
            c.drawArc(shackle, 180f, 130f, false, sp)
            c.drawLine(ox + s * 0.32f, oy + s * 0.35f, ox + s * 0.32f, oy + s * 0.45f, sp)
        } else {
            c.drawArc(shackle, 180f, 180f, false, sp)
            c.drawLine(ox + s * 0.32f, oy + s * 0.35f, ox + s * 0.32f, oy + s * 0.45f, sp)
            c.drawLine(ox + s * 0.68f, oy + s * 0.35f, ox + s * 0.68f, oy + s * 0.45f, sp)
        }
        c.drawCircle(ox + s * 0.50f, oy + s * 0.65f, s * 0.065f, fillPaint(color))
    }

    fun skipNext(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val fp = fillPaint(color)
        val tri = Path().apply {
            moveTo(ox + s * 0.22f, oy + s * 0.22f)
            lineTo(ox + s * 0.64f, oy + s * 0.50f)
            lineTo(ox + s * 0.22f, oy + s * 0.78f)
            close()
        }
        c.drawPath(tri, fp)
        c.drawRoundRect(RectF(ox + s * 0.69f, oy + s * 0.22f, ox + s * 0.80f, oy + s * 0.78f), s * 0.05f, s * 0.05f, fp)
    }

    fun skipPrev(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val fp = fillPaint(color)
        c.drawRoundRect(RectF(ox + s * 0.20f, oy + s * 0.22f, ox + s * 0.31f, oy + s * 0.78f), s * 0.05f, s * 0.05f, fp)
        val tri = Path().apply {
            moveTo(ox + s * 0.78f, oy + s * 0.22f)
            lineTo(ox + s * 0.36f, oy + s * 0.50f)
            lineTo(ox + s * 0.78f, oy + s * 0.78f)
            close()
        }
        c.drawPath(tri, fp)
    }

    fun queueList(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        c.drawLine(ox + s * 0.16f, oy + s * 0.28f, ox + s * 0.84f, oy + s * 0.28f, sp)
        c.drawLine(ox + s * 0.16f, oy + s * 0.50f, ox + s * 0.84f, oy + s * 0.50f, sp)
        c.drawLine(ox + s * 0.16f, oy + s * 0.72f, ox + s * 0.58f, oy + s * 0.72f, sp)
        val tri = Path().apply {
            moveTo(ox + s * 0.68f, oy + s * 0.62f)
            lineTo(ox + s * 0.86f, oy + s * 0.72f)
            lineTo(ox + s * 0.68f, oy + s * 0.82f)
            close()
        }
        c.drawPath(tri, fillPaint(color))
    }

    fun chevronEdge(sizePx: Int, color: Int, pointRight: Boolean): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.12f)
        val path = Path().apply {
            if (pointRight) {
                moveTo(ox + s * 0.34f, oy + s * 0.22f)
                lineTo(ox + s * 0.66f, oy + s * 0.50f)
                lineTo(ox + s * 0.34f, oy + s * 0.78f)
            } else {
                moveTo(ox + s * 0.66f, oy + s * 0.22f)
                lineTo(ox + s * 0.34f, oy + s * 0.50f)
                lineTo(ox + s * 0.66f, oy + s * 0.78f)
            }
        }
        c.drawPath(path, sp)
    }

    fun check(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.12f)
        val path = Path().apply {
            moveTo(ox + s * 0.20f, oy + s * 0.52f)
            lineTo(ox + s * 0.42f, oy + s * 0.74f)
            lineTo(ox + s * 0.82f, oy + s * 0.28f)
        }
        c.drawPath(path, sp)
    }

    fun arrowTopLeft(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.10f)
        c.drawLine(ox + s * 0.74f, oy + s * 0.74f, ox + s * 0.28f, oy + s * 0.28f, sp)
        c.drawLine(ox + s * 0.28f, oy + s * 0.60f, ox + s * 0.28f, oy + s * 0.28f, sp)
        c.drawLine(ox + s * 0.60f, oy + s * 0.28f, ox + s * 0.28f, oy + s * 0.28f, sp)
    }

    fun qualityHd(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.085f)
        c.drawRoundRect(RectF(ox + s * 0.12f, oy + s * 0.22f, ox + s * 0.88f, oy + s * 0.78f), s * 0.14f, s * 0.14f, sp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = s * 0.34f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        c.drawText("HD", ox + s * 0.50f, oy + s * 0.62f, tp)
    }

    fun speedGauge(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        c.drawArc(RectF(ox + s * 0.16f, oy + s * 0.22f, ox + s * 0.84f, oy + s * 0.90f), 180f, 180f, false, sp)
        c.drawLine(ox + s * 0.50f, oy + s * 0.60f, ox + s * 0.72f, oy + s * 0.36f, sp)
        c.drawCircle(ox + s * 0.50f, oy + s * 0.62f, s * 0.075f, fillPaint(color))
    }

    fun captions(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.085f)
        c.drawRoundRect(RectF(ox + s * 0.12f, oy + s * 0.22f, ox + s * 0.88f, oy + s * 0.78f), s * 0.14f, s * 0.14f, sp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = s * 0.33f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        c.drawText("CC", ox + s * 0.50f, oy + s * 0.62f, tp)
    }

    fun fullscreen(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        c.drawLine(ox + s * 0.18f, oy + s * 0.38f, ox + s * 0.18f, oy + s * 0.18f, sp)
        c.drawLine(ox + s * 0.18f, oy + s * 0.18f, ox + s * 0.38f, oy + s * 0.18f, sp)
        c.drawLine(ox + s * 0.62f, oy + s * 0.18f, ox + s * 0.82f, oy + s * 0.18f, sp)
        c.drawLine(ox + s * 0.82f, oy + s * 0.18f, ox + s * 0.82f, oy + s * 0.38f, sp)
        c.drawLine(ox + s * 0.18f, oy + s * 0.62f, ox + s * 0.18f, oy + s * 0.82f, sp)
        c.drawLine(ox + s * 0.18f, oy + s * 0.82f, ox + s * 0.38f, oy + s * 0.82f, sp)
        c.drawLine(ox + s * 0.62f, oy + s * 0.82f, ox + s * 0.82f, oy + s * 0.82f, sp)
        c.drawLine(ox + s * 0.82f, oy + s * 0.82f, ox + s * 0.82f, oy + s * 0.62f, sp)
    }

    fun muteSpeaker(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val fp = fillPaint(color)
        val sp = strokePaint(color, s, 0.095f)
        val path = Path().apply {
            moveTo(ox + s * 0.14f, oy + s * 0.38f)
            lineTo(ox + s * 0.30f, oy + s * 0.38f)
            lineTo(ox + s * 0.50f, oy + s * 0.20f)
            lineTo(ox + s * 0.50f, oy + s * 0.80f)
            lineTo(ox + s * 0.30f, oy + s * 0.62f)
            lineTo(ox + s * 0.14f, oy + s * 0.62f)
            close()
        }
        c.drawPath(path, fp)
        c.drawLine(ox + s * 0.64f, oy + s * 0.36f, ox + s * 0.86f, oy + s * 0.64f, sp)
        c.drawLine(ox + s * 0.86f, oy + s * 0.36f, ox + s * 0.64f, oy + s * 0.64f, sp)
    }

    fun shieldCheck(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val shield = Path().apply {
            moveTo(ox + s * 0.50f, oy + s * 0.12f)
            lineTo(ox + s * 0.82f, oy + s * 0.25f)
            lineTo(ox + s * 0.82f, oy + s * 0.52f)
            cubicTo(ox + s * 0.82f, oy + s * 0.72f, ox + s * 0.66f, oy + s * 0.84f, ox + s * 0.50f, oy + s * 0.90f)
            cubicTo(ox + s * 0.34f, oy + s * 0.84f, ox + s * 0.18f, oy + s * 0.72f, ox + s * 0.18f, oy + s * 0.52f)
            lineTo(ox + s * 0.18f, oy + s * 0.25f)
            close()
        }
        c.drawPath(shield, sp)
        c.drawLine(ox + s * 0.36f, oy + s * 0.52f, ox + s * 0.46f, oy + s * 0.62f, sp)
        c.drawLine(ox + s * 0.46f, oy + s * 0.62f, ox + s * 0.66f, oy + s * 0.40f, sp)
    }

    fun bluetooth(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        val p = Path().apply {
            moveTo(ox + s * 0.32f, oy + s * 0.34f)
            lineTo(ox + s * 0.70f, oy + s * 0.66f)
            lineTo(ox + s * 0.50f, oy + s * 0.84f)
            lineTo(ox + s * 0.50f, oy + s * 0.16f)
            lineTo(ox + s * 0.70f, oy + s * 0.34f)
            lineTo(ox + s * 0.32f, oy + s * 0.66f)
        }
        c.drawPath(p, sp)
    }

    fun download(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        c.drawLine(ox + s * 0.50f, oy + s * 0.18f, ox + s * 0.50f, oy + s * 0.64f, sp)
        c.drawLine(ox + s * 0.30f, oy + s * 0.46f, ox + s * 0.50f, oy + s * 0.66f, sp)
        c.drawLine(ox + s * 0.70f, oy + s * 0.46f, ox + s * 0.50f, oy + s * 0.66f, sp)
        val tray = Path().apply {
            moveTo(ox + s * 0.18f, oy + s * 0.68f)
            lineTo(ox + s * 0.18f, oy + s * 0.82f)
            lineTo(ox + s * 0.82f, oy + s * 0.82f)
            lineTo(ox + s * 0.82f, oy + s * 0.68f)
        }
        c.drawPath(tray, sp)
    }

    fun arrowUp(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.11f)
        c.drawLine(ox + s * 0.24f, oy + s * 0.62f, ox + s * 0.50f, oy + s * 0.34f, sp)
        c.drawLine(ox + s * 0.76f, oy + s * 0.62f, ox + s * 0.50f, oy + s * 0.34f, sp)
    }

    fun arrowDown(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.11f)
        c.drawLine(ox + s * 0.24f, oy + s * 0.38f, ox + s * 0.50f, oy + s * 0.66f, sp)
        c.drawLine(ox + s * 0.76f, oy + s * 0.38f, ox + s * 0.50f, oy + s * 0.66f, sp)
    }

    fun folder(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        val path = Path().apply {
            moveTo(ox + s * 0.14f, oy + s * 0.30f)
            lineTo(ox + s * 0.14f, oy + s * 0.78f)
            lineTo(ox + s * 0.86f, oy + s * 0.78f)
            lineTo(ox + s * 0.86f, oy + s * 0.34f)
            lineTo(ox + s * 0.50f, oy + s * 0.34f)
            lineTo(ox + s * 0.40f, oy + s * 0.22f)
            lineTo(ox + s * 0.14f, oy + s * 0.22f)
            close()
        }
        c.drawPath(path, sp)
    }

    fun dragHandle(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.10f)
        c.drawLine(ox + s * 0.22f, oy + s * 0.32f, ox + s * 0.78f, oy + s * 0.32f, sp)
        c.drawLine(ox + s * 0.22f, oy + s * 0.50f, ox + s * 0.78f, oy + s * 0.50f, sp)
        c.drawLine(ox + s * 0.22f, oy + s * 0.68f, ox + s * 0.78f, oy + s * 0.68f, sp)
    }
}

class IconPillButton(ctx: Context, label: String, onClick: () -> Unit) : LinearLayout(ctx) {
    private val iconView: ImageView
    private val textView: TextView
    private fun dp(v: Int) = AppTheme.dp(context, v)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(11), dp(6))
        iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(5) }
        }
        textView = TextView(ctx).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }
        addView(iconView)
        addView(textView)
        AppTheme.attachBounce(this)
        setOnClickListener { onClick() }
    }

    fun update(icon: Drawable, label: String, textColor: Int, bg: Drawable) {
        iconView.setImageDrawable(icon)
        textView.text = label
        textView.setTextColor(textColor)
        background = bg
    }
}

object MusicPrefs {
    private const val PREF = "playtube_music_prefs"
    private const val KEY_FAVS = "favorites_json_v1"
    private const val KEY_AUTOPLAY = "autoplay_enabled"
    private const val KEY_EQ_PRESET = "eq_preset_idx"
    private const val KEY_BASS = "eq_bass_strength"

    fun isAutoPlayEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_AUTOPLAY, true)

    fun setAutoPlayEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTOPLAY, on).apply()
    }

    fun getEqPreset(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_EQ_PRESET, 0)

    fun setEqPreset(ctx: Context, idx: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_EQ_PRESET, idx).apply()
    }

    fun getBassLevel(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_BASS, 0)

    fun setBassLevel(ctx: Context, v: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_BASS, v.coerceIn(0, 650)).apply()
    }

    fun getFavorites(ctx: Context): MutableList<VideoItem> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_FAVS, "[]") ?: "[]"
        val out = mutableListOf<VideoItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.length == 11) {
                    out.add(
                        VideoItem(
                            id = id,
                            title = o.optString("title", "Video"),
                            channel = o.optString("channel", "YouTube"),
                            meta = o.optString("meta", o.optString("channel", "YouTube")),
                            duration = o.optString("duration", ""),
                            thumbUrl = o.optString("thumb", "https://i.ytimg.com/vi/$id/hqdefault.jpg"),
                            channelThumbUrl = o.optString("avatar", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun saveFavorites(ctx: Context, list: List<VideoItem>) {
        val arr = JSONArray()
        list.take(100).forEach { v ->
            arr.put(JSONObject().apply {
                put("id", v.id)
                put("title", v.title)
                put("channel", v.channel)
                put("meta", v.meta)
                put("duration", v.duration)
                put("thumb", v.thumbUrl)
                put("avatar", v.channelThumbUrl)
            })
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_FAVS, arr.toString()).apply()
    }

    fun isFavorite(ctx: Context, videoId: String): Boolean {
        if (videoId.length != 11) return false
        return getFavorites(ctx).any { it.id == videoId }
    }

    fun toggleFavorite(ctx: Context, item: VideoItem): Boolean {
        val list = getFavorites(ctx)
        val idx = list.indexOfFirst { it.id == item.id }
        return if (idx >= 0) {
            list.removeAt(idx)
            saveFavorites(ctx, list)
            false
        } else {
            list.add(0, item)
            saveFavorites(ctx, list)
            true
        }
    }

    fun removeFavorite(ctx: Context, videoId: String) {
        val list = getFavorites(ctx)
        if (list.removeAll { it.id == videoId }) saveFavorites(ctx, list)
    }
}

// Speaker-Protected Equalizer & Bass Boost Engine (strict hardware headroom limiter prevents distortion/speaker wear!)
object SoundEffectsEngine {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null

    // Hardware-safe moderate presets (max +3.2 dB)
    private val presets = listOf(
        "Normal" to intArrayOf(0, 0, 0, 0, 0),
        "Soft Bass" to intArrayOf(300, 200, 40, 60, 120),
        "Pop" to intArrayOf(-80, 180, 260, 200, -40),
        "Rock" to intArrayOf(260, 140, -100, 180, 280),
        "Vocal" to intArrayOf(-120, 80, 300, 240, 100),
        "Classical" to intArrayOf(220, 150, -60, 160, 240)
    )

    private fun isExternalAudioConnected(ctx: Context): Boolean {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val forcedSpeaker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn
            }
            if (forcedSpeaker) return false
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { d ->
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    d.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && d.type == AudioDeviceInfo.TYPE_USB_HEADSET) ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (d.type == AudioDeviceInfo.TYPE_BLE_HEADSET || d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            }
        } catch (_: Exception) { false }
    }

    // Strict Speaker Protection Caps: Phone speaker max +4.5 dB EQ & max 45% Bass!
    private fun safeMinMb(eq: Equalizer): Int {
        val hwMin = try { eq.bandLevelRange?.getOrNull(0)?.toInt() ?: -1500 } catch (_: Throwable) { -1500 }
        return hwMin.coerceAtLeast(-600)
    }

    private fun safeMaxMb(ctx: Context, eq: Equalizer): Int {
        val hwMax = try { eq.bandLevelRange?.getOrNull(1)?.toInt() ?: 1500 } catch (_: Throwable) { 1500 }
        val limit = if (isExternalAudioConnected(ctx)) 550 else 450
        return hwMax.coerceAtMost(limit)
    }

    private fun safeMaxBass(ctx: Context): Int = if (isExternalAudioConnected(ctx)) 650 else 450

    private fun ensureReady(ctx: Context) {
        if (equalizer == null) {
            try { equalizer = Equalizer(0, 0).apply { enabled = true } } catch (_: Throwable) {}
        }
        if (bassBoost == null) {
            try {
                bassBoost = BassBoost(0, 0).apply {
                    val safeSaved = MusicPrefs.getBassLevel(ctx).coerceAtMost(safeMaxBass(ctx))
                    enabled = safeSaved > 0
                    if (strengthSupported && safeSaved > 0) setStrength(safeSaved.toShort())
                }
            } catch (_: Throwable) {}
        }
    }

    fun init(ctx: Context) {
        ensureReady(ctx)
        val preset = MusicPrefs.getEqPreset(ctx)
        if (preset > 0) applyPreset(ctx, preset)
        // Re-clamp saved bass on startup so phone speaker is always protected
        setBass(ctx, MusicPrefs.getBassLevel(ctx))
    }

    fun applyPreset(ctx: Context, presetIdx: Int) {
        MusicPrefs.setEqPreset(ctx, presetIdx)
        ensureReady(ctx)
        val eq = equalizer ?: return
        val gains = presets.getOrNull(presetIdx)?.second ?: return
        try {
            val minLvl = safeMinMb(eq)
            val maxLvl = safeMaxMb(ctx, eq)
            val bands = eq.numberOfBands.toInt()
            for (i in 0 until bands) {
                val target = gains[i.coerceAtMost(gains.lastIndex)].coerceIn(minLvl, maxLvl)
                eq.setBandLevel(i.toShort(), target.toShort())
            }
            enforceHeadroom(ctx)
        } catch (_: Throwable) {}
    }

    private fun setBandProgress(ctx: Context, band: Int, progress0To100: Int) {
        ensureReady(ctx)
        val eq = equalizer ?: return
        try {
            val minLvl = safeMinMb(eq)
            val maxLvl = safeMaxMb(ctx, eq)
            val target = minLvl + ((maxLvl - minLvl) * progress0To100) / 100
            eq.setBandLevel(band.toShort(), target.coerceIn(minLvl, maxLvl).toShort())
            enforceHeadroom(ctx)
        } catch (_: Throwable) {}
    }

    private fun setBass(ctx: Context, rawStrength: Int) {
        val clamped = rawStrength.coerceIn(0, safeMaxBass(ctx))
        MusicPrefs.setBassLevel(ctx, clamped)
        ensureReady(ctx)
        try {
            bassBoost?.let { bb ->
                bb.enabled = clamped > 0
                if (bb.strengthSupported) bb.setStrength(clamped.toShort())
            }
            enforceHeadroom(ctx)
        } catch (_: Throwable) {}
    }

    // Prevents stacked low-band EQ + BassBoost from ever overdriving the phone speaker
    private fun enforceHeadroom(ctx: Context) {
        val eq = equalizer ?: return
        val maxBass = safeMaxBass(ctx)
        val bassCur = MusicPrefs.getBassLevel(ctx).coerceIn(0, maxBass)
        if (bassCur <= 200) return
        try {
            val bands = eq.numberOfBands.toInt()
            if (bands <= 0) return
            val lowCap = if (isExternalAudioConnected(ctx)) 420 else 280
            val cur0 = eq.getBandLevel(0).toInt()
            if (cur0 > lowCap) eq.setBandLevel(0, lowCap.toShort())
        } catch (_: Throwable) {}
    }

    private fun openSystemSoundEffects(ctx: Context) {
        val intents = listOf(
            Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            },
            Intent(Settings.ACTION_SOUND_SETTINGS)
        )
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return
            } catch (_: Exception) {}
        }
    }

    fun release() {
        try { equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        equalizer = null
        bassBoost = null
    }

    fun showEqualizerSheet(ctx: Context, onDismiss: () -> Unit = {}) {
        ensureReady(ctx)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val maxBass = safeMaxBass(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(20).toFloat(), dp(1), p.isDark)
        }
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        titleRow.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.equalizer(dp(17), p.textPrimary))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
        })
        titleRow.addView(TextView(ctx).apply {
            text = "Equalizer"
            textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        // Speaker-Safe Shield Badge
        val safeBadge = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#2410B981"))
                setStroke(dp(1), Color.parseColor("#6610B981"))
            }
        }
        safeBadge.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.shieldCheck(dp(13), Color.parseColor("#10B981")))
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) }
        })
        safeBadge.addView(TextView(ctx).apply {
            text = "Speaker Safe"; textSize = 10f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#10B981"))
        })
        titleRow.addView(safeBadge)
        root.addView(titleRow)

        val presetScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val presetViews = mutableListOf<TextView>()
        val bandSliders = mutableListOf<SeekBar>()

        fun refreshPresetStyles(selIdx: Int) {
            presetViews.forEachIndexed { i, tv ->
                val sel = (i == selIdx)
                tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
                tv.background = if (sel) {
                    GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(p.chipSelBg) }
                } else {
                    PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(12).toFloat(), dp(1), p.isDark)
                }
            }
        }

        fun syncBandSliders() {
            val eq = equalizer ?: return
            try {
                val minLvl = safeMinMb(eq)
                val maxLvl = safeMaxMb(ctx, eq)
                val span = (maxLvl - minLvl).coerceAtLeast(1)
                bandSliders.forEachIndexed { idx, sb ->
                    val cur = eq.getBandLevel(idx.toShort()).toInt().coerceIn(minLvl, maxLvl)
                    sb.progress = (((cur - minLvl) * 100) / span).coerceIn(0, 100)
                }
            } catch (_: Throwable) {}
        }

        presets.forEachIndexed { idx, (name, _) ->
            val tv = TextView(ctx).apply {
                text = name; textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    applyPreset(ctx, idx)
                    refreshPresetStyles(idx)
                    syncBandSliders()
                }
            }
            presetViews.add(tv)
            presetRow.addView(tv)
        }
        refreshPresetStyles(MusicPrefs.getEqPreset(ctx))
        presetScroll.addView(presetRow)
        root.addView(presetScroll)

        val eq = equalizer
        if (eq != null) {
            val bands = try { eq.numberOfBands.toInt().coerceAtMost(5) } catch (_: Throwable) { 0 }
            val minLvl = safeMinMb(eq)
            val maxLvl = safeMaxMb(ctx, eq)
            val span = (maxLvl - minLvl).coerceAtLeast(1)

            for (i in 0 until bands) {
                val freqHz = try { eq.getCenterFreq(i.toShort()) / 1000 } catch (_: Throwable) { (i + 1) * 100 }
                val freqLbl = if (freqHz >= 1000) String.format(Locale.US, "%.1fkHz", freqHz / 1000f) else "${freqHz}Hz"
                val curLvl = try { eq.getBandLevel(i.toShort()).toInt().coerceIn(minLvl, maxLvl) } catch (_: Throwable) { 0 }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) }
                }
                row.addView(TextView(ctx).apply {
                    text = freqLbl; textSize = 10.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                val sb = SeekBar(ctx).apply {
                    max = 100
                    progress = (((curLvl - minLvl) * 100) / span).coerceIn(0, 100)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                            if (fromUser) setBandProgress(ctx, i, prog)
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                }
                bandSliders.add(sb)
                row.addView(sb)
                root.addView(row)
            }
        }

        // Safe Bass Boost Row (capped to maxBass: 45% on phone speaker, 65% on headphones/BT)
        val bassRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        val curBass = MusicPrefs.getBassLevel(ctx).coerceIn(0, maxBass)
        val bassLabel = TextView(ctx).apply {
            text = "Bass ${(curBass * 100) / maxBass.coerceAtLeast(1)}%"
            textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(60), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bassSeek = SeekBar(ctx).apply {
            max = maxBass
            progress = curBass
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                    bassLabel.text = "Bass ${(prog * 100) / maxBass.coerceAtLeast(1)}%"
                    if (fromUser) setBass(ctx, prog)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        bassRow.addView(bassLabel); bassRow.addView(bassSeek)
        root.addView(bassRow)

        val sysBtn = IconPillButton(ctx, "Dolby Atmos / System Sound") {
            dialog.dismiss()
            openSystemSoundEffects(ctx)
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            update(
                AudioOutputSheet.icon(dp(15), p.textPrimary),
                "Dolby Atmos / System Sound",
                p.textPrimary,
                PremiumGlass.rect(p.iconTop, p.iconBot, p.iconStroke, dp(12).toFloat(), dp(1), p.isDark)
            )
        }
        root.addView(sysBtn)

        val scroll = ScrollView(ctx).apply {
            addView(root)
            scaleX = 0.92f; scaleY = 0.92f; alpha = 0f
        }
        dialog.setContentView(scroll)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        scroll.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

object FavoritesSheet {
    fun show(
        ctx: Context,
        onPlayAll: (List<VideoItem>, Boolean) -> Unit,
        onPlayItem: (VideoItem) -> Unit,
        onChanged: () -> Unit = {},
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(20).toFloat(), dp(1), p.isDark)
        }
        val hdrRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        hdrRow.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.heart(dp(17), Color.parseColor("#FF3B5C"), true))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
        })
        val titleTv = TextView(ctx).apply {
            textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        }
        hdrRow.addView(titleTv)
        root.addView(hdrRow)

        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val btnPlayAll = IconPillButton(ctx, "Play All") {
            val cur = MusicPrefs.getFavorites(ctx)
            if (cur.isNotEmpty()) { dialog.dismiss(); onPlayAll(cur, false) }
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            update(
                AppIcons.play(dp(14), p.chipSelText),
                "Play All",
                p.chipSelText,
                GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            )
        }
        val btnShuffleAll = IconPillButton(ctx, "Shuffle") {
            val cur = MusicPrefs.getFavorites(ctx)
            if (cur.isNotEmpty()) { dialog.dismiss(); onPlayAll(cur, true) }
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            update(
                UiIcons.shuffle(dp(14), p.textPrimary),
                "Shuffle",
                p.textPrimary,
                PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
            )
        }
        actionRow.addView(btnPlayAll); actionRow.addView(btnShuffleAll)
        root.addView(actionRow)

        fun rebuild() {
            val favs = MusicPrefs.getFavorites(ctx)
            titleTv.text = "Favorites (${favs.size})"
            actionRow.visibility = if (favs.isNotEmpty()) View.VISIBLE else View.GONE
            listCol.removeAllViews()
            if (favs.isEmpty()) {
                listCol.addView(TextView(ctx).apply {
                    text = "No favorites saved yet.\nTap Save while playing a song to add it here."
                    textSize = 12f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                    setPadding(dp(10), dp(18), dp(10), dp(18))
                })
                return
            }
            favs.forEach { item ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(7), dp(6), dp(7), dp(6))
                    background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(12).toFloat(), dp(1), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener { dialog.dismiss(); onPlayItem(item) }
                }
                val thumb = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(8).toFloat()) }
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(64), dp(36)).apply { marginEnd = dp(8) }
                }
                ThumbLoader.load(item.thumbUrl, thumb)

                val info = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                }
                info.addView(TextView(ctx).apply {
                    text = item.title; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                info.addView(TextView(ctx).apply {
                    text = item.channel; textSize = 10.5f; setTextColor(p.textSecondary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })

                val delBtn = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(14), p.textSecondary))
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MusicPrefs.removeFavorite(ctx, item.id)
                        onChanged()
                        rebuild()
                    }
                }
                row.addView(thumb); row.addView(info); row.addView(delBtn)
                listCol.addView(row)
            }
        }
        rebuild()

        val listScroll = ScrollView(ctx).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(300))
            )
        }
        root.addView(listScroll)
        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f

        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

class SpectrumVisualizerView(ctx: Context) : View(ctx) {
    var isPlaying: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value && visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
                else invalidate()
            }
        }
    var isDarkTheme: Boolean = true
        set(value) {
            field = value
            rebuildShader()
            invalidate()
        }

    private val barCount = 18
    private val density = ctx.resources.displayMetrics.density
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val phases = FloatArray(barCount) { i -> i * 0.52f }
    private val speeds = FloatArray(barCount) { i -> 2.4f + (i % 5) * 0.55f }

    private fun rebuildShader() {
        val w = width.toFloat().coerceAtLeast(200f)
        val c1 = if (isDarkTheme) Color.parseColor("#FF5C8A") else Color.parseColor("#EF4444")
        val c2 = if (isDarkTheme) Color.parseColor("#8B5CF6") else Color.parseColor("#6366F1")
        val c3 = if (isDarkTheme) Color.parseColor("#38BDF8") else Color.parseColor("#0EA5E9")
        paint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(c1, c2, c3), null, Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (paint.shader == null) rebuildShader()

        val sec = SystemClock.uptimeMillis() / 1000f
        val gap = 4.2f * density
        val barW = ((w - gap * (barCount + 1)) / barCount).coerceAtLeast(3f * density)
        val radius = barW / 2f
        val minBarH = 3.5f * density

        for (i in 0 until barCount) {
            val centerBias = 1f - (abs(i - (barCount - 1) / 2f) / (barCount / 2f)) * 0.35f
            val amp = if (isPlaying) {
                val wave1 = (sin((sec * speeds[i] + phases[i]).toDouble()) * 0.5 + 0.5).toFloat()
                val wave2 = (sin((sec * (speeds[i] * 1.7f) + i * 1.1f).toDouble()) * 0.5 + 0.5).toFloat()
                (0.18f + 0.82f * (wave1 * 0.65f + wave2 * 0.35f)) * centerBias
            } else {
                0.14f
            }
            val barH = (minBarH + (h - minBarH) * amp).coerceAtMost(h)
            val left = gap + i * (barW + gap)
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        if (isPlaying && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

// iPhone / Apple Music Inspired Full-Screen Music Mode
class MusicModeView(
    ctx: Context,
    private val onSwitchToVideo: () -> Unit,
    private val onMinimize: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrev: () -> Unit,
    private val onSeekMs: (Long) -> Unit,
    private val onToggleShuffle: () -> Unit,
    private val onCycleRepeat: () -> Unit,
    private val onToggleFavorite: () -> Unit,
    private val onOpenEqualizer: () -> Unit,
    private val onOpenAudioOutput: () -> Unit,
    private val onOpenQueue: () -> Unit,
    private val onCycleSleep: () -> Unit,
    private val onToggleAutoPlay: () -> Unit,
    private val onOpenVideoSettings: () -> Unit,
    private val onShare: () -> Unit,
    private val onDownload: () -> Unit = {}
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)

    private val bgView: View
    private val grabHandle: View
    private val bodyContainer: LinearLayout
    private val leftStage: LinearLayout
    private val rightStage: LinearLayout

    private val btnMin: ImageView
    private val modePill: IconPillButton
    private val btnAudio: ImageView
    private val btnEq: ImageView
    private val btnQueueTop: ImageView

    private val artWrap: FrameLayout
    private val artGlow: View
    private val artFrame: FrameLayout
    private val artImg: ImageView
    private val visualizer: SpectrumVisualizerView

    private val titleTv: TextView
    private val artistTv: TextView
    private val favBtn: ImageView

    private val seekBar: SeekBar
    private val posTv: TextView
    private val durTv: TextView

    private val btnShuffle: ImageView
    private val btnPrev: ImageView
    private val btnPlayPause: ImageView
    private val btnNext: ImageView
    private val btnRepeat: ImageView

    private val chipSpeed: IconPillButton
    private val chipSleep: IconPillButton
    private val chipAutoplay: IconPillButton
    private val chipDownload: IconPillButton
    private val chipShare: IconPillButton

    private var durationMs = 0L
    private var userSeeking = false
    private var lastArtVid = ""
    private var isLandLayout = false
    private var isLocalTrackMode = false

    init {
        isClickable = true
        isFocusable = true

        bgView = View(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        addView(bgView)

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val rootCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(8), dp(20), dp(22))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // iOS Sheet Grab Handle
        grabHandle = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply { bottomMargin = dp(8) }
        }
        rootCol.addView(grabHandle)

        // Sleek iOS-style Top Bar
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { bottomMargin = dp(10) }
        }
        btnMin = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this); setOnClickListener { onMinimize() }
        }
        modePill = IconPillButton(ctx, "Video") { onSwitchToVideo() }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnAudio = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener { onOpenAudioOutput() }
        }
        btnEq = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener { onOpenEqualizer() }
        }
        btnQueueTop = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this); setOnClickListener { onOpenQueue() }
        }
        topBar.addView(btnMin); topBar.addView(modePill); topBar.addView(spacer)
        topBar.addView(btnAudio); topBar.addView(btnEq); topBar.addView(btnQueueTop)
        rootCol.addView(topBar)

        bodyContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        leftStage = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rightStage = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Large Apple Music Style Full-Bleed Poster (cropped 1.35x to remove 4:3 black letterbox bars!)
        artWrap = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(316), dp(316)).apply { topMargin = dp(2); bottomMargin = dp(10) }
        }
        artGlow = View(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artFrame = FrameLayout(ctx).apply {
            elevation = dp(18).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat()) }
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(dp(286), dp(286), Gravity.CENTER)
        }
        artImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            scaleX = 1.35f
            scaleY = 1.35f
            setBackgroundColor(Color.parseColor("#1A1C28"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artFrame.addView(artImg)
        artWrap.addView(artGlow); artWrap.addView(artFrame)
        leftStage.addView(artWrap)

        visualizer = SpectrumVisualizerView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(250), dp(26)).apply { bottomMargin = dp(14) }
        }
        leftStage.addView(visualizer)

        // Apple Music Style Song Info + Heart
        val infoRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
        }
        titleTv = TextView(ctx).apply {
            text = "PlayTube Music"; textSize = 19f; setTypeface(null, Typeface.BOLD)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        artistTv = TextView(ctx).apply {
            text = "YouTube"; textSize = 13.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        }
        textCol.addView(titleTv); textCol.addView(artistTv)
        favBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            AppTheme.attachBounce(this); setOnClickListener { onToggleFavorite() }
        }
        infoRow.addView(textCol); infoRow.addView(favBtn)
        rightStage.addView(infoRow)

        posTv = TextView(ctx).apply { text = "0:00"; textSize = 11f; setTypeface(null, Typeface.BOLD); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        durTv = TextView(ctx).apply { text = "0:00"; textSize = 11f; setTypeface(null, Typeface.BOLD); gravity = Gravity.END }

        // Sleek iOS-style thin SeekBar
        seekBar = SeekBar(ctx).apply {
            max = 1000
            splitTrack = false
            setPadding(dp(6), dp(8), dp(6), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && durationMs > 0L) posTv.text = formatTime((durationMs * progress) / 1000L)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    userSeeking = false
                    val pVal = sb?.progress ?: 0
                    if (durationMs > 0L) onSeekMs((durationMs * pVal) / 1000L)
                }
            })
        }
        rightStage.addView(seekBar)

        val timeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        timeRow.addView(posTv); timeRow.addView(durTv)
        rightStage.addView(timeRow)

        // Refined Transport Row
        val ctrlRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(18) }
        }
        fun makeIconBtn(size: Int, onClick: () -> Unit) = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(7), 0, dp(7), 0) }
            AppTheme.attachBounce(this); setOnClickListener { onClick() }
        }
        btnShuffle = makeIconBtn(40) { onToggleShuffle() }
        btnPrev = makeIconBtn(48) { onPrev() }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(26)))
            elevation = dp(10).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(66), dp(66)).apply { setMargins(dp(12), 0, dp(12), 0) }
            AppTheme.attachBounce(this); setOnClickListener { onPlayPause() }
        }
        btnNext = makeIconBtn(48) { onNext() }
        btnRepeat = makeIconBtn(40) { onCycleRepeat() }

        ctrlRow.addView(btnShuffle); ctrlRow.addView(btnPrev); ctrlRow.addView(btnPlayPause); ctrlRow.addView(btnNext); ctrlRow.addView(btnRepeat)
        rightStage.addView(ctrlRow)

        val bottomScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bottomRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun addPill(btn: IconPillButton) {
            btn.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) }
            bottomRow.addView(btn)
        }
        chipSpeed = IconPillButton(ctx, "Quality / Speed") { onOpenVideoSettings() }
        chipSleep = IconPillButton(ctx, "Sleep") { onCycleSleep() }
        chipAutoplay = IconPillButton(ctx, "Autoplay") { onToggleAutoPlay() }
        chipDownload = IconPillButton(ctx, "Download") { onDownload() }
        chipShare = IconPillButton(ctx, "Share") { onShare() }
        addPill(chipDownload); addPill(chipSpeed); addPill(chipSleep); addPill(chipAutoplay); addPill(chipShare)
        bottomScroll.addView(bottomRow)
        rightStage.addView(bottomScroll)

        bodyContainer.addView(leftStage)
        bodyContainer.addView(rightStage)
        rootCol.addView(bodyContainer)

        scroll.addView(rootCol)
        addView(scroll)
        applyTheme()
        setLandscapeMode(UiIcons.isLandscape(ctx))
    }

    fun setLandscapeMode(land: Boolean) {
        if (isLandLayout == land) return
        isLandLayout = land
        if (land) {
            bodyContainer.orientation = LinearLayout.HORIZONTAL
            leftStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f).apply { marginEnd = dp(16) }
            rightStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f)
            artWrap.layoutParams = LinearLayout.LayoutParams(dp(216), dp(216)).apply { bottomMargin = dp(6) }
            artFrame.layoutParams = FrameLayout.LayoutParams(dp(196), dp(196), Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams(dp(186), dp(22))
        } else {
            bodyContainer.orientation = LinearLayout.VERTICAL
            leftStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            rightStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            artWrap.layoutParams = LinearLayout.LayoutParams(dp(316), dp(316)).apply { topMargin = dp(2); bottomMargin = dp(10) }
            artFrame.layoutParams = FrameLayout.LayoutParams(dp(286), dp(286), Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams(dp(250), dp(26)).apply { bottomMargin = dp(14) }
        }
    }

    private fun styleIosSeekBar(isDark: Boolean) {
        val trackBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setSize(-1, dp(5))
            setColor(if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#26000000"))
        }
        val trackFill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#FF4D6D"), Color.parseColor("#6366F1"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setSize(-1, dp(5))
        }
        val layers = LayerDrawable(arrayOf(trackBg, ClipDrawable(trackFill, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        seekBar.progressDrawable = layers
        seekBar.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(14), dp(14))
            setColor(if (isDark) Color.WHITE else Color.parseColor("#1A1C28"))
            setStroke(dp(2), if (isDark) Color.parseColor("#66FFFFFF") else Color.WHITE)
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        else String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun setLocalSongMode(isLocal: Boolean, song: LocalSong? = null) {
        isLocalTrackMode = isLocal
        val p = AppTheme.of(context)
        if (isLocal && song != null) {
            lastArtVid = "local_${song.id}"
            modePill.visibility = View.GONE
            chipDownload.visibility = View.GONE
            chipSpeed.visibility = View.GONE
            chipShare.visibility = View.VISIBLE
            favBtn.visibility = View.GONE
            artImg.setImageDrawable(null)
            artImg.scaleX = 1f; artImg.scaleY = 1f
            LocalArtLoader.load(context, song, artImg) { bmp ->
                if (bmp != null && bmp.width > (bmp.height * 1.25f)) {
                    artImg.scaleType = ImageView.ScaleType.FIT_CENTER
                } else if (bmp != null) {
                    artImg.scaleType = ImageView.ScaleType.CENTER_CROP
                }
                PlayBridge.localArtwork = bmp
                PlayBridge.serviceUpdater?.invoke()
            }
        } else {
            modePill.visibility = View.VISIBLE
            modePill.update(
                UiIcons.video(dp(15), p.textPrimary),
                "Video",
                p.textPrimary,
                PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(16).toFloat(), dp(1), p.isDark)
            )
            chipDownload.visibility = View.VISIBLE
            chipSpeed.visibility = View.VISIBLE
            chipShare.visibility = View.VISIBLE
            favBtn.visibility = View.VISIBLE
            lastArtVid = ""
            artImg.setImageDrawable(null)
            artImg.scaleType = ImageView.ScaleType.CENTER_CROP
            artImg.scaleX = 1.35f; artImg.scaleY = 1.35f
        }
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        val gradColors = if (p.isDark) {
            intArrayOf(Color.parseColor("#1D1E32"), Color.parseColor("#0F111C"), p.bg)
        } else {
            intArrayOf(Color.parseColor("#E9EEFC"), Color.parseColor("#F4F7FD"), p.bg)
        }
        bgView.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, gradColors)
        grabHandle.background = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(if (p.isDark) Color.parseColor("#44FFFFFF") else Color.parseColor("#33000000"))
        }
        artGlow.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(155).toFloat()
            colors = intArrayOf(
                if (p.isDark) Color.parseColor("#586366F1") else Color.parseColor("#366366F1"),
                Color.TRANSPARENT
            )
        }
        styleIosSeekBar(p.isDark)

        btnMin.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnMin.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        modePill.update(
            if (isLocalTrackMode) UiIcons.musicNote(dp(15), p.textPrimary) else UiIcons.video(dp(15), p.textPrimary),
            if (isLocalTrackMode) "Library" else "Video",
            p.textPrimary,
            PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(16).toFloat(), dp(1), p.isDark)
        )
        btnAudio.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(17), p.textPrimary))
        btnEq.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnEq.setImageDrawable(UiIcons.equalizer(dp(17), p.textPrimary))
        btnQueueTop.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnQueueTop.setImageDrawable(UiIcons.queueList(dp(17), p.textPrimary))

        visualizer.isDarkTheme = p.isDark
        titleTv.setTextColor(p.textPrimary)
        artistTv.setTextColor(p.textSecondary)
        posTv.setTextColor(p.textSecondary)
        durTv.setTextColor(p.textSecondary)

        btnPrev.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnPrev.setImageDrawable(UiIcons.skipPrev(dp(20), p.textPrimary))
        btnNext.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnNext.setImageDrawable(UiIcons.skipNext(dp(20), p.textPrimary))
        btnPlayPause.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#FF3B5C"), Color.parseColor("#6366F1"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), Color.parseColor("#88FFFFFF"))
        }

        val chipBg = PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        chipSpeed.update(AppIcons.settings(dp(14), p.textPrimary), "Quality / Speed", p.textPrimary, chipBg)
        chipDownload.update(UiIcons.download(dp(14), p.textPrimary), "Download", p.textPrimary, PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark))
        chipShare.update(AppIcons.share(dp(14), p.textPrimary), "Share", p.textPrimary, PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark))
    }

    fun updateState(
        videoId: String,
        title: String,
        channel: String,
        playing: Boolean,
        posMs: Long,
        durMs: Long,
        isFav: Boolean,
        shuffle: Boolean,
        repeat: RepeatMode,
        autoPlay: Boolean,
        sleepMins: Int
    ) {
        val p = AppTheme.of(context)
        if (title.isNotBlank()) titleTv.text = title
        if (channel.isNotBlank()) artistTv.text = channel
        if (!isLocalTrackMode && videoId.length == 11 && videoId != lastArtVid) {
            lastArtVid = videoId
            ThumbLoader.load("https://i.ytimg.com/vi/$videoId/hqdefault.jpg", artImg)
        }

        visualizer.isPlaying = playing && visibility == VISIBLE
        btnPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(26)) else AppIcons.play(dp(26)))
        val targetScale = if (playing) 1f else 0.90f
        if (abs(artFrame.scaleX - targetScale) > 0.01f) {
            artFrame.animate().scaleX(targetScale).scaleY(targetScale).setDuration(280L).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }

        durationMs = durMs.coerceAtLeast(0L)
        durTv.text = formatTime(durationMs)
        if (!userSeeking) {
            posTv.text = formatTime(posMs)
            seekBar.progress = if (durationMs > 0L) ((posMs * 1000L) / durationMs).toInt().coerceIn(0, 1000) else 0
        }

        favBtn.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        favBtn.setImageDrawable(UiIcons.heart(dp(20), if (isFav) Color.parseColor("#FF3B5C") else p.textSecondary, isFav))

        val shColor = if (shuffle) p.chipSelText else p.textPrimary
        btnShuffle.setImageDrawable(UiIcons.shuffle(dp(18), shColor))
        btnShuffle.background = if (shuffle) {
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.chipSelBg) }
        } else {
            PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        }

        val repOn = repeat != RepeatMode.OFF
        val repColor = if (repOn) p.chipSelText else p.textPrimary
        btnRepeat.setImageDrawable(UiIcons.repeat(dp(18), repColor, repeat == RepeatMode.ONE))
        btnRepeat.background = if (repOn) {
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.chipSelBg) }
        } else {
            PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        }

        val sleepActive = sleepMins > 0
        val sleepCol = if (sleepActive) p.chipSelText else p.textPrimary
        chipSleep.update(
            UiIcons.moon(dp(14), sleepCol),
            if (sleepActive) "Sleep: ${sleepMins}m" else "Sleep: Off",
            sleepCol,
            if (sleepActive) GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            else PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        )

        val autoCol = if (autoPlay) p.chipSelText else p.textPrimary
        chipAutoplay.update(
            UiIcons.autoplay(dp(14), autoCol),
            if (autoPlay) "Autoplay: ON" else "Autoplay: OFF",
            autoCol,
            if (autoPlay) GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            else PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        )
    }
}
