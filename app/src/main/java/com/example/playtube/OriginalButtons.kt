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
        private val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
            val useDarkGlass = isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY
            // True Apple iOS 26 Liquid Glass: pure luminous white inner refraction + whisper-thin neutral hairline rim
            if (kind != SurfaceKind.INSET) {
                innerRimPaint.strokeWidth = dpF(1.1f)
                innerRimPaint.shader = LinearGradient(
                    0f, 0f, w * 0.65f, h,
                    if (useDarkGlass) intArrayOf(
                        Color.parseColor("#4CFFFFFF"),
                        Color.parseColor("#0DFFFFFF"),
                        Color.parseColor("#08FFFFFF"),
                        Color.parseColor("#2AFFFFFF")
                    ) else intArrayOf(
                        Color.parseColor("#EBFFFFFF"),
                        Color.parseColor("#42FFFFFF"),
                        Color.parseColor("#18FFFFFF"),
                        Color.parseColor("#A6FFFFFF")
                    ),
                    floatArrayOf(0f, 0.35f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                causticPaint.shader = LinearGradient(
                    0f, h * 0.66f, 0f, h,
                    Color.TRANSPARENT,
                    if (useDarkGlass) Color.parseColor("#18FFFFFF") else Color.parseColor("#3EFFFFFF"),
                    Shader.TileMode.CLAMP
                )
            } else {
                innerRimPaint.shader = null
                causticPaint.shader = null
            }

            when (kind) {
                SurfaceKind.RAISED -> {
                    val glass = capAlpha(baseColor, if (isDark) 108 else 156)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isDark) 0.14f else 0.62f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, if (isDark) 0.10f else 0.02f), (Color.alpha(glass) * 0.84f).toInt())
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.30f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.75f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#44FFFFFF"), Color.parseColor("#14FFFFFF"), Color.parseColor("#26FFFFFF"))
                        else intArrayOf(Color.parseColor("#CCFFFFFF"), Color.parseColor("#1A000000"), Color.parseColor("#78FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.48f,
                        if (isDark) Color.parseColor("#22FFFFFF") else Color.parseColor("#66FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) 162 else 190
                    val topC = capAlpha(customTop ?: baseColor, maxA)
                    val botC = capAlpha(customBot ?: baseColor, (maxA * 0.92f).toInt())
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.25f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.80f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#50FFFFFF"), Color.parseColor("#18FFFFFF"), Color.parseColor("#32FFFFFF"))
                        else intArrayOf(Color.parseColor("#D8FFFFFF"), Color.parseColor("#1C000000"), Color.parseColor("#90FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.34f,
                        if (isDark) Color.parseColor("#1CFFFFFF") else Color.parseColor("#58FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.SELECTED -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.16f else 0.30f), if (isDark) 70 else 44)
                    val botC = withAlpha(accentColor, if (isDark) 42 else 24)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.80f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#66FFFFFF"), withAlpha(accentColor, 130), Color.parseColor("#38FFFFFF"))
                        else intArrayOf(Color.parseColor("#D8FFFFFF"), withAlpha(accentColor, 92), Color.parseColor("#88FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#5CFFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, 0.18f), 220)
                    val botC = withAlpha(mix(accentColor, Color.BLACK, 0.14f), 214)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.80f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(Color.parseColor("#6CFFFFFF"), Color.parseColor("#1AFFFFFF"), Color.parseColor("#40FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        Color.parseColor("#30FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = if (isDark) Color.parseColor("#14FFFFFF") else Color.parseColor("#0B000000")
                    val botC = if (isDark) Color.parseColor("#0CFFFFFF") else Color.parseColor("#06000000")
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.65f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#12000000"),
                        if (isDark) Color.parseColor("#0EFFFFFF") else Color.parseColor("#58FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = null
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val glass = capAlpha(baseColor, if (isActive) 158 else 96)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isActive) 0.16f else 0.10f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, 0.20f), Color.alpha(glass))
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.30f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.80f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isActive) intArrayOf(Color.parseColor("#78FFFFFF"), withAlpha(accentColor, 170), Color.parseColor("#44FFFFFF"))
                        else intArrayOf(Color.parseColor("#62FFFFFF"), Color.parseColor("#18FFFFFF"), Color.parseColor("#38FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        Color.parseColor("#2AFFFFFF"),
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

            // 1. Keep translucent glass crystal-clear (shadow fill only on opaque ACCENT_PRIMARY)
            if (kind == SurfaceKind.ACCENT_PRIMARY) {
                val off = if (pressed) dpF(0.3f) else dpF(1.0f)
                shadowPaint.color = withAlpha(accentColor, if (isDark) 54 else 46)
                tmpRect.set(pad, pad + off, w - pad, h - pad + off)
                drawShape(canvas, tmpRect, radiusPx, shadowPaint)
            }

            // 2. Frosted translucent glass body
            bodyRect.set(pad, pad, w - pad, h - pad)
            drawShape(canvas, bodyRect, radiusPx, bodyPaint)

            // 3. Liquid Glass top specular highlight + bottom caustic bounce
            if (sheenPaint.shader != null && !pressed) {
                val inset = dpF(0.95f)
                sheenRect.set(
                    bodyRect.left + inset,
                    bodyRect.top + inset * 0.65f,
                    bodyRect.right - inset,
                    bodyRect.top + bodyRect.height() * 0.46f
                )
                drawShape(canvas, sheenRect, (radiusPx - inset).coerceAtLeast(0f), sheenPaint)
            }
            if (causticPaint.shader != null && !pressed) {
                val inset = dpF(1.0f)
                sheenRect.set(
                    bodyRect.left + inset,
                    bodyRect.top + bodyRect.height() * 0.64f,
                    bodyRect.right - inset,
                    bodyRect.bottom - inset * 0.65f
                )
                drawShape(canvas, sheenRect, (radiusPx - inset).coerceAtLeast(0f), causticPaint)
            }

            // 4. Subtle iOS tap highlight
            if (pressed) {
                pressPaint.color = if (isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY) {
                    Color.parseColor("#22FFFFFF")
                } else {
                    Color.parseColor("#14000000")
                }
                drawShape(canvas, bodyRect, radiusPx, pressPaint)
            }

            // 5. Apple iPhone Liquid Glass inner specular refraction + razor-thin hairline border
            val halfStroke = borderPaint.strokeWidth * 0.5f
            if (innerRimPaint.shader != null) {
                val innerOff = borderPaint.strokeWidth + innerRimPaint.strokeWidth * 0.5f
                if (bodyRect.width() > innerOff * 3f && bodyRect.height() > innerOff * 3f) {
                    tmpRect.set(
                        bodyRect.left + innerOff,
                        bodyRect.top + innerOff,
                        bodyRect.right - innerOff,
                        bodyRect.bottom - innerOff
                    )
                    drawShape(canvas, tmpRect, (radiusPx - innerOff).coerceAtLeast(0f), innerRimPaint)
                }
            }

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
            innerRimPaint.alpha = alpha
            causticPaint.alpha = alpha
            sheenPaint.alpha = alpha
            pressPaint.alpha = alpha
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
