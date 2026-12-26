package com.example.playtube

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

object PremiumGlass {
    fun rect(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, botColor)).apply {
            cornerRadius = radiusPx
            setStroke(strokePx, strokeColor)
        }
        val sheenTop = if (isDark) Color.parseColor("#30FFFFFF") else Color.parseColor("#88FFFFFF")
        val sheenMid = if (isDark) Color.parseColor("#0BFFFFFF") else Color.parseColor("#22FFFFFF")
        val sheenBot = if (isDark) Color.parseColor("#14A5C8FF") else Color.parseColor("#18B8D4FF")
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(sheenTop, sheenMid, Color.TRANSPARENT, sheenBot)
        ).apply {
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
        }
        val innerRim = GradientDrawable().apply {
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
            setColor(Color.TRANSPARENT)
            setStroke(
                strokePx.coerceAtLeast(1),
                if (isDark) Color.parseColor("#2AFFFFFF") else Color.parseColor("#66FFFFFF")
            )
        }
        return LayerDrawable(arrayOf(base, sheen, innerRim)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
            setLayerInset(2, strokePx, strokePx, strokePx, strokePx * 2)
        }
    }

    fun oval(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, botColor)).apply {
            shape = GradientDrawable.OVAL
            setStroke(strokePx, strokeColor)
        }
        val sheenTop = if (isDark) Color.parseColor("#38FFFFFF") else Color.parseColor("#90FFFFFF")
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(sheenTop, Color.TRANSPARENT, if (isDark) Color.parseColor("#1AA5C8FF") else Color.parseColor("#20A8CEFF"))
        ).apply {
            shape = GradientDrawable.OVAL
        }
        return LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
    }
}

class WaterRippleOverlayView(ctx: Context) : View(ctx) {
    private class Ripple {
        var active = false
        var x = 0f
        var y = 0f
        var startMs = 0L
    }

    var isDarkTheme: Boolean = true
    private val pool = Array(6) { Ripple() }
    private var nextIdx = 0
    private val screenLoc = IntArray(2)
    private val durationMs = 430f
    private val density = ctx.resources.displayMetrics.density
    private val maxRadius = 56f * density

    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun spawn(rawX: Float, rawY: Float) {
        getLocationOnScreen(screenLoc)
        val r = pool[nextIdx]
        nextIdx = (nextIdx + 1) % pool.size
        r.x = rawX - screenLoc[0]
        r.y = rawY - screenLoc[1]
        r.startMs = SystemClock.uptimeMillis()
        r.active = true
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var anyActive = false
        val primaryRgb = if (isDarkTheme) Color.rgb(138, 224, 255) else Color.rgb(66, 146, 255)
        val coreRgb = if (isDarkTheme) Color.rgb(235, 248, 255) else Color.rgb(122, 188, 255)

        for (r in pool) {
            if (!r.active) continue
            val t = (now - r.startMs) / durationMs
            if (t >= 1f) {
                r.active = false
                continue
            }
            anyActive = true
            val inv = 1f - t
            val ease = 1f - inv * inv * inv

            // Soft center splash glow
            if (t < 0.48f) {
                val gt = 1f - (t / 0.48f)
                glowFillPaint.color = primaryRgb
                glowFillPaint.alpha = (gt * gt * (if (isDarkTheme) 62f else 48f)).toInt().coerceIn(0, 255)
                canvas.drawCircle(r.x, r.y, (8f + 22f * ease) * density, glowFillPaint)
            }

            // Primary expanding water ring
            val rad1 = 5f * density + maxRadius * ease
            outerRingPaint.color = primaryRgb
            outerRingPaint.strokeWidth = (2.8f - 1.8f * t) * density
            outerRingPaint.alpha = (inv * inv * (if (isDarkTheme) 175f else 145f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(r.x, r.y, rad1, outerRingPaint)

            // Secondary pebble echo ring
            if (t > 0.14f) {
                val t2 = (t - 0.14f) / 0.86f
                val inv2 = 1f - t2
                val ease2 = 1f - inv2 * inv2 * inv2
                val rad2 = 4f * density + (maxRadius * 0.72f) * ease2
                innerRingPaint.color = coreRgb
                innerRingPaint.strokeWidth = (1.8f - 1.0f * t2) * density
                innerRingPaint.alpha = (inv2 * inv2 * (if (isDarkTheme) 135f else 110f)).toInt().coerceIn(0, 255)
                canvas.drawCircle(r.x, r.y, rad2, innerRingPaint)
            }
        }
        if (anyActive) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        for (r in pool) r.active = false
        super.onDetachedFromWindow()
    }
}

class PremiumShimmerView(ctx: Context) : View(ctx) {
    var isDarkTheme: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                rebuildShader()
                invalidate()
            }
        }
    var isGridMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var compactMode: Boolean = false

    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density
    private val rect = RectF()
    private val shimmerMatrix = Matrix()
    private var shimmerShader: LinearGradient? = null
    private var phase = 0f

    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val animator = ValueAnimator.ofFloat(-0.6f, 1.6f).apply {
        duration = 1150L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    private fun rebuildShader() {
        val w = width.toFloat().coerceAtLeast(300f)
        val c0 = Color.TRANSPARENT
        val c1 = if (isDarkTheme) Color.parseColor("#2AFFFFFF") else Color.parseColor("#80FFFFFF")
        shimmerShader = LinearGradient(0f, 0f, w * 0.55f, dpF(40f), intArrayOf(c0, c1, c0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        sheenPaint.shader = shimmerShader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE && !animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun drawBone(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float) {
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, radius, radius, bonePaint)
        canvas.drawRoundRect(rect, radius, radius, sheenPaint)
    }

    private fun drawSkeletonCard(canvas: Canvas, left: Float, top: Float, cardW: Float): Float {
        val pad = dpF(8f)
        val thumbW = cardW - pad * 2f
        val thumbH = thumbW * 9f / 16f
        val metaH = dpF(56f)
        val cardH = pad + thumbH + dpF(10f) + metaH

        rect.set(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rect, dpF(18f), dpF(18f), cardBgPaint)
        canvas.drawRoundRect(rect, dpF(18f), dpF(18f), cardStrokePaint)

        drawBone(canvas, left + pad, top + pad, left + pad + thumbW, top + pad + thumbH, dpF(14f))

        val avR = dpF(17f)
        val avCx = left + pad + avR
        val avCy = top + pad + thumbH + dpF(26f)
        canvas.drawCircle(avCx, avCy, avR, bonePaint)
        canvas.drawCircle(avCx, avCy, avR, sheenPaint)

        val textL = avCx + avR + dpF(10f)
        val textR = left + cardW - pad - dpF(14f)
        drawBone(canvas, textL, avCy - dpF(13f), textR, avCy - dpF(1f), dpF(6f))
        drawBone(canvas, textL, avCy + dpF(5f), textL + (textR - textL) * 0.58f, avCy + dpF(15f), dpF(5f))
        return cardH
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        if (w <= 0f) return
        if (shimmerShader == null) rebuildShader()

        cardBgPaint.color = if (isDarkTheme) Color.parseColor("#19FFFFFF") else Color.parseColor("#A8FFFFFF")
        cardStrokePaint.color = if (isDarkTheme) Color.parseColor("#24FFFFFF") else Color.parseColor("#D8E2F0")
        cardStrokePaint.strokeWidth = dpF(1f)
        bonePaint.color = if (isDarkTheme) Color.parseColor("#242838") else Color.parseColor("#DFE6F2")

        shimmerMatrix.setTranslate(w * phase, 0f)
        shimmerShader?.setLocalMatrix(shimmerMatrix)

        val topStart = if (compactMode) dpF(4f) else paddingTop.toFloat() + dpF(6f)
        if (isGridMode && !compactMode) {
            val gap = dpF(10f)
            val cardW = (w - gap * 3f) / 2f
            var y = topStart
            for (row in 0 until 2) {
                val h1 = drawSkeletonCard(canvas, gap, y, cardW)
                drawSkeletonCard(canvas, gap * 2f + cardW, y, cardW)
                y += h1 + gap
            }
        } else {
            val side = dpF(10f)
            val cardW = w - side * 2f
            var y = topStart
            val count = if (compactMode) 2 else 3
            for (i in 0 until count) {
                val h = drawSkeletonCard(canvas, side, y, cardW)
                y += h + dpF(10f)
                if (y > height) break
            }
        }
    }
}

class VideoPulseLoaderView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density
    private var phase = 0f

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glassCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val playPath = Path()

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#EE08080E"))
        isClickable = false
        isFocusable = false
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE && !animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        if (cx <= 0f || cy <= 0f) return

        // Expanding glowing pulse rings
        for (i in 0 until 2) {
            val p = (phase + i * 0.5f) % 1f
            val inv = 1f - p
            val rad = dpF(22f) + dpF(34f) * p
            ringPaint.color = if (i == 0) Color.parseColor("#FF4D6D") else Color.parseColor("#7CD8FF")
            ringPaint.strokeWidth = dpF(2.2f) * inv + dpF(0.6f)
            ringPaint.alpha = (inv * inv * 190f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, rad, ringPaint)
        }

        // Frosted glass center medallion
        val pulseScale = 1f + 0.05f * sin(phase * 2.0 * PI).toFloat()
        val baseR = dpF(22f) * pulseScale
        glassCirclePaint.color = Color.parseColor("#CC1E2030")
        canvas.drawCircle(cx, cy, baseR, glassCirclePaint)
        ringPaint.color = Color.parseColor("#66FFFFFF")
        ringPaint.strokeWidth = dpF(1.2f)
        ringPaint.alpha = 160
        canvas.drawCircle(cx, cy, baseR, ringPaint)

        // Centered Play triangle
        val s = dpF(9f) * pulseScale
        playPath.reset()
        playPath.moveTo(cx - s * 0.45f, cy - s * 0.72f)
        playPath.lineTo(cx + s * 0.85f, cy)
        playPath.lineTo(cx - s * 0.45f, cy + s * 0.72f)
        playPath.close()
        canvas.drawPath(playPath, playPaint)
    }
}
