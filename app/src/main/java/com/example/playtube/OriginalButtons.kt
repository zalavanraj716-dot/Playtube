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
import android.graphics.SweepGradient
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
        val base = customFill ?: if (isDark) Color.parseColor("#14FFFFFF") else Color.parseColor("#0B000000")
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
        val base = if (active) withAlpha(mix(Color.parseColor("#121622"), accentColor, 0.52f), 156) else Color.parseColor("#5C0D1018")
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
        val base = if (highlighted) withAlpha(mix(Color.parseColor("#121622"), accentColor, 0.36f), 164) else Color.parseColor("#660D1018")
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

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bottomBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outerEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fresnelRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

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

        // True 360-degree Fresnel specular rim: bright optical catchlight at top-left (225 deg) & bottom-right (45 deg),
        // ultra-clear glass along opposing diagonals so corners bend light like real curved liquid glass.
        private fun makeFresnelSweep(
            cx: Float,
            cy: Float,
            hiTopLeft: Int,
            hiBotRight: Int,
            midEdge: Int,
            clearEdge: Int
        ): SweepGradient {
            val cols = intArrayOf(
                midEdge,     // 0.00 (Right)
                hiBotRight,  // 0.12 (Bottom-Right caustic catchlight)
                midEdge,     // 0.25 (Bottom)
                clearEdge,   // 0.38 (Bottom-Left clear glass)
                midEdge,     // 0.50 (Left)
                hiTopLeft,   // 0.63 (Top-Left primary specular highlight)
                hiTopLeft,   // 0.74 (Top ridge luminous light)
                clearEdge,   // 0.88 (Top-Right clear glass)
                midEdge      // 1.00 (Wrap seamlessly to Right)
            )
            val pos = floatArrayOf(0.00f, 0.12f, 0.25f, 0.38f, 0.50f, 0.63f, 0.74f, 0.88f, 1.00f)
            return SweepGradient(cx, cy, cols, pos)
        }

        private fun rebuildShaders(w: Float, h: Float) {
            val pad = when (kind) {
                SurfaceKind.GLASS_SHEET, SurfaceKind.INSET -> dpF(0.45f)
                SurfaceKind.ACCENT_PRIMARY -> dpF(1.1f)
                else -> dpF(0.65f)
            }
            bodyRect.set(pad, pad, (w - pad).coerceAtLeast(pad + 1f), (h - pad).coerceAtLeast(pad + 1f))
            val cx = bodyRect.centerX()
            val cy = bodyRect.centerY()
            val top = bodyRect.top
            val bot = bodyRect.bottom
            val bh = bodyRect.height().coerceAtLeast(1f)

            // Crisp micro-hairline outer edge so light glass stays razor-sharp against bright backgrounds
            outerEdgePaint.strokeWidth = dpF(0.55f)
            outerEdgePaint.color = when (kind) {
                SurfaceKind.INSET -> Color.TRANSPARENT
                SurfaceKind.ACCENT_PRIMARY -> withAlpha(accentColor, if (isDark) 82 else 58)
                SurfaceKind.OVERLAY_CIRCLE -> Color.parseColor("#2E000000")
                else -> if (isDark) Color.parseColor("#32000000") else Color.parseColor("#18000000")
            }

            // Seamless optical top specular & bottom caustic bounce (drawn on full bodyRect -> zero inner seams!)
            if (kind != SurfaceKind.INSET) {
                val topAlpha = when (kind) {
                    SurfaceKind.ACCENT_PRIMARY -> 0x48
                    SurfaceKind.OVERLAY_CIRCLE -> 0x30
                    SurfaceKind.GLASS_SHEET -> if (isDark) 0x22 else 0x58
                    else -> if (isDark) 0x26 else 0x6A
                }
                val botAlpha = when (kind) {
                    SurfaceKind.ACCENT_PRIMARY -> 0x1E
                    SurfaceKind.OVERLAY_CIRCLE -> 0x16
                    SurfaceKind.GLASS_SHEET -> if (isDark) 0x12 else 0x34
                    else -> if (isDark) 0x14 else 0x3E
                }
                topSheenPaint.shader = LinearGradient(
                    0f, top, 0f, top + bh * 0.56f,
                    intArrayOf(Color.argb(topAlpha, 255, 255, 255), Color.argb(topAlpha / 3, 255, 255, 255), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.36f, 1f),
                    Shader.TileMode.CLAMP
                )
                bottomBouncePaint.shader = LinearGradient(
                    0f, bot - bh * 0.34f, 0f, bot,
                    intArrayOf(Color.TRANSPARENT, Color.argb(botAlpha, 255, 255, 255)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                topSheenPaint.shader = null
                bottomBouncePaint.shader = null
            }

            when (kind) {
                SurfaceKind.RAISED -> {
                    if (isDark) {
                        val g = capAlpha(baseColor, 96)
                        bodyPaint.shader = LinearGradient(
                            0f, top, w * 0.25f, bot,
                            intArrayOf(
                                withAlpha(mix(g, Color.WHITE, 0.16f), Color.alpha(g)),
                                withAlpha(g, (Color.alpha(g) * 0.78f).toInt()),
                                withAlpha(mix(g, Color.WHITE, 0.08f), (Color.alpha(g) * 0.88f).toInt())
                            ),
                            floatArrayOf(0f, 0.54f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        fresnelRimPaint.strokeWidth = dpF(1.15f)
                        fresnelRimPaint.shader = makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#88FFFFFF"),
                            hiBotRight = Color.parseColor("#54FFFFFF"),
                            midEdge = Color.parseColor("#24FFFFFF"),
                            clearEdge = Color.parseColor("#0DFFFFFF")
                        )
                    } else {
                        bodyPaint.shader = LinearGradient(
                            0f, top, w * 0.25f, bot,
                            intArrayOf(
                                Color.parseColor("#9EFFFFFF"),
                                Color.parseColor("#6EF7FAFF"),
                                Color.parseColor("#86EEF3FC")
                            ),
                            floatArrayOf(0f, 0.52f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        fresnelRimPaint.strokeWidth = dpF(1.20f)
                        fresnelRimPaint.shader = makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#FAFFFFFF"),
                            hiBotRight = Color.parseColor("#D4FFFFFF"),
                            midEdge = Color.parseColor("#6CFFFFFF"),
                            clearEdge = Color.parseColor("#28FFFFFF")
                        )
                    }
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) 144 else 174
                    val topC = capAlpha(customTop ?: baseColor, maxA)
                    val botC = capAlpha(customBot ?: baseColor, (maxA * 0.88f).toInt())
                    bodyPaint.shader = LinearGradient(0f, top, w * 0.20f, bot, topC, botC, Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(1.25f)
                    fresnelRimPaint.shader = if (isDark) {
                        makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#8CFFFFFF"),
                            hiBotRight = Color.parseColor("#52FFFFFF"),
                            midEdge = Color.parseColor("#22FFFFFF"),
                            clearEdge = Color.parseColor("#0EFFFFFF")
                        )
                    } else {
                        makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#FCFFFFFF"),
                            hiBotRight = Color.parseColor("#D8FFFFFF"),
                            midEdge = Color.parseColor("#70FFFFFF"),
                            clearEdge = Color.parseColor("#30FFFFFF")
                        )
                    }
                }
                SurfaceKind.SELECTED -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.20f else 0.28f), if (isDark) 82 else 48)
                    val botC = withAlpha(accentColor, if (isDark) 48 else 26)
                    bodyPaint.shader = LinearGradient(0f, top, w, bot, topC, botC, Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(1.20f)
                    fresnelRimPaint.shader = makeFresnelSweep(
                        cx, cy,
                        hiTopLeft = if (isDark) Color.parseColor("#A6FFFFFF") else Color.parseColor("#FCFFFFFF"),
                        hiBotRight = withAlpha(accentColor, if (isDark) 175 else 135),
                        midEdge = withAlpha(accentColor, if (isDark) 95 else 75),
                        clearEdge = withAlpha(accentColor, if (isDark) 42 else 34)
                    )
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val topC = withAlpha(mix(accentColor, Color.WHITE, 0.22f), 218)
                    val botC = withAlpha(mix(accentColor, Color.BLACK, 0.14f), 212)
                    bodyPaint.shader = LinearGradient(0f, top, w * 0.4f, bot, topC, botC, Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(1.20f)
                    fresnelRimPaint.shader = makeFresnelSweep(
                        cx, cy,
                        hiTopLeft = Color.parseColor("#B8FFFFFF"),
                        hiBotRight = Color.parseColor("#6EFFFFFF"),
                        midEdge = Color.parseColor("#34FFFFFF"),
                        clearEdge = Color.parseColor("#18FFFFFF")
                    )
                }
                SurfaceKind.INSET -> {
                    val topC = if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#0D000000")
                    val botC = if (isDark) Color.parseColor("#0EFFFFFF") else Color.parseColor("#06000000")
                    bodyPaint.shader = LinearGradient(0f, top, 0f, bot, topC, botC, Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(0.75f)
                    fresnelRimPaint.shader = LinearGradient(
                        0f, top, 0f, bot,
                        if (isDark) Color.parseColor("#1CFFFFFF") else Color.parseColor("#14000000"),
                        if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#8CFFFFFF"),
                        Shader.TileMode.CLAMP
                    )
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val glass = capAlpha(baseColor, if (isActive) 158 else 92)
                    val topC = withAlpha(mix(glass, Color.WHITE, if (isActive) 0.18f else 0.14f), Color.alpha(glass))
                    val botC = withAlpha(mix(glass, Color.BLACK, 0.18f), Color.alpha(glass))
                    bodyPaint.shader = LinearGradient(0f, top, w * 0.3f, bot, topC, botC, Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(1.15f)
                    fresnelRimPaint.shader = if (isActive) {
                        makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#B0FFFFFF"),
                            hiBotRight = withAlpha(accentColor, 200),
                            midEdge = withAlpha(accentColor, 110),
                            clearEdge = Color.parseColor("#2AFFFFFF")
                        )
                    } else {
                        makeFresnelSweep(
                            cx, cy,
                            hiTopLeft = Color.parseColor("#9CFFFFFF"),
                            hiBotRight = Color.parseColor("#5CFFFFFF"),
                            midEdge = Color.parseColor("#28FFFFFF"),
                            clearEdge = Color.parseColor("#12FFFFFF")
                        )
                    }
                }
            }
        }

        private fun resolvedRadius(rect: RectF, requestedR: Float): Float {
            val w = rect.width()
            val h = rect.height()
            val maxR = min(w, h) * 0.5f
            if (isOval || maxR <= 0f) return maxR.coerceAtLeast(0f)
            if (kind != SurfaceKind.INSET && kind != SurfaceKind.GLASS_SHEET && h <= dpF(56f) && w > h * 1.12f) {
                return maxR
            }
            val floorR = if (kind == SurfaceKind.GLASS_SHEET && requestedR >= dpF(12f)) {
                requestedR.coerceAtLeast(dpF(20f))
            } else requestedR
            return min(floorR, maxR).coerceAtLeast(0f)
        }

        private fun drawShape(canvas: Canvas, rect: RectF, r: Float, paint: Paint) {
            if (isOval) {
                canvas.drawOval(rect, paint)
            } else {
                val safeR = resolvedRadius(rect, r)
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

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())

            // 1. Soft colored halo under primary accent glass buttons
            if (kind == SurfaceKind.ACCENT_PRIMARY) {
                val off = if (pressed) dpF(0.35f) else dpF(1.15f)
                glowPaint.color = withAlpha(accentColor, if (isDark) 58 else 48)
                tmpRect.set(bodyRect.left, bodyRect.top + off, bodyRect.right, bodyRect.bottom + off)
                drawShape(canvas, tmpRect, radiusPx, glowPaint)
            }

            // 2. Sub-pixel anti-aliased Liquid Glass body + top optical sheen + bottom caustic bounce
            drawShape(canvas, bodyRect, radiusPx, bodyPaint)
            if (topSheenPaint.shader != null && !pressed) {
                drawShape(canvas, bodyRect, radiusPx, topSheenPaint)
            }
            if (bottomBouncePaint.shader != null && !pressed) {
                drawShape(canvas, bodyRect, radiusPx, bottomBouncePaint)
            }

            // 3. Luminous iOS liquid glass tap highlight
            if (pressed) {
                pressPaint.color = if (isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY) {
                    Color.parseColor("#2EFFFFFF")
                } else {
                    Color.parseColor("#24FFFFFF")
                }
                drawShape(canvas, bodyRect, radiusPx, pressPaint)
            }

            // 4. Razor-thin outer separation edge
            if (outerEdgePaint.color != Color.TRANSPARENT) {
                val oHalf = outerEdgePaint.strokeWidth * 0.5f
                tmpRect.set(
                    bodyRect.left + oHalf,
                    bodyRect.top + oHalf,
                    bodyRect.right - oHalf,
                    bodyRect.bottom - oHalf
                )
                drawShape(canvas, tmpRect, (radiusPx - oHalf).coerceAtLeast(0f), outerEdgePaint)
            }

            // 5. 360-degree Fresnel specular glass rim right inside the perimeter
            val inset = (if (outerEdgePaint.color != Color.TRANSPARENT) outerEdgePaint.strokeWidth else 0f) + fresnelRimPaint.strokeWidth * 0.5f
            tmpRect.set(
                bodyRect.left + inset,
                bodyRect.top + inset,
                bodyRect.right - inset,
                bodyRect.bottom - inset
            )
            drawShape(canvas, tmpRect, (radiusPx - inset).coerceAtLeast(0f), fresnelRimPaint)

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
            topSheenPaint.alpha = alpha
            bottomBouncePaint.alpha = alpha
            fresnelRimPaint.alpha = alpha
            outerEdgePaint.alpha = alpha
            pressPaint.alpha = alpha
            glowPaint.alpha = alpha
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
