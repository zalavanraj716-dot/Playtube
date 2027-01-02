package com.example.playtube
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.os.Handler
import android.os.Looper

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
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
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

enum class RepeatMode { OFF, ALL, ONE }

// Thick, Tactile 3D Audio Slider (replaces skinny default SeekBar in Equalizer, Bass & L/R Balance!)
class PremiumThickSlider(
    ctx: Context,
    private val centerZero: Boolean = false
) : View(ctx) {
    var maxValue: Int = 100
    var progress: Int = 50
        set(value) {
            val c = value.coerceIn(0, maxValue)
            if (field != c) {
                field = c
                invalidate()
            }
        }
    var isDarkTheme: Boolean = true
        set(value) { field = value; invalidate() }
    var valueFormatter: ((Int) -> String)? = null
    var onValueChanged: ((value: Int, fromUser: Boolean) -> Unit)? = null

    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.45f * density }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val centerMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.68f * density }
    private val bubbleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.65f * density
    }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 11.5f * density
        color = Color.WHITE
    }
    private val rect = RectF()
    private val glossRect = RectF()
    private val shaderMat = Matrix()
    private var dragging = false
    private var activeShader: LinearGradient? = null
    private var fillGlossShader: LinearGradient? = null
    private var thumbBodyIdleShader: LinearGradient? = null
    private var thumbBodyDragShader: LinearGradient? = null
    private var thumbGlossShader: LinearGradient? = null
    private var thumbRimIdleShader: android.graphics.SweepGradient? = null
    private var thumbRimDragShader: android.graphics.SweepGradient? = null
    private var cachedSliderH = -1
    private var cachedSliderDark = true

    // Velocity Tilt physics state
    private var lastTouchX = 0f
    private var lastTouchMs = 0L
    private var targetTilt = 0f
    private var currentTilt = 0f
    private var bubbleScale = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0) {
            activeShader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(Color.parseColor("#0A84FF"), Color.parseColor("#0A84FF"), Color.parseColor("#007AFF")),
                null,
                Shader.TileMode.CLAMP
            )
            fillPaint.shader = activeShader
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = dpF(16f)
        val span = (width - pad * 2f).coerceAtLeast(1f)
        val frac = ((event.x - pad) / span).coerceIn(0f, 1f)
        val newVal = (frac * maxValue).toInt().coerceIn(0, maxValue)
        val now = SystemClock.uptimeMillis()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                lastTouchX = event.x
                lastTouchMs = now
                targetTilt = 0f
                if (newVal != progress) {
                    progress = newVal
                    onValueChanged?.invoke(progress, true)
                }
                postInvalidateOnAnimation()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val dt = (now - lastTouchMs).coerceAtLeast(8L)
                    val vx = (event.x - lastTouchX) / (dt / 1000f)
                    targetTilt = (vx * 0.015f).coerceIn(-24f, 24f)
                    lastTouchX = event.x
                    lastTouchMs = now
                    if (newVal != progress) {
                        progress = newVal
                        onValueChanged?.invoke(progress, true)
                    }
                    postInvalidateOnAnimation()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                targetTilt = 0f
                parent?.requestDisallowInterceptTouchEvent(false)
                postInvalidateOnAnimation()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Smooth velocity-tilt & bubble spring physics
        val tgtScale = if (dragging) 1f else 0f
        bubbleScale += (tgtScale - bubbleScale) * 0.28f
        currentTilt += (targetTilt - currentTilt) * 0.24f
        if (dragging) targetTilt *= 0.82f

        val pad = dpF(16f)
        val left = pad; val right = (w - pad).coerceAtLeast(left + 1f); val cy = h / 2f
        val trackH = dpF(8.0f); val trackR = trackH / 2f
        val frac = if (maxValue > 0) (progress.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f) else 0f
        val thumbX = left + (right - left) * frac

        trackPaint.color = if (isDarkTheme) Color.parseColor("#24FFFFFF") else Color.parseColor("#1C0B1528")
        rect.set(left, cy - trackR, right, cy + trackR)
        canvas.drawRoundRect(rect, trackR, trackR, trackPaint)
        trackRimPaint.color = if (isDarkTheme) Color.parseColor("#26FFFFFF") else Color.parseColor("#96FFFFFF")
        canvas.drawRoundRect(rect, trackR, trackR, trackRimPaint)

        if (cachedSliderH != height || cachedSliderDark != isDarkTheme || fillGlossShader == null) {
            cachedSliderH = height; cachedSliderDark = isDarkTheme
            fillGlossShader = LinearGradient(0f, cy - trackR, 0f, cy + trackR * 0.25f, intArrayOf(Color.parseColor("#78FFFFFF"), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            fillGlossPaint.shader = fillGlossShader
            thumbBodyIdleShader = LinearGradient(
                0f, -dpF(9f), 0f, dpF(9f),
                if (isDarkTheme) intArrayOf(Color.parseColor("#E6FFFFFF"), Color.parseColor("#C2EEF6FF"))
                else intArrayOf(Color.parseColor("#F6FFFFFF"), Color.parseColor("#DEEFF6FF")),
                null, Shader.TileMode.CLAMP
            )
            thumbBodyDragShader = LinearGradient(
                0f, -dpF(10.5f), 0f, dpF(10.5f),
                if (isDarkTheme) intArrayOf(Color.parseColor("#6EFFFFFF"), Color.parseColor("#26A8D8FF"), Color.parseColor("#4CFFFFFF"))
                else intArrayOf(Color.parseColor("#A4FFFFFF"), Color.parseColor("#42DCEBFF"), Color.parseColor("#88FFFFFF")),
                null, Shader.TileMode.CLAMP
            )
            thumbGlossShader = LinearGradient(0f, -dpF(10f), 0f, 0f, intArrayOf(Color.parseColor("#C8FFFFFF"), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            thumbGlossPaint.shader = thumbGlossShader
            thumbRimIdleShader = android.graphics.SweepGradient(
                0f, 0f,
                intArrayOf(Color.parseColor("#48007AFF"), Color.parseColor("#FFFFFFFF"), Color.parseColor("#30007AFF"), Color.parseColor("#FFFFFFFF"), Color.parseColor("#48007AFF")),
                floatArrayOf(0f, 0.18f, 0.46f, 0.72f, 1f)
            )
            thumbRimDragShader = android.graphics.SweepGradient(
                0f, 0f,
                intArrayOf(Color.parseColor("#8864D2FF"), Color.parseColor("#FFFFFFFF"), Color.parseColor("#660A84FF"), Color.parseColor("#FFFFFFFF"), Color.parseColor("#8864D2FF")),
                floatArrayOf(0f, 0.18f, 0.46f, 0.72f, 1f)
            )
        }

        fun drawLiquidFill(fL: Float, fR: Float) {
            if (fR - fL <= 1.5f) return
            rect.set(fL, cy - trackR, fR, cy + trackR)
            canvas.drawRoundRect(rect, trackR, trackR, fillPaint)
            rect.set(fL + dpF(1f), cy - trackR + dpF(0.6f), fR - dpF(1f), cy)
            canvas.drawRoundRect(rect, trackR * 0.5f, trackR * 0.5f, fillGlossPaint)
        }
        if (centerZero) {
            val midX = (left + right) / 2f
            drawLiquidFill(minOf(midX, thumbX), maxOf(midX, thumbX))
            centerMarkPaint.color = if (isDarkTheme) Color.parseColor("#99FFFFFF") else Color.parseColor("#661A2238")
            rect.set(midX - dpF(1.1f), cy - dpF(6.5f), midX + dpF(1.1f), cy + dpF(6.5f))
            canvas.drawRoundRect(rect, dpF(1f), dpF(1f), centerMarkPaint)
        } else drawLiquidFill(left, thumbX)

        val halfW = if (dragging) dpF(15.5f) else dpF(13.0f)
        val halfH = if (dragging) dpF(10.5f) else dpF(9.0f)
        val tRad = halfH
        shadowPaint.color = if (isDarkTheme) Color.parseColor("#54000000") else Color.parseColor("#2A0B1528")
        rect.set(thumbX - halfW, cy - halfH + dpF(1.8f), thumbX + halfW, cy + halfH + dpF(2.2f))
        canvas.drawRoundRect(rect, tRad, tRad, shadowPaint)

        shaderMat.setTranslate(thumbX, cy)
        val tShader = if (dragging) thumbBodyDragShader else thumbBodyIdleShader
        tShader?.setLocalMatrix(shaderMat)
        thumbPaint.shader = tShader
        rect.set(thumbX - halfW, cy - halfH, thumbX + halfW, cy + halfH)
        canvas.drawRoundRect(rect, tRad, tRad, thumbPaint)

        thumbGlossShader?.setLocalMatrix(shaderMat)
        glossRect.set(rect.left + dpF(2.2f), rect.top + dpF(1.0f), rect.right - dpF(2.2f), rect.centerY())
        canvas.drawRoundRect(glossRect, tRad * 0.6f, tRad * 0.6f, thumbGlossPaint)

        val rShader = if (dragging) thumbRimDragShader else thumbRimIdleShader
        rShader?.setLocalMatrix(shaderMat)
        thumbRimPaint.shader = rShader
        canvas.drawRoundRect(rect, tRad, tRad, thumbRimPaint)

        if (bubbleScale > 0.04f) {
            val label = valueFormatter?.invoke(progress) ?: "$progress"
            val bw = maxOf(dpF(46f), bubbleTextPaint.measureText(label) + dpF(20f)); val bh = dpF(26f)
            canvas.save()
            canvas.translate(thumbX.coerceIn(bw / 2f, w - bw / 2f), cy - dpF(26f))
            canvas.rotate(currentTilt); canvas.scale(bubbleScale, bubbleScale)
            bubbleBgPaint.color = if (isDarkTheme) Color.parseColor("#CC141B2D") else Color.parseColor("#E0121C34")
            bubbleRimPaint.color = Color.parseColor("#88FFFFFF")
            rect.set(-bw / 2f, -bh / 2f, bw / 2f, bh / 2f)
            canvas.drawRoundRect(rect, bh / 2f, bh / 2f, bubbleBgPaint)
            canvas.drawRoundRect(rect, bh / 2f, bh / 2f, bubbleRimPaint)
            val ty = -(bubbleTextPaint.descent() + bubbleTextPaint.ascent()) / 2f
            canvas.drawText(label, 0f, ty, bubbleTextPaint)
            canvas.restore()
        }

        if (dragging || bubbleScale > 0.04f || abs(currentTilt) > 0.4f) {
            postInvalidateOnAnimation()
        }
    }
}

object UiIcons {
    private fun activeWindowSize(ctx: Context): Pair<Int, Int> {
        val act = NeumorphStyle.unwrapActivity(ctx)
        val dv = act?.window?.decorView
        val w = dv?.width?.takeIf { it > 120 } ?: ctx.resources.displayMetrics.widthPixels
        val h = dv?.height?.takeIf { it > 120 } ?: ctx.resources.displayMetrics.heightPixels
        return w to h
    }

    fun isLandscape(ctx: Context): Boolean {
        val (w, h) = activeWindowSize(ctx)
        return (w > AppTheme.dp(ctx, 500) && w > h * 1.15f)
    }

    fun compactDialogWidth(ctx: Context): Int {
        val (winW, _) = activeWindowSize(ctx)
        val land = isLandscape(ctx)
        val dpW = AppTheme.dp(ctx, if (land) 336 else 314)
        val frac = if (land) 0.48f else 0.88f
        return (winW * frac).toInt().coerceAtMost(dpW).coerceAtMost((winW - AppTheme.dp(ctx, 20)).coerceAtLeast(AppTheme.dp(ctx, 190)))
    }

    fun compactDialogMaxHeight(ctx: Context): Int {
        val (_, winH) = activeWindowSize(ctx)
        val land = isLandscape(ctx)
        val frac = if (land) 0.76f else 0.70f
        return (winH * frac).toInt().coerceAtLeast(AppTheme.dp(ctx, 200))
    }

    fun applyDialogPosition(ctx: Context, window: Window?) {
        window ?: return
        window.setWindowAnimations(0)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        if (isLandscape(ctx)) {
            window.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
            window.attributes = window.attributes.apply { x = AppTheme.dp(ctx, 14); y = 0 }
        } else {
            window.setGravity(Gravity.CENTER)
            window.attributes = window.attributes.apply { x = 0; y = 0 }
        }
        window.setLayout(compactDialogWidth(ctx), ViewGroup.LayoutParams.WRAP_CONTENT)
        NeumorphStyle.applyPopupBlur(ctx, window)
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

    private fun strokePaint(color: Int, size: Float, ratio: Float = 0.088f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val sp = strokePaint(color, s, 0.088f)
        val fp = fillPaint(color)
        c.drawLine(ox + s * 0.36f, oy + s * 0.72f, ox + s * 0.36f, oy + s * 0.24f, sp)
        c.drawLine(ox + s * 0.78f, oy + s * 0.64f, ox + s * 0.78f, oy + s * 0.17f, sp)
        c.drawLine(ox + s * 0.36f, oy + s * 0.24f, ox + s * 0.78f, oy + s * 0.17f, sp)
        c.drawCircle(ox + s * 0.28f, oy + s * 0.74f, s * 0.11f, fp)
        c.drawCircle(ox + s * 0.70f, oy + s * 0.66f, s * 0.11f, fp)
    }

    fun video(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.088f)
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

    fun tvCast(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.088f)
        val frame = Path().apply {
            moveTo(ox + s * 0.14f, oy + s * 0.34f)
            lineTo(ox + s * 0.14f, oy + s * 0.24f)
            quadTo(ox + s * 0.14f, oy + s * 0.18f, ox + s * 0.22f, oy + s * 0.18f)
            lineTo(ox + s * 0.78f, oy + s * 0.18f)
            quadTo(ox + s * 0.86f, oy + s * 0.18f, ox + s * 0.86f, oy + s * 0.24f)
            lineTo(ox + s * 0.86f, oy + s * 0.74f)
            quadTo(ox + s * 0.86f, oy + s * 0.80f, ox + s * 0.78f, oy + s * 0.80f)
            lineTo(ox + s * 0.56f, oy + s * 0.80f)
        }
        c.drawPath(frame, sp)
        c.drawCircle(ox + s * 0.18f, oy + s * 0.78f, s * 0.05f, fillPaint(color))
        c.drawArc(RectF(ox - s * 0.02f, oy + s * 0.58f, ox + s * 0.38f, oy + s * 0.98f), -90f, 90f, false, sp)
        c.drawArc(RectF(ox - s * 0.14f, oy + s * 0.46f, ox + s * 0.50f, oy + s * 1.10f), -90f, 90f, false, sp)
    }

    fun moreVert(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val fp = fillPaint(color)
        val r = s * 0.085f
        c.drawCircle(ox + s * 0.50f, oy + s * 0.24f, r, fp)
        c.drawCircle(ox + s * 0.50f, oy + s * 0.50f, r, fp)
        c.drawCircle(ox + s * 0.50f, oy + s * 0.76f, r, fp)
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
        if (filled) c.drawPath(path, fillPaint(color)) else c.drawPath(path, strokePaint(color, s, 0.088f))
    }

    fun equalizer(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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

    fun lyrics(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.088f)
        val bubble = Path().apply {
            moveTo(ox + s * 0.22f, oy + s * 0.18f)
            lineTo(ox + s * 0.78f, oy + s * 0.18f)
            quadTo(ox + s * 0.86f, oy + s * 0.18f, ox + s * 0.86f, oy + s * 0.28f)
            lineTo(ox + s * 0.86f, oy + s * 0.62f)
            quadTo(ox + s * 0.86f, oy + s * 0.72f, ox + s * 0.78f, oy + s * 0.72f)
            lineTo(ox + s * 0.44f, oy + s * 0.72f)
            lineTo(ox + s * 0.26f, oy + s * 0.85f)
            lineTo(ox + s * 0.26f, oy + s * 0.72f)
            lineTo(ox + s * 0.22f, oy + s * 0.72f)
            quadTo(ox + s * 0.14f, oy + s * 0.72f, ox + s * 0.14f, oy + s * 0.62f)
            lineTo(ox + s * 0.14f, oy + s * 0.28f)
            quadTo(ox + s * 0.14f, oy + s * 0.18f, ox + s * 0.22f, oy + s * 0.18f)
            close()
        }
        c.drawPath(bubble, sp)
        c.drawLine(ox + s * 0.30f, oy + s * 0.38f, ox + s * 0.70f, oy + s * 0.38f, sp)
        c.drawLine(ox + s * 0.30f, oy + s * 0.54f, ox + s * 0.56f, oy + s * 0.54f, sp)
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

    fun historyClock(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.088f)
        c.drawArc(RectF(ox + s * 0.18f, oy + s * 0.18f, ox + s * 0.84f, oy + s * 0.84f), -145f, 300f, false, sp)
        c.drawLine(ox + s * 0.15f, oy + s * 0.28f, ox + s * 0.20f, oy + s * 0.42f, sp)
        c.drawLine(ox + s * 0.32f, oy + s * 0.36f, ox + s * 0.20f, oy + s * 0.42f, sp)
        c.drawLine(ox + s * 0.51f, oy + s * 0.34f, ox + s * 0.51f, oy + s * 0.52f, sp)
        c.drawLine(ox + s * 0.51f, oy + s * 0.52f, ox + s * 0.65f, oy + s * 0.60f, sp)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        val sp = strokePaint(color, s, 0.088f)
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
        setPadding(dp(11), dp(7), dp(12), dp(7))
        iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(6) }
        }
        textView = TextView(ctx).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }
        addView(iconView)
        addView(textView)
        PremiumGlass.apply3d(this, 4.5f, AppTheme.of(ctx).isDark)
        AppTheme.attachBounce(this)
        setOnClickListener { onClick() }
    }

    fun update(icon: Drawable, label: String, textColor: Int, bg: Drawable) {
        iconView.setImageDrawable(icon)
        textView.text = label
        textView.setTextColor(textColor)
        background = bg
        PremiumGlass.apply3d(this, 4.5f, AppTheme.of(context).isDark)
    }
}

object MusicPrefs {
    private const val PREF = "playtube_music_prefs"
    private const val KEY_FAVS = "favorites_json_v1"
    private const val KEY_AUTOPLAY = "autoplay_enabled"
    private const val KEY_EQ_PRESET = "eq_preset_idx"
    private const val KEY_BASS = "eq_bass_strength"
    private const val KEY_CUSTOM_BANDS = "eq_custom_bands_csv"
    private const val KEY_CUSTOM_BASS = "eq_custom_bass"
    private const val KEY_BALANCE = "stereo_balance_f"
    private const val KEY_SURROUND = "surround_enabled"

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

    fun getCustomBands(ctx: Context, count: Int = 5): IntArray {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_CUSTOM_BANDS, "").orEmpty()
        val parsed = raw.split(",").mapNotNull { it.trim().toIntOrNull() }
        return IntArray(count) { i -> parsed.getOrElse(i) { 55 }.coerceIn(0, 100) }
    }

    fun saveCustomBands(ctx: Context, bands: IntArray) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_CUSTOM_BANDS, bands.joinToString(","))
            .apply()
    }

    fun getCustomBass(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_CUSTOM_BASS, 180).coerceIn(0, 650)

    fun setCustomBass(ctx: Context, v: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_CUSTOM_BASS, v.coerceIn(0, 650)).apply()
    }

    // -1.0f = Full Left, 0.0f = Center (Equal), +1.0f = Full Right
    fun getStereoBalance(ctx: Context): Float =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(KEY_BALANCE, 0f).coerceIn(-1f, 1f)

    fun setStereoBalance(ctx: Context, bal: Float) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putFloat(KEY_BALANCE, bal.coerceIn(-1f, 1f)).apply()
    }

    fun isSurroundEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_SURROUND, false)

    fun setSurroundEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_SURROUND, on).apply()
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

// Speaker-Protected Equalizer, Custom Profile, L/R Balance & In-App Dolby Surround / Speakers Deck
object SoundEffectsEngine {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var presetReverb: PresetReverb? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private const val CUSTOM_IDX = 1
    private val presets = listOf(
        "Normal" to intArrayOf(0, 0, 0, 0, 0),
        "Custom" to intArrayOf(0, 0, 0, 0, 0),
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

    private val fxHandler = Handler(Looper.getMainLooper())
    private var desiredBandsMb = IntArray(5) { 0 }
    private var desiredBassStrength = 0
    private var desiredSurround = false
    private var resumeSyncTask: Runnable? = null

    private fun safeMinMb(eq: Equalizer): Int {
        val hwMin = try { eq.bandLevelRange?.getOrNull(0)?.toInt() ?: -1500 } catch (_: Throwable) { -1500 }
        return hwMin.coerceAtLeast(-600)
    }

    private fun safeMaxMb(ctx: Context, eq: Equalizer): Int {
        val hwMax = try { eq.bandLevelRange?.getOrNull(1)?.toInt() ?: 1500 } catch (_: Throwable) { 1500 }
        val limit = if (isExternalAudioConnected(ctx)) 600 else 500
        return hwMax.coerceAtMost(limit)
    }

    private fun safeMaxBass(ctx: Context): Int = if (isExternalAudioConnected(ctx)) 550 else 380

    private fun isEffectNeeded(): Boolean {
        if (desiredBassStrength > 0 || desiredSurround) return true
        return desiredBandsMb.any { kotlin.math.abs(it) >= 25 }
    }

    private fun releaseDeadHandles() {
        try { equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        try { virtualizer?.release() } catch (_: Throwable) {}
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    private fun ensureReady(@Suppress("UNUSED_PARAMETER") ctx: Context, forceCreateEq: Boolean = false) {
        // Never attach LoudnessEnhancer or PresetReverb on session 0 — they cause Android DRC pumping & Pause/Resume volume drop!
        try { loudnessEnhancer?.let { it.setTargetGain(0); it.enabled = false; it.release() } } catch (_: Throwable) {}
        loudnessEnhancer = null
        try { presetReverb?.let { it.enabled = false; it.release() } } catch (_: Throwable) {}
        presetReverb = null

        if (equalizer == null && (forceCreateEq || desiredBandsMb.any { kotlin.math.abs(it) >= 25 } || desiredBassStrength > 0)) {
            try { equalizer = Equalizer(0, 0).apply { enabled = false } } catch (_: Throwable) {}
        }
        if (bassBoost == null && desiredBassStrength > 0) {
            try { bassBoost = BassBoost(0, 0).apply { enabled = false } } catch (_: Throwable) {}
        }
        if (virtualizer == null && desiredSurround) {
            try {
                @Suppress("DEPRECATION")
                virtualizer = Virtualizer(0, 0).apply { enabled = false }
            } catch (_: Throwable) {}
        }
    }

    private fun applyNormalizedDsp(ctx: Context, retryOnDead: Boolean = true) {
        val extAudio = isExternalAudioConnected(ctx)
        val needed = isEffectNeeded()

        try { loudnessEnhancer?.let { it.setTargetGain(0); it.enabled = false } } catch (_: Throwable) {}
        try { presetReverb?.enabled = false } catch (_: Throwable) {}

        if (!needed) {
            try { equalizer?.enabled = false } catch (_: Throwable) {}
            try { bassBoost?.enabled = false } catch (_: Throwable) {}
            try { virtualizer?.enabled = false } catch (_: Throwable) {}
            return
        }

        ensureReady(ctx)
        val maxBass = safeMaxBass(ctx)
        val clampedBass = desiredBassStrength.coerceIn(0, maxBass)

        try {
            val eq = equalizer
            if (eq != null) {
                val hwMin = try { eq.bandLevelRange?.getOrNull(0)?.toInt() ?: -1500 } catch (_: Throwable) { -1500 }
                val hwMax = try { eq.bandLevelRange?.getOrNull(1)?.toInt() ?: 1500 } catch (_: Throwable) { 1500 }
                val bands = eq.numberOfBands.toInt().coerceIn(1, 5)

                // Flat subtractive headroom normalization: preserves exact Bass/Mid/Treble shape
                // while preventing 0 dBFS clipping so Android's DRC never pumps volume up/down!
                val ceilingMb = if (extAudio) 260 else 200
                val bassEqvMb = if (clampedBass > 0) (clampedBass * 32) / 100 else 0
                var peakMb = Int.MIN_VALUE
                for (i in 0 until bands) {
                    if (desiredBandsMb[i] > peakMb) peakMb = desiredBandsMb[i]
                }
                val effectivePeak = maxOf(peakMb, desiredBandsMb[0] + bassEqvMb)
                val shiftDown = if (effectivePeak > ceilingMb) (effectivePeak - ceilingMb).coerceAtMost(380) else 0

                val eqActive = desiredBandsMb.any { kotlin.math.abs(it) >= 25 } || shiftDown > 0
                if (eq.enabled != eqActive) eq.enabled = eqActive
                if (eqActive) {
                    val lowClamp = maxOf(hwMin, -700)
                    val highClamp = minOf(hwMax, ceilingMb)
                    for (i in 0 until bands) {
                        val norm = (desiredBandsMb[i] - shiftDown).coerceIn(lowClamp, highClamp)
                        eq.setBandLevel(i.toShort(), norm.toShort())
                    }
                }
            }

            bassBoost?.let { bb ->
                val wantBb = clampedBass > 0
                if (bb.enabled != wantBb) bb.enabled = wantBb
                if (wantBb && bb.strengthSupported) {
                    bb.setStrength(clampedBass.toShort())
                }
            }

            virtualizer?.let { vz ->
                if (vz.enabled != desiredSurround) vz.enabled = desiredSurround
                if (vz.strengthSupported) {
                    vz.setStrength(if (desiredSurround) 450 else 0)
                }
            }
        } catch (_: Throwable) {
            if (retryOnDead) {
                releaseDeadHandles()
                applyNormalizedDsp(ctx, retryOnDead = false)
            }
        }
    }

    fun onPlaybackResumed(ctx: Context) {
        val appCtx = ctx.applicationContext
        resumeSyncTask?.let { fxHandler.removeCallbacks(it) }
        val r = Runnable {
            try {
                applyNormalizedDsp(appCtx, retryOnDead = true)
            } catch (_: Throwable) {}
        }
        resumeSyncTask = r
        fxHandler.postDelayed(r, 140L)
    }

    fun init(ctx: Context) {
        desiredSurround = MusicPrefs.isSurroundEnabled(ctx)
        val preset = MusicPrefs.getEqPreset(ctx).coerceIn(0, presets.lastIndex)
        applyPreset(ctx, preset)
        LocalAudioPlayer.applyBalance(MusicPrefs.getStereoBalance(ctx))
    }

    fun applyPreset(ctx: Context, presetIdx: Int) {
        MusicPrefs.setEqPreset(ctx, presetIdx)
        val minLvl = -600
        val maxLvl = if (isExternalAudioConnected(ctx)) 600 else 500
        if (presetIdx == CUSTOM_IDX) {
            val saved = MusicPrefs.getCustomBands(ctx, 5)
            for (i in 0 until 5) {
                val p0 = saved.getOrElse(i) { 50 }.coerceIn(0, 100)
                desiredBandsMb[i] = minLvl + ((maxLvl - minLvl) * p0) / 100
            }
            desiredBassStrength = MusicPrefs.getCustomBass(ctx).coerceIn(0, safeMaxBass(ctx))
            MusicPrefs.setBassLevel(ctx, desiredBassStrength)
        } else {
            val gains = presets.getOrNull(presetIdx)?.second ?: intArrayOf(0, 0, 0, 0, 0)
            for (i in 0 until 5) {
                desiredBandsMb[i] = gains[i.coerceAtMost(gains.lastIndex)].coerceIn(minLvl, maxLvl)
            }
            desiredBassStrength = when (presetIdx) {
                0 -> 0
                2 -> (safeMaxBass(ctx) * 35) / 100
                else -> MusicPrefs.getBassLevel(ctx).coerceIn(0, safeMaxBass(ctx))
            }
            MusicPrefs.setBassLevel(ctx, desiredBassStrength)
        }
        applyNormalizedDsp(ctx)
    }

    private fun setBandProgress(ctx: Context, band: Int, progress0To100: Int) {
        val p0 = progress0To100.coerceIn(0, 100)
        val minLvl = -600
        val maxLvl = if (isExternalAudioConnected(ctx)) 600 else 500
        if (band in desiredBandsMb.indices) {
            desiredBandsMb[band] = minLvl + ((maxLvl - minLvl) * p0) / 100
        }
        val saved = MusicPrefs.getCustomBands(ctx, 5)
        if (band in saved.indices) {
            saved[band] = p0
            MusicPrefs.saveCustomBands(ctx, saved)
        }
        MusicPrefs.setEqPreset(ctx, CUSTOM_IDX)
        applyNormalizedDsp(ctx)
    }

    private fun setBass(ctx: Context, rawStrength: Int, saveToCustom: Boolean = true) {
        val clamped = rawStrength.coerceIn(0, safeMaxBass(ctx))
        desiredBassStrength = clamped
        MusicPrefs.setBassLevel(ctx, clamped)
        if (saveToCustom) {
            MusicPrefs.setCustomBass(ctx, clamped)
            MusicPrefs.setEqPreset(ctx, CUSTOM_IDX)
        }
        applyNormalizedDsp(ctx)
    }

    fun setSurround(ctx: Context, on: Boolean) {
        MusicPrefs.setSurroundEnabled(ctx, on)
        desiredSurround = on
        applyNormalizedDsp(ctx)
    }

    private fun setBalance(ctx: Context, balance: Float) {
        val clamped = balance.coerceIn(-1f, 1f)
        MusicPrefs.setStereoBalance(ctx, clamped)
        LocalAudioPlayer.applyBalance(clamped)
    }

    private fun enforceHeadroom(ctx: Context) {
        applyNormalizedDsp(ctx)
    }

    fun release() {
        fxHandler.removeCallbacksAndMessages(null)
        try { equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        try { virtualizer?.release() } catch (_: Throwable) {}
        try { presetReverb?.release() } catch (_: Throwable) {}
        try { loudnessEnhancer?.release() } catch (_: Throwable) {}
        equalizer = null
        bassBoost = null
        virtualizer = null
        presetReverb = null
        loudnessEnhancer = null
    }

    fun showEqualizerSheet(ctx: Context, onDismiss: () -> Unit = {}) {
        ensureReady(ctx, forceCreateEq = true)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val maxBass = safeMaxBass(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(15), dp(12), dp(15), dp(15))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(28).toFloat(), dp(1), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        titleRow.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.equalizer(dp(18), p.textPrimary))
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(7) }
        })
        titleRow.addView(TextView(ctx).apply {
            text = "Equalizer"
            textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val safeBadge = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(4), dp(9), dp(4))
            val safeGreen = if (p.isDark) Color.parseColor("#30D158") else Color.parseColor("#15803D")
            background = OriginalButtonEngine.raised(dp(99).toFloat(), p.isDark, if (p.isDark) Color.parseColor("#3630D158") else Color.parseColor("#2230D158"))
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.shieldCheck(dp(13), safeGreen))
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) }
            })
            addView(TextView(ctx).apply {
                text = "Speaker Safe"; textSize = 10f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#10B981"))
            })
        }
        titleRow.addView(safeBadge)
        root.addView(titleRow)

        val presetScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(6))
        }
        val presetRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
        }
        val presetViews = mutableListOf<TextView>()
        val bandSliders = mutableListOf<PremiumThickSlider>()
        lateinit var bassSliderRef: PremiumThickSlider
        lateinit var bassLabelRef: TextView

        fun refreshPresetStyles(selIdx: Int) {
            presetViews.forEachIndexed { i, tv ->
                val sel = (i == selIdx)
                tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
                tv.background = if (sel) NeumorphStyle.chipSelected(dp(99).toFloat(), p.isDark) else NeumorphStyle.raised(dp(99).toFloat(), p.isDark)
                PremiumGlass.apply3d(tv, if (sel) 5.5f else 3.5f, p.isDark)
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
            val bNow = MusicPrefs.getBassLevel(ctx).coerceIn(0, maxBass)
            bassSliderRef.progress = bNow
            bassLabelRef.text = "Bass ${(bNow * 100) / maxBass.coerceAtLeast(1)}%"
        }

        presets.forEachIndexed { idx, (name, _) ->
            val tv = TextView(ctx).apply {
                text = name; textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(9), dp(14), dp(9)); minimumHeight = dp(38)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) }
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
        refreshPresetStyles(MusicPrefs.getEqPreset(ctx).coerceIn(0, presets.lastIndex))
        presetScroll.addView(presetRow)
        root.addView(presetScroll)

        // Thick 3D Frequency Band Sliders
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
                    clipChildren = false; clipToPadding = false
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { topMargin = dp(3) }
                }
                row.addView(TextView(ctx).apply {
                    text = freqLbl; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                val sb = PremiumThickSlider(ctx, centerZero = false).apply {
                    isDarkTheme = p.isDark
                    maxValue = 100
                    valueFormatter = { v -> "${v}%" }
                    progress = (((curLvl - minLvl) * 100) / span).coerceIn(0, 100)
                    layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f)
                    onValueChanged = { prog, fromUser ->
                        if (fromUser) {
                            setBandProgress(ctx, i, prog)
                            refreshPresetStyles(CUSTOM_IDX)
                        }
                    }
                }
                bandSliders.add(sb)
                row.addView(sb)
                root.addView(row)
            }
        }

        // Thick Bass Boost Slider
        val bassRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(7) }
        }
        val curBass = MusicPrefs.getBassLevel(ctx).coerceIn(0, maxBass)
        bassLabelRef = TextView(ctx).apply {
            text = "Bass ${(curBass * 100) / maxBass.coerceAtLeast(1)}%"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        bassSliderRef = PremiumThickSlider(ctx, centerZero = false).apply {
            isDarkTheme = p.isDark
            maxValue = maxBass
            valueFormatter = { v -> "${(v * 100) / maxBass.coerceAtLeast(1)}%" }
            progress = curBass
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
            onValueChanged = { prog, fromUser ->
                bassLabelRef.text = "Bass ${(prog * 100) / maxBass.coerceAtLeast(1)}%"
                if (fromUser) {
                    setBass(ctx, prog, saveToCustom = true)
                    refreshPresetStyles(CUSTOM_IDX)
                }
            }
        }
        bassRow.addView(bassLabelRef); bassRow.addView(bassSliderRef)
        root.addView(bassRow)

        // Left / Right Speaker Balance Slider (Tap label to snap back to Center!)
        val balHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        fun formatBal(b: Float): String {
            val pct = (abs(b) * 100f).toInt()
            return when {
                pct < 4 -> "Center (Equal)"
                b < 0f -> "Left +${pct}%"
                else -> "Right +${pct}%"
            }
        }
        val initBal = MusicPrefs.getStereoBalance(ctx)
        val balStatusTv = TextView(ctx).apply {
            text = formatBal(initBal)
            textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(NeumorphStyle.accentColor(p.isDark))
        }
        balHeader.addView(TextView(ctx).apply {
            text = "Speaker Balance (L / R)"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        balHeader.addView(balStatusTv)
        root.addView(balHeader)

        val balRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(2) }
        }
        val balSlider = PremiumThickSlider(ctx, centerZero = true).apply {
            isDarkTheme = p.isDark
            maxValue = 100
            valueFormatter = { v -> val d = (v - 50) * 2; when { abs(d) <= 6 -> "Mid"; d < 0 -> "L ${-d}%"; else -> "R ${d}%" } }
            progress = ((initBal + 1f) * 50f).toInt().coerceIn(0, 100)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
            onValueChanged = { prog, fromUser ->
                val snapped = if (abs(prog - 50) <= 3) 50 else prog
                val bVal = (snapped - 50) / 50f
                balStatusTv.text = formatBal(bVal)
                if (fromUser) setBalance(ctx, bVal)
            }
        }
        balStatusTv.setOnClickListener {
            balSlider.progress = 50
            balStatusTv.text = formatBal(0f)
            setBalance(ctx, 0f)
        }
        balRow.addView(TextView(ctx).apply {
            text = "L"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        balRow.addView(balSlider)
        balRow.addView(TextView(ctx).apply {
            text = "R"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        root.addView(balRow)

        // In-App Dolby Surround Toggle + Inline Connected Speakers/TV Selector (NEVER leaves the app to System Settings!)
        val bottomCtrlRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        val dolbyBtn = IconPillButton(ctx, "Dolby Surround") {}
        val speakersToggleBtn = IconPillButton(ctx, "Speakers / TV") {}
        dolbyBtn.gravity = Gravity.CENTER
        speakersToggleBtn.gravity = Gravity.CENTER
        dolbyBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(7) }
        speakersToggleBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        val inlineSpeakersBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        }

        fun refreshDolbyBtn() {
            val on = MusicPrefs.isSurroundEnabled(ctx)
            val fg = if (on) p.chipSelText else p.textPrimary
            val bg = if (on) NeumorphStyle.chipSelected(dp(13).toFloat(), p.isDark)
            else PremiumGlass.squircle(p.iconTop, p.iconBot, p.iconStroke, dp(13).toFloat(), dp(1), p.isDark)
            dolbyBtn.update(AudioOutputSheet.icon(dp(15), fg), if (on) "Dolby Theater: ON" else "Dolby Theater: OFF", fg, bg)
        }
        dolbyBtn.setOnClickListener {
            val next = !MusicPrefs.isSurroundEnabled(ctx)
            setSurround(ctx, next)
            refreshDolbyBtn()
            Toast.makeText(ctx, if (next) "Dolby Theater Acoustics ON" else "Dolby Theater OFF", Toast.LENGTH_SHORT).show()
        }
        refreshDolbyBtn()

        fun rebuildInlineSpeakers() {
            inlineSpeakersBox.removeAllViews()
            val outputs = AudioOutputSheet.collectOutputs(ctx)
            outputs.forEach { opt ->
                val act = opt.isActive
                val fg = if (act) p.chipSelText else p.textPrimary
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = if (act) NeumorphStyle.chipSelected(dp(13).toFloat(), p.isDark)
                    else PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
                    PremiumGlass.apply3d(this, 3.5f, p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        AudioOutputSheet.selectOutput(ctx, opt)
                        Toast.makeText(ctx, "Playing on: ${opt.title}", Toast.LENGTH_SHORT).show()
                        rebuildInlineSpeakers()
                    }
                }
                val ic = when (opt.kind) {
                    "tv" -> UiIcons.tvCast(dp(16), fg)
                    "bt" -> UiIcons.bluetooth(dp(16), fg)
                    else -> AudioOutputSheet.icon(dp(16), fg)
                }
                row.addView(ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER; setImageDrawable(ic)
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) }
                })
                row.addView(TextView(ctx).apply {
                    text = "${opt.title}  •  ${opt.subtitle}"
                    textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(fg)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (act) {
                    row.addView(ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER; setImageDrawable(UiIcons.check(dp(15), fg))
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                    })
                }
                inlineSpeakersBox.addView(row)
            }
        }

        fun refreshSpeakersToggle(open: Boolean) {
            val fg = if (open) p.chipSelText else p.textPrimary
            val bg = if (open) NeumorphStyle.chipSelected(dp(13).toFloat(), p.isDark)
            else PremiumGlass.squircle(p.iconTop, p.iconBot, p.iconStroke, dp(13).toFloat(), dp(1), p.isDark)
            speakersToggleBtn.update(UiIcons.tvCast(dp(15), fg), "Speakers / TV", fg, bg)
        }
        refreshSpeakersToggle(false)
        speakersToggleBtn.setOnClickListener {
            val showNow = inlineSpeakersBox.visibility != View.VISIBLE
            inlineSpeakersBox.visibility = if (showNow) View.VISIBLE else View.GONE
            refreshSpeakersToggle(showNow)
            if (showNow) rebuildInlineSpeakers()
        }

        bottomCtrlRow.addView(dolbyBtn); bottomCtrlRow.addView(speakersToggleBtn)
        root.addView(bottomCtrlRow)
        root.addView(inlineSpeakersBox)

        val maxEqH = UiIcons.compactDialogMaxHeight(ctx)
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxEqH, MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false; clipToPadding = false
            addView(root)
        }
        dialog.setContentView(scroll)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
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
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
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
                NeumorphStyle.chipSelected(dp(14).toFloat(), p.isDark)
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
                PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
            )
        }
        actionRow.addView(btnPlayAll); actionRow.addView(btnShuffleAll)
        root.addView(actionRow)

        fun rebuild() {
            val favs = MusicPrefs.getFavorites(ctx)
            val _t = "Favorites (${favs.size})"; if (titleTv.text?.toString() != _t) titleTv.text = _t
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
                    background = PremiumGlass.squircle(p.cardTop, p.cardBot, p.cardStroke, dp(13).toFloat(), dp(1), p.isDark)
                    PremiumGlass.apply3d(this, 4f, p.isDark)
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

        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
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

    private val currentColors = intArrayOf(
        Color.parseColor("#5AC8FA"),
        Color.parseColor("#0A84FF"),
        Color.parseColor("#007AFF")
    )
    private val targetColors = currentColors.copyOf()
    private var shader: LinearGradient? = null
    private val shaderMatrix = Matrix()
    private var flowSpan = 300f

    fun setPaletteColors(colors: IntArray) {
        if (colors.size < 3) return
        targetColors[0] = colors[0]
        targetColors[1] = colors[1]
        targetColors[2] = colors[2]
        if (visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
        else {
            currentColors[0] = targetColors[0]
            currentColors[1] = targetColors[1]
            currentColors[2] = targetColors[2]
            rebuildShader()
            invalidate()
        }
    }

    private fun tuneBarColor(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[1] = hsv[1].coerceIn(if (isDarkTheme) 0.45f else 0.55f, 0.92f)
        hsv[2] = hsv[2].coerceIn(if (isDarkTheme) 0.80f else 0.56f, if (isDarkTheme) 0.98f else 0.84f)
        return Color.HSVToColor(hsv)
    }

    private fun lerpColor(a: Int, b: Int, f: Float): Int {
        val inv = 1f - f
        return Color.rgb(
            (Color.red(a) * inv + Color.red(b) * f).toInt().coerceIn(0, 255),
            (Color.green(a) * inv + Color.green(b) * f).toInt().coerceIn(0, 255),
            (Color.blue(a) * inv + Color.blue(b) * f).toInt().coerceIn(0, 255)
        )
    }

    private fun rebuildShader() {
        flowSpan = (width.toFloat() * 1.25f).coerceAtLeast(220f)
        val c0 = tuneBarColor(currentColors[0])
        val c1 = tuneBarColor(currentColors[1])
        val c2 = tuneBarColor(currentColors[2])
        shader = LinearGradient(
            0f, 0f, flowSpan, 0f,
            intArrayOf(c0, c1, c2, c0),
            floatArrayOf(0f, 0.34f, 0.68f, 1f),
            Shader.TileMode.REPEAT
        )
        paint.shader = shader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        var transitioning = false
        for (i in 0 until 3) {
            if (currentColors[i] != targetColors[i]) {
                val d = abs(Color.red(currentColors[i]) - Color.red(targetColors[i])) +
                    abs(Color.green(currentColors[i]) - Color.green(targetColors[i])) +
                    abs(Color.blue(currentColors[i]) - Color.blue(targetColors[i]))
                if (d <= 4) currentColors[i] = targetColors[i]
                else {
                    currentColors[i] = lerpColor(currentColors[i], targetColors[i], 0.14f)
                    transitioning = true
                }
            }
        }
        if (shader == null || transitioning) rebuildShader()

        val sec = SystemClock.uptimeMillis() / 1000f
        if (isPlaying) {
            shaderMatrix.setTranslate((sec * 52f * density) % flowSpan, 0f)
            shader?.setLocalMatrix(shaderMatrix)
        }

        val gap = 4.2f * density
        val barW = ((w - gap * (barCount + 1)) / barCount).coerceAtLeast(3.5f * density)
        val radius = barW / 2f
        val minBarH = 4.2f * density

        for (i in 0 until barCount) {
            val centerBias = 1f - (abs(i - (barCount - 1) / 2f) / (barCount / 2f)) * 0.35f
            val amp = if (isPlaying) {
                val wave1 = (sin((sec * speeds[i] + phases[i]).toDouble()) * 0.5 + 0.5).toFloat()
                val wave2 = (sin((sec * (speeds[i] * 1.7f) + i * 1.1f).toDouble()) * 0.5 + 0.5).toFloat()
                (0.18f + 0.82f * (wave1 * 0.65f + wave2 * 0.35f)) * centerBias
            } else {
                0.16f
            }
            val barH = (minBarH + (h - minBarH) * amp).coerceAtMost(h)
            val left = gap + i * (barW + gap)
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        if ((isPlaying || transitioning) && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

// Obsidian-Inspired Full-Screen Music Player (Clean unclipped 3D artwork, Squiggly SeekBar, Live Lyrics, 3D Tactile Buttons)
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

    private val meshBg: ObsidianMeshBackgroundView
    private val grabHandle: View
    private val bodyContainer: LinearLayout
    private val leftStage: LinearLayout
    private val rightStage: LinearLayout

    private val btnMin: ImageView
    private val modePill: IconPillButton
    private val qualityBadge: TextView
    private val btnLyrics: ImageView
    private val btnAudio: ImageView
    private val btnEq: ImageView
    private val btnQueueTop: ImageView

    private val artWrap: FrameLayout
    private val artFrame: FrameLayout
    private val artImg: SketchArtworkView
    private val visualizer: SpectrumVisualizerView

    private val titleTv: TextView
    private val artistTv: TextView
    private val favBtn: LiquidHeartView

    private val squigglySeek: ObsidianSquigglySeekBar
    private val posTv: TextView
    private val durTv: TextView

    private val btnShuffle: ImageView
    private val btnPrev: ImageView
    private val btnPlayPause: ImageView
    private val btnNext: ImageView
    private val btnRepeat: ImageView

    private val chipDownload: IconPillButton
    private val chipSpeed: IconPillButton
    private val chipSleep: IconPillButton
    private val chipAutoplay: IconPillButton
    private val chipShare: IconPillButton

    private val mainScroll: ScrollView
    private val lyricsContainer: FrameLayout
    private val lyricsView: ObsidianLyricsView
    private lateinit var heartsOverlay: FloatingHeartsOverlay
    private var modeToastPill: TextView
    private var lastFavState: Boolean = false
    private var lastFavTrackId: String = ""
    private var favLockUntilMs: Long = 0L
    private var showRemainingTime: Boolean = false
    private var lastPosMs: Long = 0L
    private var lastDurMs: Long = 0L
    private var lastShuffleState: Boolean = false
    private var lastRepeatState: RepeatMode = RepeatMode.OFF

    private var durationMs = 0L
    private var lastArtVid = ""
    private var isLandLayout = false
    private var isLocalTrackMode = false
    private var isLyricsOpen = false
    private var currentTitle = ""
    private var currentArtist = ""
    private var currentTrackKey = ""
    private var lastMorphPlaying: Boolean? = null
    private var lastKnownPlaying: Boolean = false
    var onMusicOverlayVisibilityChanged: ((Boolean) -> Unit)? = null

    override fun setVisibility(visibility: Int) {
        val prev = this.visibility
        super.setVisibility(visibility)
        if (prev != visibility) {
            val vis = (visibility == View.VISIBLE)
            onMusicOverlayVisibilityChanged?.invoke(vis)
            if (vis) ViewCompat.requestApplyInsets(this)
        }
    }

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false

        meshBg = ObsidianMeshBackgroundView(ctx).apply {
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        addView(meshBg)

        val outerCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(18), dp(8), dp(18), dp(14))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        ViewCompat.setOnApplyWindowInsetsListener(outerCol) { v, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                dp(18) + sys.left,
                sys.top + dp(10),
                dp(18) + sys.right,
                sys.bottom + dp(14)
            )
            insets
        }

        grabHandle = View(ctx).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, 0)
        }

        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { bottomMargin = dp(4) }
        }
        btnMin = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener {
                IconMicroAnim.chevronDip(this)
                if (isLyricsOpen) setLyricsVisible(false) else onMinimize()
            }
        }
        modePill = IconPillButton(ctx, "Video") {
            setLyricsVisible(false)
            onSwitchToVideo()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        }
        qualityBadge = TextView(ctx).apply {
            text = "HQ AUDIO"
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(5), dp(9), dp(5))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnLyrics = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this); setOnClickListener { IconMicroAnim.softPop(this); setLyricsVisible(!isLyricsOpen) }
        }
        btnAudio = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this); setOnClickListener { IconMicroAnim.softPop(this); onOpenAudioOutput() }
        }
        btnEq = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this); setOnClickListener { IconMicroAnim.softPop(this); onOpenEqualizer() }
        }
        btnQueueTop = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener { IconMicroAnim.softPop(this); onOpenQueue() }
        }
        topBar.addView(btnMin); topBar.addView(modePill); topBar.addView(qualityBadge); topBar.addView(spacer)
        topBar.addView(btnLyrics); topBar.addView(btnAudio); topBar.addView(btnEq); topBar.addView(btnQueueTop)
        outerCol.addView(topBar)

        val stageFrame = FrameLayout(ctx).apply {
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        mainScroll = ScrollView(ctx).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipChildren = false; clipToPadding = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        bodyContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            clipChildren = false; clipToPadding = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        leftStage = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rightStage = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Unclipped 3D Artwork Card (slightly larger 304dp, ZERO square shadow clipping!)
        artWrap = FrameLayout(ctx).apply {
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340)).apply {
                topMargin = dp(4); bottomMargin = dp(10)
            }
        }
        artFrame = FrameLayout(ctx).apply {
            setPadding(0, 0, 0, 0)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, dp(24).toFloat())
                }
            }
            clipToOutline = true
            elevation = dp(16).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(28).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LayoutParams(dp(304), dp(304), Gravity.CENTER)
        }
        // Swipe Left/Right on Cover Artwork to Skip Track + Double-Tap Left/Right to Seek -10s/+10s
        run {
            var downX = 0f; var downY = 0f; var draggingH = false
            val swipeThresh = dp(48).toFloat()
            artFrame.isClickable = true
            artFrame.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = ev.rawX
                        downY = ev.rawY
                        draggingH = false
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - downX
                        val dy = ev.rawY - downY
                        if (!draggingH && kotlin.math.abs(dx) > dp(14) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.25f) {
                            draggingH = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (draggingH) {
                            v.translationX = (dx * 0.42f).coerceIn(-dp(82).toFloat(), dp(82).toFloat())
                            v.rotation = (v.translationX / dp(28).toFloat()).coerceIn(-4f, 4f)
                            true
                        } else if (kotlin.math.abs(dy) > dp(18) && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.4f) {
                            v.translationY = (dy * 0.28f).coerceIn(-dp(42).toFloat(), dp(54).toFloat())
                            true
                        } else true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val dx = ev.rawX - downX
                        val dy = ev.rawY - downY
                        v.animate().translationX(0f).translationY(0f).rotation(0f).setDuration(220L)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start()
                        if (draggingH) {
                            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                                if (dx <= -swipeThresh) onNext()
                                else if (dx >= swipeThresh) onPrev()
                            }
                            draggingH = false
                            return@setOnTouchListener true
                        }
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                            if (dy > dp(58)) {
                                onMinimize()
                                return@setOnTouchListener true
                            } else if (dy < -dp(58)) {
                                onOpenQueue()
                                return@setOnTouchListener true
                            }
                            if (kotlin.math.abs(dx) < dp(12) && kotlin.math.abs(dy) < dp(12)) {
                                val nowTap = SystemClock.uptimeMillis()
                                val tapX = ev.x
                                val prevTap = (v.getTag(0x50740001) as? Long) ?: 0L
                                if (nowTap - prevTap < 290L) {
                                    v.setTag(0x50740001, 0L)
                                    (v.getTag(0x50740002) as? Runnable)?.let { v.removeCallbacks(it) }
                                    val w = v.width.coerceAtLeast(1).toFloat()
                                    when {
                                        tapX < w * 0.32f -> { val t = (lastPosMs - 10_000L).coerceAtLeast(0L); onSeekMs(t) }
                                        tapX > w * 0.68f -> { val t = (lastPosMs + 10_000L).coerceAtMost(lastDurMs.coerceAtLeast(1L)); onSeekMs(t) }
                                        else -> { favBtn.performClick() }
                                    }
                                } else {
                                    v.setTag(0x50740001, nowTap)
                                    val singleRun = Runnable { onPlayPause() }
                                    v.setTag(0x50740002, singleRun)
                                    v.postDelayed(singleRun, 210L)
                                }
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        artImg = SketchArtworkView(ctx).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, dp(22).toFloat())
                }
            }
            clipToOutline = true
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artFrame.addView(artImg)
        artWrap.clipChildren = false; artWrap.clipToPadding = false
        artWrap.addView(artFrame)
        leftStage.clipChildren = false; leftStage.clipToPadding = false
        leftStage.addView(artWrap)

        visualizer = SpectrumVisualizerView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(256), dp(24)).apply { bottomMargin = dp(12) }
        }
        leftStage.addView(visualizer)

        val infoRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
        }
        titleTv = TextView(ctx).apply {
            setPadding(dp(4), 0, dp(4), 0)
            text = "PlayTube Music"; textSize = 19.5f; setTypeface(null, Typeface.BOLD)
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1; isSelected = true; setHorizontallyScrolling(true); isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(18))
        }
        artistTv = TextView(ctx).apply {
            text = "YouTube"; textSize = 13.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        }
        textCol.addView(titleTv); textCol.addView(artistTv)
        favBtn = LiquidHeartView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener {
                val nextFav = !lastFavState
                lastFavState = nextFav
                favLockUntilMs = SystemClock.uptimeMillis() + 750L
                IconMicroAnim.heartPop(this)
                setLiked(nextFav, animate = true)
                if (nextFav && ::heartsOverlay.isInitialized) heartsOverlay.burstFromView(this, this@MusicModeView)
                onToggleFavorite()
            }
        }
        infoRow.addView(textCol); infoRow.addView(favBtn)
        rightStage.addView(infoRow)

        posTv = TextView(ctx).apply { text = "0:00"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        durTv = TextView(ctx).apply {
            isClickable = true
            setPadding(dp(6), dp(2), dp(2), dp(2))
            setOnClickListener {
                showRemainingTime = !showRemainingTime
                IconMicroAnim.softPop(this)
                val rem = (lastDurMs - lastPosMs).coerceAtLeast(0L)
                text = if (showRemainingTime && lastDurMs > 0L) "-${formatTime(rem)}" else formatTime(lastDurMs)
            }
            text = "0:00"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.END }

        squigglySeek = ObsidianSquigglySeekBar(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36))
            onSeekPreview = { ms -> posTv.text = formatTime(ms) }
            onSeekCommitted = { ms -> onSeekMs(ms) }
        }
        rightStage.addView(squigglySeek)

        val timeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        timeRow.addView(posTv); timeRow.addView(durTv)
        rightStage.addView(timeRow)

        val ctrlRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            clipChildren = false; clipToPadding = false
            setPadding(0, dp(4), 0, dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        fun makeIconBtn(size: Int, onClick: (ImageView) -> Unit) = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(7), 0, dp(7), 0) }
            AppTheme.attachBounce(this); setOnClickListener { onClick(this) }
        }
        btnShuffle = makeIconBtn(42) { IconMicroAnim.softPop(it); showModeToast(if (lastShuffleState) "Shuffle OFF" else "Shuffle ON"); onToggleShuffle() }
        fun attachSkipOrHoldSeek(btn: ImageView, isForward: Boolean, onTapSkip: () -> Unit) {
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            var downAt = 0L
            var holdStarted = false
            var holdTicks = 0
            var totalDeltaSec = 0
            val seekRunnable = object : Runnable {
                override fun run() {
                    if (!holdStarted) {
                        holdStarted = true
                        holdTicks = 0
                        totalDeltaSec = 0
                        btn.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110L).start()
                    }
                    holdTicks++
                    val stepSec = if (holdTicks > 6) 5 else 3
                    val dir = if (isForward) 1 else -1
                    totalDeltaSec += stepSec * dir
                    if (lastDurMs <= 0L) return
                    val dur = lastDurMs
                    val target = (lastPosMs + (stepSec * 1000L * dir)).coerceIn(0L, dur)
                    lastPosMs = target
                    onSeekMs(target)
                    // seekBar updated via live state tick
                    posTv.text = formatTime(target)
                    val arrow = if (isForward) "⏩ +" else "⏪ "
                    showModeToast("$arrow${totalDeltaSec}s  (${formatTime(target)})")
                    h.postDelayed(this, 190L)
                }
            }
            btn.setOnClickListener(null)
            btn.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        downAt = System.currentTimeMillis()
                        holdStarted = false
                        v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(85L).start()
                        h.removeCallbacks(seekRunnable)
                        h.postDelayed(seekRunnable, 320L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        h.removeCallbacks(seekRunnable)
                        v.animate().scaleX(1f).scaleY(1f).setDuration(150L).start()
                        if (!holdStarted && ev.actionMasked == MotionEvent.ACTION_UP && (System.currentTimeMillis() - downAt) < 420L) {
                            IconMicroAnim.skipNudge(v, isForward)
                            onTapSkip()
                        }
                        holdStarted = false
                        true
                    }
                    else -> true
                }
            }
        }

        btnPrev = makeIconBtn(52) { IconMicroAnim.skipNudge(it, false); onPrev() }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(28), Color.WHITE))
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(66), dp(66)).apply { setMargins(dp(12), 0, dp(12), 0) }
            AppTheme.attachBounce(this); setOnClickListener { IconMicroAnim.playPausePop(this); onPlayPause() }
        }
        TouchSoundEngine.tagSound(btnPlayPause, TouchSoundEngine.SoundType.PLAY_PAUSE)
        btnNext = makeIconBtn(52) { IconMicroAnim.skipNudge(it, true); onNext() }
        attachSkipOrHoldSeek(btnPrev, false) { onPrev() }
        attachSkipOrHoldSeek(btnNext, true) { onNext() }
        btnRepeat = makeIconBtn(42) { IconMicroAnim.spin360(it); val nxt = when (lastRepeatState) { RepeatMode.OFF -> "Repeat All"; RepeatMode.ALL -> "Repeat One"; RepeatMode.ONE -> "Repeat OFF" }; showModeToast(nxt); onCycleRepeat() }

        ctrlRow.addView(btnShuffle); ctrlRow.addView(btnPrev); ctrlRow.addView(btnPlayPause); ctrlRow.addView(btnNext); ctrlRow.addView(btnRepeat)
        rightStage.addView(ctrlRow)

        val bottomScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(2), dp(4), dp(2), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
        }
        fun addPill(btn: IconPillButton) {
            btn.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
            bottomRow.addView(btn)
        }
        chipDownload = IconPillButton(ctx, "Download") { onDownload() }
        chipSpeed = IconPillButton(ctx, "Quality / Speed") { onOpenVideoSettings() }
        chipSleep = IconPillButton(ctx, "Sleep") { onCycleSleep() }
        chipAutoplay = IconPillButton(ctx, "Autoplay") { onToggleAutoPlay() }
        chipShare = IconPillButton(ctx, "Share") { onShare() }
        addPill(chipDownload); addPill(chipSpeed); addPill(chipSleep); addPill(chipAutoplay); addPill(chipShare)
        bottomScroll.addView(bottomRow)
        rightStage.addView(bottomScroll)

        bodyContainer.addView(leftStage)
        bodyContainer.addView(rightStage)
        mainScroll.addView(bodyContainer)

        lyricsContainer = FrameLayout(ctx).apply {
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        lyricsView = ObsidianLyricsView(ctx) { seekToMs -> onSeekMs(seekToMs) }.apply {
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        lyricsContainer.addView(lyricsView)

        stageFrame.addView(mainScroll)
        stageFrame.addView(lyricsContainer)
        outerCol.addView(stageFrame)
        addView(outerCol)

        modeToastPill = TextView(ctx).apply {
            textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(16), dp(7), dp(16), dp(7))
            background = OriginalButtonEngine.overlayPill(NeumorphStyle.accentColor(true), highlighted = false)
            visibility = View.GONE
            alpha = 0f
            elevation = dp(14).toFloat()
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(126)
            }
        }
        addView(modeToastPill)

        heartsOverlay = FloatingHeartsOverlay(ctx).apply {
            elevation = dp(16).toFloat()
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        addView(heartsOverlay)

        applyTheme()
        setLandscapeMode(UiIcons.isLandscape(ctx))
    }


    private fun showModeToast(@Suppress("UNUSED_PARAMETER") msg: String) {}

    private fun setLyricsVisible(open: Boolean) {
        if (isLyricsOpen == open) return
        isLyricsOpen = open
        updateLyricsBtnStyle()
        if (open) {
            lyricsView.loadForTrack(currentTrackKey, currentTitle, currentArtist)
            lyricsContainer.visibility = View.VISIBLE
            lyricsContainer.animate().alpha(1f).setDuration(220L).start()
            mainScroll.animate().alpha(0.06f).setDuration(200L).withEndAction {
                if (isLyricsOpen) mainScroll.visibility = View.INVISIBLE
            }.start()
        } else {
            mainScroll.visibility = View.VISIBLE
            mainScroll.animate().alpha(1f).setDuration(220L).start()
            lyricsContainer.animate().alpha(0f).setDuration(190L).withEndAction {
                if (!isLyricsOpen) lyricsContainer.visibility = View.GONE
            }.start()
        }
    }

    private fun updateLyricsBtnStyle() {
        val p = AppTheme.of(context)
        if (isLyricsOpen) {
            btnLyrics.background = NeumorphStyle.oval(p.isDark, NeumorphStyle.accentTintBg(p.isDark))
            btnLyrics.setImageDrawable(UiIcons.lyrics(dp(17), NeumorphStyle.accentColor(p.isDark)))
        } else {
            btnLyrics.background = NeumorphStyle.oval(p.isDark)
            btnLyrics.setImageDrawable(UiIcons.lyrics(dp(17), p.textPrimary))
        }
        PremiumGlass.apply3d(btnLyrics, 3f, p.isDark)
    }

    private fun updatePlayPauseMorph(playing: Boolean) {
        if (lastMorphPlaying == playing) return
        lastMorphPlaying = playing
        val p = AppTheme.of(context)
        btnPlayPause.clearColorFilter(); btnPlayPause.imageTintList = null
        btnPlayPause.background = OriginalButtonEngine.accentOval(NeumorphStyle.accentColor(p.isDark), p.isDark)
        PremiumGlass.apply3d(btnPlayPause, 10f, p.isDark)
        btnPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(28), Color.WHITE) else AppIcons.play(dp(28), Color.WHITE))
    }

    private var lastRespW = -1
    private var lastRespH = -1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != lastRespW || h != lastRespH)) {
            post { applyResponsiveSize(w, h) }
        }
    }

    fun applyResponsiveSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        lastRespW = w; lastRespH = h
        val wideLand = (w > dp(440) && w > h * 1.12f)
        val compact = (w < dp(320) || h < dp(560))
        isLandLayout = wideLand
        qualityBadge.visibility = if (w < dp(325)) View.GONE else View.VISIBLE

        if (wideLand) {
            bodyContainer.orientation = LinearLayout.HORIZONTAL
            leftStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f).apply { marginEnd = dp(12) }
            rightStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f)
            val artSz = minOf(h - dp(124), (w * 0.36f).toInt()).coerceIn(dp(116), dp(224))
            artWrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, artSz + dp(14)).apply { bottomMargin = dp(4) }
            artFrame.layoutParams = LayoutParams(artSz, artSz, Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams((artSz * 0.88f).toInt().coerceIn(dp(110), dp(210)), dp(20))
        } else {
            bodyContainer.orientation = LinearLayout.VERTICAL
            leftStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            rightStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val maxByW = (w - dp(54)).coerceAtLeast(dp(110))
            val maxByH = (h * (if (h < dp(500)) 0.31f else 0.37f)).toInt().coerceAtLeast(dp(110))
            val artSz = minOf(maxByW, maxByH).coerceIn(dp(112), dp(304))
            artWrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, artSz + dp(if (compact) 14 else 28)).apply {
                topMargin = dp(if (compact) 2 else 4)
                bottomMargin = dp(if (compact) 6 else 10)
            }
            artFrame.layoutParams = LayoutParams(artSz, artSz, Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams((artSz * 0.84f).toInt().coerceIn(dp(110), dp(256)), dp(if (compact) 18 else 24)).apply {
                bottomMargin = dp(if (compact) 6 else 12)
            }
        }

        val playSz = if (compact) dp(54) else dp(66)
        val skipSz = if (compact) dp(42) else dp(52)
        val sideSz = if (compact) dp(34) else dp(42)
        val playM = if (compact) dp(8) else dp(12)
        val sideM = if (compact) dp(5) else dp(8)
        btnPlayPause.layoutParams = LinearLayout.LayoutParams(playSz, playSz).apply { setMargins(playM, 0, playM, 0) }
        btnPrev.layoutParams = LinearLayout.LayoutParams(skipSz, skipSz).apply { setMargins(sideM, 0, sideM, 0) }
        btnNext.layoutParams = LinearLayout.LayoutParams(skipSz, skipSz).apply { setMargins(sideM, 0, sideM, 0) }
        btnShuffle.layoutParams = LinearLayout.LayoutParams(sideSz, sideSz).apply { setMargins(sideM, 0, sideM, 0) }
        btnRepeat.layoutParams = LinearLayout.LayoutParams(sideSz, sideSz).apply { setMargins(sideM, 0, sideM, 0) }
        titleTv.textSize = if (compact) 17f else 21f
    }

    fun setLandscapeMode(land: Boolean) {
        if (width > 0 && height > 0) {
            applyResponsiveSize(width, height)
            return
        }
        if (isLandLayout == land) return
        isLandLayout = land
        if (land) {
            bodyContainer.orientation = LinearLayout.HORIZONTAL
            leftStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f).apply { marginEnd = dp(16) }
            rightStage.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f)
            artWrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224)).apply { bottomMargin = dp(6) }
            artFrame.layoutParams = LayoutParams(dp(208), dp(208), Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams(dp(196), dp(22))
        } else {
            bodyContainer.orientation = LinearLayout.VERTICAL
            leftStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            rightStage.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            artWrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340)).apply { topMargin = dp(4); bottomMargin = dp(10) }
            artFrame.layoutParams = LayoutParams(dp(304), dp(304), Gravity.CENTER)
            visualizer.layoutParams = LinearLayout.LayoutParams(dp(256), dp(24)).apply { bottomMargin = dp(12) }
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

    private fun detectLocalQualityLabel(song: LocalSong): String {
        val dn = song.displayName.lowercase(Locale.US)
        return when {
            dn.endsWith(".flac") -> "FLAC • LOSSLESS"
            dn.endsWith(".wav") -> "WAV • LOSSLESS"
            dn.endsWith(".m4a") || dn.endsWith(".aac") -> "M4A • HQ AAC"
            dn.endsWith(".mp3") -> "MP3 • HQ"
            dn.endsWith(".opus") || dn.endsWith(".webm") -> "OPUS • HQ"
            else -> "LOCAL AUDIO"
        }
    }

    private fun setViewBlur(v: View, r: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                v.setRenderEffect(if (r > 0.6f) android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP) else null)
            } catch (_: Throwable) {}
        }
    }

    private fun blurSwapText(tv: TextView, newText: String) {
        val oldText = tv.text?.toString().orEmpty()
        if (oldText == newText) return
        (tv.tag as? android.animation.ValueAnimator)?.cancel()
        if (oldText.isBlank() || visibility != View.VISIBLE) {
            setViewBlur(tv, 0f); tv.alpha = 1f; tv.text = newText; return
        }
        var swapped = false
        val maxB = dp(10).toFloat().coerceIn(8f, 20f)
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320L; interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                if (f < 0.42f) {
                    val t = f / 0.42f
                    tv.alpha = 1f - 0.85f * t; setViewBlur(tv, maxB * t)
                } else {
                    if (!swapped) { swapped = true; tv.text = newText }
                    val t = ((f - 0.42f) / 0.58f).coerceIn(0f, 1f)
                    tv.alpha = 0.15f + 0.85f * t; setViewBlur(tv, maxB * (1f - t))
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (!swapped) tv.text = newText; tv.alpha = 1f; setViewBlur(tv, 0f) }
                override fun onAnimationCancel(a: android.animation.Animator) { if (!swapped) tv.text = newText; tv.alpha = 1f; setViewBlur(tv, 0f) }
            })
        }
        tv.tag = anim; anim.start()
    }

    private fun blurRevealArt() {
        if (visibility != View.VISIBLE) return
        (artImg.tag as? android.animation.ValueAnimator)?.cancel()
        val maxB = dp(9).toFloat().coerceIn(7f, 18f)
        val anim = android.animation.ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 380L; interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { a -> setViewBlur(artImg, maxB * (a.animatedValue as Float)) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { setViewBlur(artImg, 0f) }
                override fun onAnimationCancel(a: android.animation.Animator) { setViewBlur(artImg, 0f) }
            })
        }
        artImg.tag = anim; anim.start()
    }

    fun setLocalSongMode(isLocal: Boolean, song: LocalSong? = null) {
        isLocalTrackMode = isLocal
        val p = AppTheme.of(context)
        if (isLocal && song != null) {
            lastArtVid = "local_${song.id}"
            currentTrackKey = lastArtVid
            if (currentTitle != song.title || titleTv.text.isNullOrBlank()) blurSwapText(titleTv, song.title)
            if (currentArtist != song.artist || artistTv.text.isNullOrBlank()) blurSwapText(artistTv, song.artist)
            currentTitle = song.title
            currentArtist = song.artist
            modePill.visibility = View.GONE
            qualityBadge.visibility = View.VISIBLE
            qualityBadge.text = detectLocalQualityLabel(song)
            chipDownload.visibility = View.GONE
            chipSpeed.visibility = View.GONE
            chipShare.visibility = View.VISIBLE
            favBtn.visibility = View.VISIBLE
            val targetKey = "local_${song.id}"
            LocalArtLoader.loadBitmapOnly(context, song) { bmp ->
                if (currentTrackKey != targetKey) return@loadBitmapOnly
                artImg.setArtwork(targetKey, bmp, animate = true)
                blurRevealArt()
                meshBg.updateFromBitmap(bmp)
                val pal = meshBg.getPaletteColors()
                squigglySeek.setPaletteColors(pal)
                visualizer.setPaletteColors(pal)
                lastMorphPlaying = null
                updatePlayPauseMorph(LocalAudioPlayer.isPlaying())
                PlayBridge.localArtwork = bmp
                PlayBridge.serviceUpdater?.invoke()
            }
            if (isLyricsOpen) lyricsView.loadForTrack(currentTrackKey, currentTitle, currentArtist)
        } else {
            modePill.visibility = View.VISIBLE
            modePill.update(
                UiIcons.video(dp(15), p.textPrimary),
                "Video",
                p.textPrimary,
                PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
            )
            qualityBadge.visibility = View.VISIBLE
            qualityBadge.text = "YT • HQ"
            chipDownload.visibility = View.VISIBLE
            chipSpeed.visibility = View.VISIBLE
            chipShare.visibility = View.VISIBLE
            favBtn.visibility = View.VISIBLE
            lastArtVid = ""
            artImg.isDarkTheme = p.isDark
        }
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        meshBg.isDarkTheme = p.isDark
        artImg.isDarkTheme = p.isDark
        PremiumGlass.apply3d(artFrame, 12f, p.isDark)
        val pal = meshBg.getPaletteColors()
        squigglySeek.isDarkTheme = p.isDark
        squigglySeek.setPaletteColors(pal)
        visualizer.setPaletteColors(pal)
        lyricsView.applyTheme()

        grabHandle.background = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(if (p.isDark) Color.parseColor("#44FFFFFF") else Color.parseColor("#33000000"))
        }

        artFrame.background = null
        btnMin.background = NeumorphStyle.oval(p.isDark)
        btnMin.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        PremiumGlass.apply3d(btnMin, 3f, p.isDark)

        modePill.update(
            UiIcons.video(dp(15), p.textPrimary),
            "Video",
            p.textPrimary,
            PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        )
        qualityBadge.setTextColor(p.textSecondary)
        qualityBadge.background = PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(11).toFloat(), dp(1), p.isDark)
        PremiumGlass.apply3d(qualityBadge, 4f, p.isDark)

        updateLyricsBtnStyle()
        btnAudio.background = NeumorphStyle.oval(p.isDark)
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(17), p.textPrimary))
        PremiumGlass.apply3d(btnAudio, 3f, p.isDark)

        btnEq.background = NeumorphStyle.oval(p.isDark)
        btnEq.setImageDrawable(UiIcons.equalizer(dp(17), p.textPrimary))
        PremiumGlass.apply3d(btnEq, 3f, p.isDark)

        btnQueueTop.background = NeumorphStyle.oval(p.isDark)
        btnQueueTop.setImageDrawable(UiIcons.queueList(dp(17), p.textPrimary))
        PremiumGlass.apply3d(btnQueueTop, 3f, p.isDark)

        visualizer.isDarkTheme = p.isDark
        titleTv.setTextColor(p.textPrimary)
        artistTv.setTextColor(p.textSecondary)
        posTv.setTextColor(p.textSecondary)
        durTv.setTextColor(p.textSecondary)

        btnPrev.background = NeumorphStyle.oval(p.isDark)
        btnPrev.setImageDrawable(UiIcons.skipPrev(dp(21), p.textPrimary))
        PremiumGlass.apply3d(btnPrev, 3.5f, p.isDark)

        btnNext.background = NeumorphStyle.oval(p.isDark)
        btnNext.setImageDrawable(UiIcons.skipNext(dp(21), p.textPrimary))
        PremiumGlass.apply3d(btnNext, 3.5f, p.isDark)

        lastMorphPlaying = null
        updatePlayPauseMorph(lastKnownPlaying)

        val chipBg = PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
        chipSpeed.update(AppIcons.settings(dp(14), p.textPrimary), "Quality / Speed", p.textPrimary, chipBg)
        chipDownload.update(UiIcons.download(dp(14), p.textPrimary), "Download", p.textPrimary, PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark))
        chipShare.update(AppIcons.share(dp(14), p.textPrimary), "Share", p.textPrimary, PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark))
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
        if (title.isNotBlank()) {
            if (currentTitle != title || titleTv.text.isNullOrBlank()) blurSwapText(titleTv, title)
            currentTitle = title
        }
        if (channel.isNotBlank()) {
            if (currentArtist != channel || artistTv.text.isNullOrBlank()) blurSwapText(artistTv, channel)
            currentArtist = channel
        }
        if (!isLocalTrackMode && videoId.length == 11 && videoId != lastArtVid) {
            lastArtVid = videoId; currentTrackKey = videoId
            val artUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            val capturedVid = videoId
            val fast = ThumbLoader.getCached(artUrl)
                ?: ThumbLoader.getCached("https://i.ytimg.com/vi/$videoId/mqdefault.jpg")
                ?: ThumbLoader.getCached("https://i.ytimg.com/vi/$videoId/sddefault.jpg")
            if (fast != null) {
                artImg.setArtwork(capturedVid, fast, animate = true); blurRevealArt()
                meshBg.updateFromBitmap(fast)
                val pal = meshBg.getPaletteColors()
                squigglySeek.setPaletteColors(pal); visualizer.setPaletteColors(pal)
                lastMorphPlaying = null; updatePlayPauseMorph(playing)
            }
            ObsidianArtPalette.fetchHdUrlBitmap(artUrl) { bmp ->
                if (lastArtVid != capturedVid || bmp == null) return@fetchHdUrlBitmap
                artImg.setArtwork(capturedVid, bmp, animate = (fast == null))
                if (fast == null) blurRevealArt()
                meshBg.updateFromBitmap(bmp)
                val pal = meshBg.getPaletteColors()
                squigglySeek.setPaletteColors(pal); visualizer.setPaletteColors(pal)
                lastMorphPlaying = null; updatePlayPauseMorph(playing)
            }
            if (isLyricsOpen) lyricsView.loadForTrack(currentTrackKey, currentTitle, currentArtist)
        }

        lastKnownPlaying = playing
        lastDurMs = durMs.coerceAtLeast(0L)
        lastPosMs = if (lastDurMs > 0L) posMs.coerceIn(0L, lastDurMs) else posMs.coerceAtLeast(0L)
        val activeVisible = playing && visibility == VISIBLE
        meshBg.isPlaying = activeVisible
        visualizer.isPlaying = activeVisible
        updatePlayPauseMorph(playing)

        val targetScale = if (playing) 1f else 0.85f
        if (abs(artFrame.scaleX - targetScale) > 0.01f) {
            artFrame.animate().scaleX(targetScale).scaleY(targetScale).setDuration(340L)
                .setInterpolator(if (playing) android.view.animation.OvershootInterpolator(0.85f) else DecelerateInterpolator(1.8f))
                .start()
        }

        durationMs = durMs.coerceAtLeast(0L)
        val remMs = (durationMs - lastPosMs).coerceAtLeast(0L)
        durTv.text = if (showRemainingTime && durationMs > 0L) "-${formatTime(remMs)}" else formatTime(durationMs)
        posTv.text = formatTime(lastPosMs)
        squigglySeek.updatePlayback(lastPosMs, durationMs, activeVisible)
        if (isLyricsOpen) lyricsView.updatePosition(lastPosMs)

        val favTrackChanged = videoId.isNotBlank() && videoId != lastFavTrackId
        if (favTrackChanged) {
            lastFavTrackId = videoId
            favLockUntilMs = 0L
        }
        val allowFavSync = favTrackChanged || SystemClock.uptimeMillis() >= favLockUntilMs
        lastShuffleState = shuffle
        lastRepeatState = repeat

        if (favBtn.background == null) favBtn.background = FluidTransitions.borderlessBg(context)
        favBtn.setIdleColor(p.textSecondary)
        if (allowFavSync) {
            lastFavState = isFav
            favBtn.setLiked(isFav, animate = false)
        }
        favBtn.elevation = 0f

        val acc = NeumorphStyle.accentColor(p.isDark)
        btnShuffle.setImageDrawable(UiIcons.shuffle(dp(18), if (shuffle) acc else p.textSecondary))
        btnShuffle.background = if (shuffle) NeumorphStyle.oval(p.isDark, NeumorphStyle.accentTintBg(p.isDark)) else NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(btnShuffle, 2.5f, p.isDark)

        val repOn = repeat != RepeatMode.OFF
        btnRepeat.setImageDrawable(UiIcons.repeat(dp(18), if (repOn) acc else p.textSecondary, repeat == RepeatMode.ONE))
        btnRepeat.background = if (repOn) NeumorphStyle.oval(p.isDark, NeumorphStyle.accentTintBg(p.isDark)) else NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(btnRepeat, 2.5f, p.isDark)

        val sleepActive = sleepMins > 0
        val sleepCol = if (sleepActive) p.chipSelText else p.textPrimary
        chipSleep.update(
            UiIcons.moon(dp(14), sleepCol),
            if (sleepActive) "Sleep: ${sleepMins}m" else "Sleep: Off",
            sleepCol,
            if (sleepActive) NeumorphStyle.chipSelected(dp(13).toFloat(), p.isDark)
            else PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
        )

        val autoCol = if (autoPlay) p.chipSelText else p.textPrimary
        chipAutoplay.update(
            UiIcons.autoplay(dp(14), autoCol),
            if (autoPlay) "Autoplay: ON" else "Autoplay: OFF",
            autoCol,
            if (autoPlay) NeumorphStyle.chipSelected(dp(13).toFloat(), p.isDark)
            else PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
        )
    }
}
