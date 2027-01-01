package com.example.playtube

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
        val base = customFill ?: if (isDark) Color.parseColor("#14FFFFFF") else Color.parseColor("#0C000000")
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

    fun accentOval(accentColor: Int, isDark: Boolean): Drawable {
        return OriginalCanvasDrawable(
            kind = SurfaceKind.ACCENT_PRIMARY,
            radiusPx = 999f,
            isOval = true,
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
        val base = if (active) withAlpha(mix(Color.parseColor("#161A26"), accentColor, 0.50f), 172) else Color.parseColor("#7010121A")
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
        val base = if (highlighted) withAlpha(mix(Color.parseColor("#161A26"), accentColor, 0.34f), 178) else Color.parseColor("#7610121A")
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
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outerLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private val clipPath = Path()
        private val bodyRect = RectF()
        private val tmpRect = RectF()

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

        private fun rebuildGeometryAndShaders(w: Float, h: Float) {
            val pad = when (kind) {
                SurfaceKind.GLASS_SHEET, SurfaceKind.INSET -> dpF(0.45f)
                SurfaceKind.ACCENT_PRIMARY -> dpF(1.2f)
                else -> dpF(0.75f)
            }
            bodyRect.set(pad, pad, (w - pad).coerceAtLeast(pad + 1f), (h - pad).coerceAtLeast(pad + 1f))
            clipPath.reset()
            if (isOval) {
                clipPath.addOval(bodyRect, Path.Direction.CW)
            } else {
                val safeR = min(radiusPx, min(bodyRect.width(), bodyRect.height()) * 0.5f).coerceAtLeast(0f)
                clipPath.addRoundRect(bodyRect, safeR, safeR, Path.Direction.CW)
            }

            // Whisper-thin outer contrast line so light glass separates cleanly without grey bands
            outerLinePaint.strokeWidth = dpF(0.55f)
            outerLinePaint.color = when (kind) {
                SurfaceKind.INSET -> Color.TRANSPARENT
                SurfaceKind.ACCENT_PRIMARY -> withAlpha(accentColor, if (isDark) 90 else 65)
                SurfaceKind.OVERLAY_CIRCLE -> Color.parseColor("#2A000000")
                else -> if (isDark) Color.parseColor("#26000000") else Color.parseColor("#14000000")
            }

            // Seamless full-surface optical glint (clipped to clipPath -> ZERO inner half-oval seams!)
            glintPaint.shader = when (kind) {
                SurfaceKind.INSET -> null
                SurfaceKind.ACCENT_PRIMARY -> LinearGradient(
                    0f, bodyRect.top, bodyRect.width() * 0.25f, bodyRect.top + bodyRect.height() * 0.62f,
                    intArrayOf(Color.parseColor("#44FFFFFF"), Color.parseColor("#14FFFFFF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                SurfaceKind.OVERLAY_CIRCLE -> LinearGradient(
                    0f, bodyRect.top, bodyRect.width() * 0.22f, bodyRect.top + bodyRect.height() * 0.58f,
                    intArrayOf(Color.parseColor("#2EFFFFFF"), Color.parseColor("#0AFFFFFF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                else -> LinearGradient(
                    0f, bodyRect.top, bodyRect.width() * 0.22f, bodyRect.top + bodyRect.height() * 0.60f,
                    if (isDark) intArrayOf(Color.parseColor("#24FFFFFF"), Color.parseColor("#08FFFFFF"), Color.TRANSPARENT)
                    else intArrayOf(Color.parseColor("#6EFFFFFF"), Color.parseColor("#1CFFFFFF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            when (kind) {
                SurfaceKind.RAISED -> {
                    if (isDark) {
                        val glass = capAlpha(baseColor, 118)
                        val topC = withAlpha(mix(glass, Color.WHITE, 0.14f), Color.alpha(glass))
                        val midC = withAlpha(glass, (Color.alpha(glass) * 0.86f).toInt())
                        val botC = withAlpha(mix(glass, Color.WHITE, 0.06f), (Color.alpha(glass) * 0.92f).toInt())
                        bodyPaint.shader = LinearGradient(0f, 0f, w * 0.3f, h, intArrayOf(topC, midC, botC), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                    } else {
                        bodyPaint.shader = LinearGradient(
                            0f, 0f, w * 0.28f, h,
                            intArrayOf(Color.parseColor("#BAFFFFFF"), Color.parseColor("#8CF7F9FD"), Color.parseColor("#A4F0F4FB")),
                            floatArrayOf(0f, 0.52f, 1f),
                            Shader.TileMode.CLAMP
                        )
                    }
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#62FFFFFF"), Color.parseColor("#1CFFFFFF"), Color.parseColor("#3EFFFFFF"))
                        else intArrayOf(Color.parseColor("#F5FFFFFF"), Color.parseColor("#66FFFFFF"), Color.parseColor("#D6FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) 172 else 206
                    val topC = capAlpha(customTop ?: baseColor, maxA)
                    val botC = capAlpha(customBot ?: baseColor, (maxA * 0.93f).toInt())
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.22f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.05f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#68FFFFFF"), Color.parseColor("#1EFFFFFF"), Color.parseColor("#42FFFFFF"))
                        else intArrayOf(Color.parseColor("#FAFFFFFF"), Color.parseColor("#72FFFFFF"), Color.parseColor("#DEFFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.SELECTED -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.16f else 0.26f), if (isDark) 78 else 46)
                    val botC = withAlpha(accentColor, if (isDark) 46 else 26)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.05f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#80FFFFFF"), withAlpha(accentColor, 155), Color.parseColor("#4EFFFFFF"))
                        else intArrayOf(Color.parseColor("#F5FFFFFF"), withAlpha(accentColor, 115), Color.parseColor("#C4FFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, 0.20f), 226)
                    val botC = withAlpha(mix(accentColor, Color.BLACK, 0.16f), 220)
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.45f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.05f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(Color.parseColor("#96FFFFFF"), Color.parseColor("#2AFFFFFF"), Color.parseColor("#5CFFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#10000000")
                    val botC = if (isDark) Color.parseColor("#10FFFFFF") else Color.parseColor("#08000000")
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.70f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#1EFFFFFF") else Color.parseColor("#14000000"),
                        if (isDark) Color.parseColor("#12FFFFFF") else Color.parseColor("#78FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val glass = capAlpha(baseColor, if (isActive) 168 else 108)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isActive) 0.16f else 0.10f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, 0.18f), Color.alpha(glass))
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.30f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isActive) intArrayOf(Color.parseColor("#8CFFFFFF"), withAlpha(accentColor, 185), Color.parseColor("#58FFFFFF"))
                        else intArrayOf(Color.parseColor("#74FFFFFF"), Color.parseColor("#20FFFFFF"), Color.parseColor("#4AFFFFFF")),
                        floatArrayOf(0f, 0.50f, 1f),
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
                rebuildGeometryAndShaders(w, h)
            }

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())

            // 1. Subtle luminous colored glow only for primary accent buttons
            if (kind == SurfaceKind.ACCENT_PRIMARY) {
                val off = if (pressed) dpF(0.4f) else dpF(1.2f)
                shadowPaint.color = withAlpha(accentColor, if (isDark) 62 else 52)
                tmpRect.set(bodyRect.left, bodyRect.top + off, bodyRect.right, bodyRect.bottom + off)
                drawShape(canvas, tmpRect, radiusPx, shadowPaint)
            }

            // 2. Clipped seamless Liquid Glass body + top optical light bloom + press tint
            val clipSave = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(bodyRect, bodyPaint)
            if (glintPaint.shader != null && !pressed) {
                canvas.drawRect(bodyRect, glintPaint)
            }
            if (pressed) {
                pressPaint.color = if (isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY) {
                    Color.parseColor("#24FFFFFF")
                } else {
                    Color.parseColor("#16000000")
                }
                canvas.drawRect(bodyRect, pressPaint)
            }
            canvas.restoreToCount(clipSave)

            // 3. Razor-thin outer separation line (zero grey muddiness)
            if (outerLinePaint.color != Color.TRANSPARENT) {
                val oHalf = outerLinePaint.strokeWidth * 0.5f
                tmpRect.set(
                    bodyRect.left + oHalf,
                    bodyRect.top + oHalf,
                    bodyRect.right - oHalf,
                    bodyRect.bottom - oHalf
                )
                drawShape(canvas, tmpRect, (radiusPx - oHalf).coerceAtLeast(0f), outerLinePaint)
            }

            // 4. Single pure luminous Liquid Glass rim right inside the outer edge
            val bInset = (if (outerLinePaint.color != Color.TRANSPARENT) outerLinePaint.strokeWidth else 0f) + borderPaint.strokeWidth * 0.5f
            tmpRect.set(
                bodyRect.left + bInset,
                bodyRect.top + bInset,
                bodyRect.right - bInset,
                bodyRect.bottom - bInset
            )
            drawShape(canvas, tmpRect, (radiusPx - bInset).coerceAtLeast(0f), borderPaint)

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
            glintPaint.alpha = alpha
            borderPaint.alpha = alpha
            outerLinePaint.alpha = alpha
            pressPaint.alpha = alpha
            shadowPaint.alpha = alpha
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
