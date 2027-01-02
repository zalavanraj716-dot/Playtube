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
        private var cachedBlend = -1

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bottomBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outerEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val prismRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
            val blend = AppPrefs.glassBlendFactor.coerceIn(0f, 1f)
            val pad = when (kind) {
                SurfaceKind.GLASS_SHEET, SurfaceKind.INSET -> dpF(0.28f)
                SurfaceKind.ACCENT_PRIMARY -> dpF(0.60f)
                else -> dpF(0.36f)
            }
            bodyRect.set(pad, pad, (w - pad).coerceAtLeast(pad + 1f), (h - pad).coerceAtLeast(pad + 1f))
            val cx = bodyRect.centerX(); val cy = bodyRect.centerY()
            val top = bodyRect.top; val bot = bodyRect.bottom; val bh = bodyRect.height().coerceAtLeast(1f)

            outerEdgePaint.strokeWidth = dpF(0.42f)
            outerEdgePaint.color = when (kind) {
                SurfaceKind.INSET -> Color.TRANSPARENT
                SurfaceKind.ACCENT_PRIMARY -> withAlpha(accentColor, if (isDark) 62 else 44)
                SurfaceKind.OVERLAY_CIRCLE -> Color.parseColor("#24000000")
                else -> if (isDark) Color.parseColor("#2C000000") else Color.parseColor("#160A152E")
            }

            if (kind != SurfaceKind.INSET) {
                prismRimPaint.strokeWidth = dpF(0.95f)
                prismRimPaint.shader = makeFresnelSweep(
                    cx, cy,
                    hiTopLeft = if (isDark) Color.parseColor("#447CE0FF") else Color.parseColor("#5438B6FF"),
                    hiBotRight = if (isDark) Color.parseColor("#34D8B4FF") else Color.parseColor("#4CE8C8FF"),
                    midEdge = Color.TRANSPARENT, clearEdge = Color.TRANSPARENT
                )
                val topA = when (kind) {
                    SurfaceKind.ACCENT_PRIMARY -> 0x64
                    SurfaceKind.OVERLAY_CIRCLE -> 0x44
                    SurfaceKind.GLASS_SHEET -> if (isDark) 0x2E else 0x7A
                    else -> if (isDark) 0x38 else 0x8E
                }
                val botA = when (kind) {
                    SurfaceKind.ACCENT_PRIMARY -> 0x2A
                    SurfaceKind.OVERLAY_CIRCLE -> 0x22
                    SurfaceKind.GLASS_SHEET -> if (isDark) 0x1A else 0x4C
                    else -> if (isDark) 0x22 else 0x56
                }
                topSheenPaint.shader = LinearGradient(
                    0f, top, w * 0.08f, top + bh * 0.34f,
                    intArrayOf(Color.argb(topA, 255, 255, 255), Color.argb((topA * 0.22f).toInt(), 255, 255, 255), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.28f, 1f), Shader.TileMode.CLAMP
                )
                bottomBouncePaint.shader = LinearGradient(
                    0f, bot - bh * 0.26f, 0f, bot,
                    intArrayOf(Color.TRANSPARENT, Color.argb(botA, 240, 249, 255)),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            } else {
                prismRimPaint.shader = null; topSheenPaint.shader = null; bottomBouncePaint.shader = null
            }

            when (kind) {
                SurfaceKind.RAISED -> {
                    if (isDark) {
                        val aT = (20 + blend * 102f).toInt().coerceIn(14, 142)
                        val aM = (8 + blend * 74f).toInt().coerceIn(6, 110)
                        val aB = (16 + blend * 90f).toInt().coerceIn(12, 128)
                        bodyPaint.shader = LinearGradient(
                            0f, top, w * 0.22f, bot,
                            intArrayOf(withAlpha(mix(baseColor, Color.WHITE, 0.26f), aT), withAlpha(baseColor, aM), withAlpha(mix(baseColor, Color.WHITE, 0.16f), aB)),
                            floatArrayOf(0f, 0.50f, 1f), Shader.TileMode.CLAMP
                        )
                        fresnelRimPaint.strokeWidth = dpF(0.76f)
                        fresnelRimPaint.shader = makeFresnelSweep(cx, cy, Color.parseColor("#CCFFFFFF"), Color.parseColor("#7EFFFFFF"), Color.parseColor("#2AFFFFFF"), Color.parseColor("#10FFFFFF"))
                    } else {
                        val aT = (42 + blend * 140f).toInt().coerceIn(32, 206)
                        val aM = (12 + blend * 118f).toInt().coerceIn(10, 168)
                        val aB = (28 + blend * 126f).toInt().coerceIn(22, 186)
                        bodyPaint.shader = LinearGradient(
                            0f, top, w * 0.22f, bot,
                            intArrayOf(Color.argb(aT, 255, 255, 255), Color.argb(aM, 242, 248, 255), Color.argb(aB, 255, 255, 255)),
                            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
                        )
                        fresnelRimPaint.strokeWidth = dpF(0.78f)
                        fresnelRimPaint.shader = makeFresnelSweep(cx, cy, Color.parseColor("#FFFFFFFF"), Color.parseColor("#DCFFFFFF"), Color.parseColor("#72FFFFFF"), Color.parseColor("#2EFFFFFF"))
                    }
                }
                SurfaceKind.GLASS_SHEET -> {
                    val maxA = if (isDark) (30 + blend * 138f).toInt().coerceIn(24, 196) else (40 + blend * 142f).toInt().coerceIn(30, 212)
                    val midA = (maxA * 0.52f).toInt()
                    bodyPaint.shader = LinearGradient(
                        0f, top, w * 0.20f, bot,
                        intArrayOf(withAlpha(customTop ?: baseColor, maxA), withAlpha(customBot ?: baseColor, midA), withAlpha(customTop ?: baseColor, (maxA * 0.80f).toInt())),
                        floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
                    )
                    fresnelRimPaint.strokeWidth = dpF(0.82f)
                    fresnelRimPaint.shader = if (isDark) makeFresnelSweep(cx, cy, Color.parseColor("#D6FFFFFF"), Color.parseColor("#82FFFFFF"), Color.parseColor("#2CFFFFFF"), Color.parseColor("#12FFFFFF"))
                        else makeFresnelSweep(cx, cy, Color.parseColor("#FFFFFFFF"), Color.parseColor("#E4FFFFFF"), Color.parseColor("#78FFFFFF"), Color.parseColor("#32FFFFFF"))
                }
                SurfaceKind.SELECTED -> {
                    val aT = if (isDark) (54 + blend * 66f).toInt().coerceIn(44, 140) else (26 + blend * 50f).toInt().coerceIn(20, 96)
                    val aB = if (isDark) (26 + blend * 48f).toInt().coerceIn(20, 92) else (12 + blend * 36f).toInt().coerceIn(10, 62)
                    bodyPaint.shader = LinearGradient(0f, top, w, bot, withAlpha(mix(accentColor, Color.WHITE, if (isDark) 0.28f else 0.36f), aT), withAlpha(accentColor, aB), Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(0.76f)
                    fresnelRimPaint.shader = makeFresnelSweep(cx, cy, if (isDark) Color.parseColor("#C8FFFFFF") else Color.parseColor("#FFFFFFFF"), withAlpha(accentColor, if (isDark) 190 else 155), withAlpha(accentColor, if (isDark) 96 else 78), withAlpha(accentColor, if (isDark) 40 else 32))
                }
                SurfaceKind.ACCENT_PRIMARY -> {
                    val aT = (165 + blend * 70f).toInt().coerceIn(155, 238)
                    val aB = (150 + blend * 76f).toInt().coerceIn(140, 235)
                    bodyPaint.shader = LinearGradient(0f, top, w * 0.36f, bot, withAlpha(mix(accentColor, Color.WHITE, 0.28f), aT), withAlpha(mix(accentColor, Color.BLACK, 0.14f), aB), Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(0.74f)
                    fresnelRimPaint.shader = makeFresnelSweep(cx, cy, Color.parseColor("#DCFFFFFF"), Color.parseColor("#88FFFFFF"), Color.parseColor("#3EFFFFFF"), Color.parseColor("#18FFFFFF"))
                }
                SurfaceKind.INSET -> {
                    bodyPaint.shader = LinearGradient(0f, top, 0f, bot, if (isDark) Color.parseColor("#16FFFFFF") else Color.parseColor("#0A000000"), if (isDark) Color.parseColor("#0BFFFFFF") else Color.parseColor("#04000000"), Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(0.52f)
                    fresnelRimPaint.shader = LinearGradient(0f, top, 0f, bot, if (isDark) Color.parseColor("#1CFFFFFF") else Color.parseColor("#10000000"), if (isDark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#88FFFFFF"), Shader.TileMode.CLAMP)
                }
                SurfaceKind.OVERLAY_CIRCLE -> {
                    val maxO = if (isActive) (124 + blend * 74f).toInt().coerceIn(110, 210) else (46 + blend * 64f).toInt().coerceIn(36, 132)
                    val glass = withAlpha(baseColor, maxO)
                    bodyPaint.shader = LinearGradient(0f, top, w * 0.3f, bot, withAlpha(mix(glass, Color.WHITE, if (isActive) 0.26f else 0.20f), Color.alpha(glass)), withAlpha(mix(glass, Color.BLACK, 0.16f), Color.alpha(glass)), Shader.TileMode.CLAMP)
                    fresnelRimPaint.strokeWidth = dpF(0.74f)
                    fresnelRimPaint.shader = if (isActive) makeFresnelSweep(cx, cy, Color.parseColor("#D8FFFFFF"), withAlpha(accentColor, 215), withAlpha(accentColor, 118), Color.parseColor("#34FFFFFF"))
                        else makeFresnelSweep(cx, cy, Color.parseColor("#BCFFFFFF"), Color.parseColor("#72FFFFFF"), Color.parseColor("#2EFFFFFF"), Color.parseColor("#14FFFFFF"))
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

            val curBlend = AppPrefs.glassBlendPctLive
            if (b.width() != cachedW || b.height() != cachedH || curBlend != cachedBlend) {
                cachedW = b.width(); cachedH = b.height(); cachedBlend = curBlend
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

            if (pressed) {
                pressPaint.color = if (isDark || kind == SurfaceKind.OVERLAY_CIRCLE || kind == SurfaceKind.ACCENT_PRIMARY) Color.parseColor("#3EFFFFFF") else Color.parseColor("#48FFFFFF")
                drawShape(canvas, bodyRect, radiusPx, pressPaint)
            }
            if (prismRimPaint.shader != null) {
                val pIns = prismRimPaint.strokeWidth * 0.55f + dpF(0.6f)
                tmpRect.set(bodyRect.left + pIns, bodyRect.top + pIns, bodyRect.right - pIns, bodyRect.bottom - pIns)
                drawShape(canvas, tmpRect, (radiusPx - pIns).coerceAtLeast(0f), prismRimPaint)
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
            prismRimPaint.alpha = alpha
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
