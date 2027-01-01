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
        OVERLAY_CIRCLE,
        GLASS_SHEET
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

    fun glassSurface(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        isOval: Boolean,
        isDark: Boolean
    ): Drawable {
        return OriginalCanvasDrawable(
            kind = SurfaceKind.GLASS_SHEET,
            radiusPx = if (isOval) 999f else radiusPx,
            isOval = isOval,
            isDark = isDark,
            baseColor = topColor,
            accentColor = NeumorphStyle.accentColor(isDark),
            isActive = false,
            customTop = topColor,
            customBot = botColor,
            customStroke = strokeColor
        )
    }

    fun overlayCircle(active: Boolean, accentColor: Int = Color.parseColor("#0A84FF")): Drawable {
        val base = if (active) withAlpha(mix(Color.parseColor("#161A26"), accentColor, 0.48f), 178) else Color.parseColor("#7812141C")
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

    fun overlayPill(accentColor: Int = Color.parseColor("#0A84FF"), highlighted: Boolean = false): Drawable {
        val base = if (highlighted) withAlpha(mix(Color.parseColor("#161A26"), accentColor, 0.30f), 184) else Color.parseColor("#7E12141C")
        return OriginalCanvasDrawable(
            kind = SurfaceKind.OVERLAY_CIRCLE,
            radiusPx = dpF(20f),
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
        private val isActive: Boolean = false,
        private val customTop: Int? = null,
        private val customBot: Int? = null,
        private val customStroke: Int? = null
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

        private fun capAlpha(c: Int, maxA: Int): Int {
            val a = Color.alpha(c).coerceAtMost(maxA)
            return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
        }

        private fun rebuildShaders(w: Float, h: Float) {
            when (kind) {
                SurfaceKind.RAISED -> {
                    val glass = capAlpha(baseColor, if (isDark) 156 else 206)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isDark) 0.12f else 0.50f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, if (isDark) 0.08f else 0.03f), (Color.alpha(glass) * 0.90f).toInt())
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.90f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#3EFFFFFF") else Color.parseColor("#D9FFFFFF"),
                        if (isDark) Color.parseColor("#10FFFFFF") else Color.parseColor("#1A000000"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.44f,
                        if (isDark) Color.parseColor("#1CFFFFFF") else Color.parseColor("#4CFFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) 196 else 218
                    val topC = capAlpha(customTop ?: baseColor, maxA)
                    val botC = capAlpha(customBot ?: baseColor, maxA)
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.95f)
                    val stTop = customStroke ?: if (isDark) Color.parseColor("#44FFFFFF") else Color.parseColor("#D8FFFFFF")
                    val stBot = if (isDark) Color.parseColor("#12FFFFFF") else Color.parseColor("#1A000000")
                    borderPaint.shader = LinearGradient(0f, 0f, 0f, h, stTop, stBot, Shader.TileMode.CLAMP)
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.36f,
                        if (isDark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#46FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.SELECTED -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.16f else 0.30f), if (isDark) 78 else 42)
                    val botC = withAlpha(accentColor, if (isDark) 52 else 28)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        withAlpha(accentColor, if (isDark) 165 else 125),
                        withAlpha(accentColor, if (isDark) 70 else 55),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.44f,
                        if (isDark) Color.parseColor("#24FFFFFF") else Color.parseColor("#48FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, 0.18f), 228)
                    val botC = withAlpha(mix(accentColor, Color.BLACK, 0.14f), 222)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.95f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        Color.parseColor("#5CFFFFFF"),
                        Color.parseColor("#18FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        Color.parseColor("#2EFFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = if (isDark) Color.parseColor("#1CFFFFFF") else Color.parseColor("#12000000")
                    val botC = if (isDark) Color.parseColor("#12FFFFFF") else Color.parseColor("#0A000000")
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.85f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#22FFFFFF") else Color.parseColor("#16000000"),
                        if (isDark) Color.parseColor("#10FFFFFF") else Color.parseColor("#66FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = null
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val topC = withAlpha(mix(baseColor, Color.WHITE, if (isActive) 0.16f else 0.10f), Color.alpha(baseColor))
                    val botC = withAlpha(mix(baseColor, Color.BLACK, 0.16f), Color.alpha(baseColor))
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.95f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isActive) withAlpha(accentColor, 215) else Color.parseColor("#52FFFFFF"),
                        if (isActive) withAlpha(accentColor, 85) else Color.parseColor("#16FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.44f,
                        Color.parseColor("#24FFFFFF"),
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
                SurfaceKind.GLASS_SHEET, SurfaceKind.INSET -> dpF(0.5f)
                else -> dpF(0.9f)
            }

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())

            // 1. Minimal airy iOS drop shadow (zero heavy neumorphic bevels)
            if (kind != SurfaceKind.INSET && kind != SurfaceKind.GLASS_SHEET) {
                val off = if (pressed) dpF(0.3f) else dpF(0.85f)
                shadowPaint.color = when (kind) {
                    SurfaceKind.OVERLAY_CIRCLE -> Color.parseColor("#2C000000")
                    SurfaceKind.ACCENT_PRIMARY -> withAlpha(accentColor, if (isDark) 50 else 44)
                    else -> if (isDark) Color.parseColor("#28000000") else Color.parseColor("#14000000")
                }
                tmpRect.set(pad, pad + off, w - pad, h - pad + off)
                drawShape(canvas, tmpRect, radiusPx, shadowPaint)
            }

            // 2. Frosted translucent glass body
            bodyRect.set(pad, pad, w - pad, h - pad)
            drawShape(canvas, bodyRect, radiusPx, bodyPaint)

            // 3. Soft iOS liquid-glass top specular sheen
            if (sheenPaint.shader != null && !pressed) {
                val inset = dpF(0.9f)
                sheenRect.set(
                    bodyRect.left + inset,
                    bodyRect.top + inset * 0.6f,
                    bodyRect.right - inset,
                    bodyRect.top + bodyRect.height() * 0.45f
                )
                drawShape(canvas, sheenRect, (radiusPx - inset).coerceAtLeast(0f), sheenPaint)
            }

            // 4. Subtle iOS tap highlight
            if (pressed) {
                pressPaint.color = if (isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY) {
                    Color.parseColor("#1EFFFFFF")
                } else {
                    Color.parseColor("#14000000")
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
