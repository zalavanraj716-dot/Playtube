package com.example.playtube
import android.graphics.Path

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.min

object OriginalButtonEngine {
    enum class SurfaceKind {
        RAISED,
        SELECTED,
        INSET,
        ACCENT_PRIMARY,
        OVERLAY_CIRCLE
    }

    private fun dpF(v: Float): Float = v * Resources.getSystem().displayMetrics.density

    private fun mix(c1: Int, c2: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (Color.alpha(c1) * inv + Color.alpha(c2) * t).toInt().coerceIn(0, 255)
        val r = (Color.red(c1) * inv + Color.red(c2) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * t).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    fun raised(radiusPx: Float, isDark: Boolean, customFill: Int? = null): Drawable {
        val base = customFill ?: NeumorphStyle.cardColor(isDark)
        return OriginalCanvasDrawable(
            kind = SurfaceKind.RAISED,
            radiusPx = radiusPx,
            isOval = false,
            isDark = isDark,
            baseColor = base,
            accentColor = NeumorphStyle.accentColor(isDark)
        )
    }

    fun chipSelected(radiusPx: Float, isDark: Boolean): Drawable {
        return OriginalCanvasDrawable(
            kind = SurfaceKind.SELECTED,
            radiusPx = radiusPx,
            isOval = false,
            isDark = isDark,
            baseColor = NeumorphStyle.accentTintBg(isDark),
            accentColor = NeumorphStyle.accentColor(isDark)
        )
    }

    fun oval(isDark: Boolean, customFill: Int? = null): Drawable {
        val base = customFill ?: NeumorphStyle.cardColor(isDark)
        return OriginalCanvasDrawable(
            kind = SurfaceKind.RAISED,
            radiusPx = 999f,
            isOval = true,
            isDark = isDark,
            baseColor = base,
            accentColor = NeumorphStyle.accentColor(isDark)
        )
    }

    fun inset(radiusPx: Float, isDark: Boolean, customFill: Int? = null): Drawable {
        val base = customFill ?: if (isDark) Color.parseColor("#151923") else Color.parseColor("#E5EBF3")
        return OriginalCanvasDrawable(
            kind = SurfaceKind.INSET,
            radiusPx = radiusPx,
            isOval = false,
            isDark = isDark,
            baseColor = base,
            accentColor = NeumorphStyle.accentColor(isDark)
        )
    }

    fun accentButton(radiusPx: Float, accentColor: Int, isDark: Boolean): Drawable {
        return OriginalCanvasDrawable(
            kind = SurfaceKind.ACCENT_PRIMARY,
            radiusPx = radiusPx,
            isOval = false,
            isDark = isDark,
            baseColor = accentColor,
            accentColor = accentColor
        )
    }

    fun overlayCircle(active: Boolean, accentColor: Int = Color.parseColor("#7C84FF")): Drawable {
        val base = if (active) mix(Color.parseColor("#1C2236"), accentColor, 0.42f) else Color.parseColor("#B6141925")
        return OriginalCanvasDrawable(
            kind = SurfaceKind.OVERLAY_CIRCLE,
            radiusPx = 999f,
            isOval = true,
            isDark = true,
            baseColor = base,
            accentColor = accentColor,
            isActive = active
        )
    }

    fun overlayPill(accentColor: Int = Color.parseColor("#7C84FF"), highlighted: Boolean = false): Drawable {
        val base = if (highlighted) mix(Color.parseColor("#181E30"), accentColor, 0.24f) else Color.parseColor("#C2141925")
        return OriginalCanvasDrawable(
            kind = SurfaceKind.OVERLAY_CIRCLE,
            radiusPx = dpF(18f),
            isOval = false,
            isDark = true,
            baseColor = base,
            accentColor = accentColor,
            isActive = highlighted
        )
    }

    fun fastForwardGlyph(sizePx: Int, color: Int, isRewind: Boolean = false): Drawable {
        return object : Drawable() {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(canvas: Canvas) {
                val w = (bounds.width().takeIf { it > 0 } ?: sizePx).toFloat()
                val h = (bounds.height().takeIf { it > 0 } ?: sizePx).toFloat()
                val ox = bounds.left.toFloat()
                val oy = bounds.top.toFloat()
                val path = Path()
                if (!isRewind) {
                    path.moveTo(ox + w * 0.10f, oy + h * 0.20f)
                    path.lineTo(ox + w * 0.50f, oy + h * 0.50f)
                    path.lineTo(ox + w * 0.10f, oy + h * 0.80f)
                    path.close()
                    path.moveTo(ox + w * 0.50f, oy + h * 0.20f)
                    path.lineTo(ox + w * 0.92f, oy + h * 0.50f)
                    path.lineTo(ox + w * 0.50f, oy + h * 0.80f)
                    path.close()
                } else {
                    path.moveTo(ox + w * 0.90f, oy + h * 0.20f)
                    path.lineTo(ox + w * 0.50f, oy + h * 0.50f)
                    path.lineTo(ox + w * 0.90f, oy + h * 0.80f)
                    path.close()
                    path.moveTo(ox + w * 0.50f, oy + h * 0.20f)
                    path.lineTo(ox + w * 0.08f, oy + h * 0.50f)
                    path.lineTo(ox + w * 0.50f, oy + h * 0.80f)
                    path.close()
                }
                canvas.drawPath(path, p)
            }
            override fun setAlpha(alpha: Int) { p.alpha = alpha }
            override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    class OriginalCanvasDrawable(
        private val kind: SurfaceKind,
        private val radiusPx: Float,
        private val isOval: Boolean,
        private val isDark: Boolean,
        private val baseColor: Int,
        private val accentColor: Int,
        private val isActive: Boolean = false
    ) : Drawable() {

        private var pressed = false
        private var cachedW = -1
        private var cachedH = -1

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val hiRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private val tmpRect = RectF()
        private val bodyRect = RectF()
        private val sheenRect = RectF()

        override fun isStateful(): Boolean = (kind != SurfaceKind.INSET)

        override fun onStateChange(state: IntArray): Boolean {
            if (kind == SurfaceKind.INSET) return false
            val nowPressed = state.contains(android.R.attr.state_pressed)
            if (nowPressed != pressed) {
                pressed = nowPressed
                invalidateSelf()
                return true
            }
            return super.onStateChange(state)
        }

        private fun rebuildShaders(w: Float, h: Float) {
            when (kind) {
                SurfaceKind.RAISED -> {
                    val topC = mix(baseColor, Color.WHITE, if (isDark) 0.08f else 0.42f)
                    val botC = mix(baseColor, Color.BLACK, if (isDark) 0.14f else 0.06f)
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(topC, baseColor, botC), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.05f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#2AFFFFFF") else Color.parseColor("#CCFFFFFF"),
                        if (isDark) Color.parseColor("#22000000") else Color.parseColor("#268899B4"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#44FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.SELECTED -> {
                    val topC = mix(baseColor, Color.WHITE, if (isDark) 0.12f else 0.35f)
                    val botC = mix(baseColor, accentColor, if (isDark) 0.18f else 0.10f)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(topC, baseColor, botC), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.25f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        withAlpha(accentColor, if (isDark) 150 else 135),
                        withAlpha(accentColor, if (isDark) 75 else 65),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.45f,
                        if (isDark) Color.parseColor("#24FFFFFF") else Color.parseColor("#48FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = mix(accentColor, Color.WHITE, 0.20f)
                    val botC = mix(accentColor, Color.parseColor("#2E1D80"), 0.24f)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(topC, accentColor, botC), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.1f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        Color.parseColor("#55FFFFFF"),
                        Color.parseColor("#24000000"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.48f,
                        Color.parseColor("#32FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = mix(baseColor, Color.BLACK, if (isDark) 0.16f else 0.06f)
                    val botC = mix(baseColor, Color.WHITE, if (isDark) 0.04f else 0.25f)
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#3A000000") else Color.parseColor("#2C8898B0"),
                        if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#99FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = null
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val topC = mix(baseColor, Color.WHITE, if (isActive) 0.18f else 0.11f)
                    val botC = mix(baseColor, Color.BLACK, 0.22f)
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.15f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isActive) withAlpha(accentColor, 220) else Color.parseColor("#58FFFFFF"),
                        if (isActive) withAlpha(accentColor, 95) else Color.parseColor("#14FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.48f,
                        Color.parseColor("#2CFFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
            }
        }

        private fun drawShape(canvas: Canvas, rect: RectF, r: Float, paint: Paint) {
            if (isOval) {
                canvas.drawOval(rect, paint)
            } else {
                val safeR = min(r, min(rect.width(), rect.height()) * 0.5f).coerceAtLeast(0f)
                canvas.drawRoundRect(rect, safeR, safeR, paint)
            }
        }

        override fun draw(canvas: Canvas) {
            val b: Rect = bounds
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 1f || h <= 1f) return

            if (b.width() != cachedW || b.height() != cachedH) {
                cachedW = b.width()
                cachedH = b.height()
                rebuildShaders(w, h)
            }

            val pad = when (kind) {
                SurfaceKind.OVERLAY_CIRCLE -> dpF(1.0f)
                SurfaceKind.INSET -> dpF(0.8f)
                else -> dpF(1.6f)
            }
            val pressShift = if (pressed) dpF(0.9f) else 0f

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())

            // 1. Sculpted ambient shadow + top-left lift rim (skip on INSET)
            if (kind != SurfaceKind.INSET) {
                val off = if (pressed) dpF(0.5f) else dpF(1.5f)
                shadowPaint.color = when (kind) {
                    SurfaceKind.OVERLAY_CIRCLE -> Color.parseColor("#55000000")
                    SurfaceKind.ACCENT_PRIMARY -> withAlpha(accentColor, if (isDark) 70 else 65)
                    else -> if (isDark) Color.parseColor("#75070A10") else Color.parseColor("#3B8D9EB8")
                }
                tmpRect.set(pad + off * 0.5f, pad + off, w - pad + off * 0.2f, h - pad + off * 0.55f)
                drawShape(canvas, tmpRect, radiusPx, shadowPaint)

                if (kind == SurfaceKind.RAISED || kind == SurfaceKind.SELECTED) {
                    hiRimPaint.color = if (isDark) Color.parseColor("#223E4B68") else Color.parseColor("#B8FFFFFF")
                    tmpRect.set(pad - off * 0.45f, pad - off * 0.55f, w - pad - off * 0.4f, h - pad - off * 0.45f)
                    drawShape(canvas, tmpRect, radiusPx, hiRimPaint)
                }
            }

            // 2. Sculpted main body
            bodyRect.set(pad, pad + pressShift, w - pad, h - pad + pressShift * 0.4f)
            drawShape(canvas, bodyRect, radiusPx, bodyPaint)

            // 3. Soft top specular glass sheen
            if (sheenPaint.shader != null && !pressed) {
                val inset = dpF(1.1f)
                sheenRect.set(
                    bodyRect.left + inset,
                    bodyRect.top + inset * 0.7f,
                    bodyRect.right - inset,
                    bodyRect.top + bodyRect.height() * 0.52f
                )
                drawShape(canvas, sheenRect, (radiusPx - inset).coerceAtLeast(0f), sheenPaint)
            }

            // 4. Tactile pressed depth tint
            if (pressed) {
                pressPaint.color = when (kind) {
                    SurfaceKind.OVERLAY_CIRCLE, SurfaceKind.ACCENT_PRIMARY -> Color.parseColor("#26000000")
                    else -> if (isDark) Color.parseColor("#28000000") else Color.parseColor("#184E5A78")
                }
                drawShape(canvas, bodyRect, radiusPx, pressPaint)
            }

            // 5. Crisp sculpted rim stroke
            val halfStroke = borderPaint.strokeWidth * 0.5f
            tmpRect.set(
                bodyRect.left + halfStroke,
                bodyRect.top + halfStroke,
                bodyRect.right - halfStroke,
                bodyRect.bottom - halfStroke
            )
            drawShape(canvas, tmpRect, (radiusPx - halfStroke).coerceAtLeast(0f), borderPaint)

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
            borderPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bodyPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
