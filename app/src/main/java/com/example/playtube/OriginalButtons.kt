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
        private val caCyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val caPinkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
            // Optical Chromatic Aberration (chromaticAberration=2): Cyan top-left + Magenta bottom-right prism edge
            if (kind != SurfaceKind.INSET) {
                caCyanPaint.strokeWidth = dpF(1.15f)
                caCyanPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    if (useDarkGlass) intArrayOf(Color.parseColor("#7A5CE8FF"), Color.parseColor("#1A5CE8FF"), Color.TRANSPARENT)
                    else intArrayOf(Color.parseColor("#6600C2FF"), Color.parseColor("#1400C2FF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.42f, 0.85f),
                    Shader.TileMode.CLAMP
                )
                caPinkPaint.strokeWidth = dpF(1.15f)
                caPinkPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    if (useDarkGlass) intArrayOf(Color.TRANSPARENT, Color.parseColor("#1CFF4D94"), Color.parseColor("#72FF4D94"))
                    else intArrayOf(Color.TRANSPARENT, Color.parseColor("#16FF3B8D"), Color.parseColor("#5AFF3B8D")),
                    floatArrayOf(0.15f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
                causticPaint.shader = LinearGradient(
                    0f, h * 0.68f, 0f, h,
                    Color.TRANSPARENT,
                    if (useDarkGlass) Color.parseColor("#1EFFFFFF") else Color.parseColor("#38FFFFFF"),
                    Shader.TileMode.CLAMP
                )
            } else {
                caCyanPaint.shader = null
                caPinkPaint.shader = null
                causticPaint.shader = null
            }

            when (kind) {
                SurfaceKind.RAISED -> {
                    val glass = capAlpha(baseColor, if (isDark) 132 else 196)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isDark) 0.14f else 0.55f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, if (isDark) 0.10f else 0.03f), (Color.alpha(glass) * 0.88f).toInt())
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.35f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.95f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#78FFFFFF"), Color.parseColor("#18FFFFFF"), Color.parseColor("#14FFFFFF"), Color.parseColor("#50FFFFFF"))
                        else intArrayOf(Color.parseColor("#F2FFFFFF"), Color.parseColor("#55FFFFFF"), Color.parseColor("#3090A0B8"), Color.parseColor("#DCFFFFFF")),
                        floatArrayOf(0f, 0.32f, 0.68f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        if (isDark) Color.parseColor("#28FFFFFF") else Color.parseColor("#5CFFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) 178 else 210
                    val topC = capAlpha(customTop ?: baseColor, maxA)
                    val botC = capAlpha(customBot ?: baseColor, maxA)
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.25f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isDark) intArrayOf(Color.parseColor("#7CFFFFFF"), Color.parseColor("#1AFFFFFF"), Color.parseColor("#16FFFFFF"), Color.parseColor("#54FFFFFF"))
                        else intArrayOf(Color.parseColor("#F5FFFFFF"), Color.parseColor("#58FFFFFF"), Color.parseColor("#2C8898B0"), Color.parseColor("#E0FFFFFF")),
                        floatArrayOf(0f, 0.32f, 0.68f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.36f,
                        if (isDark) Color.parseColor("#22FFFFFF") else Color.parseColor("#52FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.SELECTED -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.18f else 0.32f), if (isDark) 74 else 40)
                    val botC = withAlpha(accentColor, if (isDark) 48 else 26)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.05f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(Color.parseColor("#88FFFFFF"), withAlpha(accentColor, if (isDark) 170 else 130), Color.parseColor("#58FFFFFF")),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        if (isDark) Color.parseColor("#2EFFFFFF") else Color.parseColor("#56FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, 0.20f), 224)
                    val botC = withAlpha(mix(accentColor, Color.BLACK, 0.16f), 218)
                    bodyPaint.shader = LinearGradient(0f, 0f, w, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(Color.parseColor("#85FFFFFF"), Color.parseColor("#22FFFFFF"), Color.parseColor("#55FFFFFF")),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.48f,
                        Color.parseColor("#36FFFFFF"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#10000000")
                    val botC = if (isDark) Color.parseColor("#10FFFFFF") else Color.parseColor("#08000000")
                    bodyPaint.shader = LinearGradient(0f, 0f, 0f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(0.85f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#16000000"),
                        if (isDark) Color.parseColor("#12FFFFFF") else Color.parseColor("#70FFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = null
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val glass = capAlpha(baseColor, if (isActive) 168 else 112)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isActive) 0.18f else 0.12f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, 0.22f), Color.alpha(glass))
                    bodyPaint.shader = LinearGradient(0f, 0f, w * 0.35f, h, topC, botC, Shader.TileMode.CLAMP)
                    borderPaint.strokeWidth = dpF(1.0f)
                    borderPaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        if (isActive) intArrayOf(Color.parseColor("#92FFFFFF"), withAlpha(accentColor, 200), Color.parseColor("#66FFFFFF"))
                        else intArrayOf(Color.parseColor("#88FFFFFF"), Color.parseColor("#1EFFFFFF"), Color.parseColor("#18FFFFFF"), Color.parseColor("#5CFFFFFF")),
                        if (isActive) floatArrayOf(0f, 0.5f, 1f) else floatArrayOf(0f, 0.32f, 0.68f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    sheenPaint.shader = LinearGradient(
                        0f, 0f, 0f, h * 0.46f,
                        Color.parseColor("#30FFFFFF"),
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

            // 5. Chromatic Aberration (2px Cyan/Magenta optical prism rim) + Crisp Liquid Glass border
            val caShift = dpF(0.9f)
            if (caCyanPaint.shader != null && bodyRect.width() > caShift * 4f && bodyRect.height() > caShift * 4f) {
                val caR = (radiusPx - caShift).coerceAtLeast(0f)
                tmpRect.set(
                    bodyRect.left + caShift * 0.45f,
                    bodyRect.top + caShift * 0.45f,
                    bodyRect.right - caShift * 1.45f,
                    bodyRect.bottom - caShift * 1.25f
                )
                drawShape(canvas, tmpRect, caR, caCyanPaint)

                tmpRect.set(
                    bodyRect.left + caShift * 1.45f,
                    bodyRect.top + caShift * 1.25f,
                    bodyRect.right - caShift * 0.45f,
                    bodyRect.bottom - caShift * 0.45f
                )
                drawShape(canvas, tmpRect, caR, caPinkPaint)
            }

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
            caCyanPaint.alpha = alpha
            caPinkPaint.alpha = alpha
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
