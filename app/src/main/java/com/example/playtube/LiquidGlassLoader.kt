package com.example.playtube

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator

class LiquidGlassVideoLoaderView(ctx: Context) : View(ctx) {
    private fun dpF(v: Float) = v * resources.displayMetrics.density

    private var phase = 0f
    private var anim: ValueAnimator? = null
    private var cw = -1
    private var ch = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val shimmerMat = Matrix()
    private val arcRect = RectF()

    fun applyTheme() {
        cw = -1
        invalidate()
    }

    private fun startAnim() {
        if (anim?.isRunning == true) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1350L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) startAnim() else stopAnim()
    }

    private fun rebuild(w: Float, h: Float) {
        val dark = AppTheme.of(context).isDark
        val cx = w * 0.5f
        val cy = h * 0.5f
        val orbR = dpF(30f)

        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            if (dark) intArrayOf(Color.parseColor("#E60B0E17"), Color.parseColor("#D8121726"))
            else intArrayOf(Color.parseColor("#E0EBF2FC"), Color.parseColor("#D8DCE6F7")),
            null, Shader.TileMode.CLAMP
        )
        shimmerPaint.shader = LinearGradient(
            -w * 0.45f, 0f, w * 0.45f, h * 0.35f,
            if (dark) intArrayOf(Color.TRANSPARENT, Color.parseColor("#18FFFFFF"), Color.TRANSPARENT)
            else intArrayOf(Color.TRANSPARENT, Color.parseColor("#58FFFFFF"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        orbFillPaint.shader = LinearGradient(
            cx - orbR, cy - orbR, cx + orbR, cy + orbR,
            if (dark) Color.parseColor("#34FFFFFF") else Color.parseColor("#CCFFFFFF"),
            if (dark) Color.parseColor("#14FFFFFF") else Color.parseColor("#78EAF0FA"),
            Shader.TileMode.CLAMP
        )
        orbRimPaint.strokeWidth = dpF(1.2f)
        orbRimPaint.shader = SweepGradient(
            cx, cy,
            if (dark) intArrayOf(Color.parseColor("#2AFFFFFF"), Color.parseColor("#66FFFFFF"), Color.parseColor("#20FFFFFF"), Color.parseColor("#A8FFFFFF"), Color.parseColor("#2AFFFFFF"))
            else intArrayOf(Color.parseColor("#78FFFFFF"), Color.parseColor("#DCFFFFFF"), Color.parseColor("#44FFFFFF"), Color.parseColor("#FFFFFFFF"), Color.parseColor("#78FFFFFF")),
            floatArrayOf(0f, 0.16f, 0.42f, 0.68f, 1f)
        )
        trackPaint.strokeWidth = dpF(3.2f)
        trackPaint.color = if (dark) Color.parseColor("#26FFFFFF") else Color.parseColor("#1E000000")
        arcPaint.strokeWidth = dpF(3.2f)
        arcPaint.color = NeumorphStyle.accentColor(dark)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return
        if (width != cw || height != ch) {
            cw = width; ch = height
            rebuild(w, h)
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        shimmerMat.setTranslate((phase * 2.2f - 0.6f) * w, 0f)
        shimmerPaint.shader?.setLocalMatrix(shimmerMat)
        canvas.drawRect(0f, 0f, w, h, shimmerPaint)

        val cx = w * 0.5f
        val cy = h * 0.5f
        val orbR = dpF(30f)
        canvas.drawCircle(cx, cy, orbR, orbFillPaint)
        canvas.drawCircle(cx, cy, orbR - orbRimPaint.strokeWidth * 0.5f, orbRimPaint)

        val ringR = dpF(14.5f)
        arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
        canvas.drawCircle(cx, cy, ringR, trackPaint)
        val startAngle = phase * 360f - 90f
        canvas.drawArc(arcRect, startAngle, 108f, false, arcPaint)
    }
}
