package com.example.playtube

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.view.ViewTreeObserver
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.sin

// 1. Toggle Squash Switch (stretches horizontally while gliding, snaps round on settle!)
class SquashToggleSwitch(ctx: Context) : View(ctx) {
    var checked: Boolean = false
        private set
    var onToggled: ((Boolean) -> Unit)? = null

    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    private var pos = 0f
    private var stretch = 0f
    private var anim: ValueAnimator? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.65f * density
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()

    init {
        isClickable = true
        setOnClickListener {
            setChecked(!checked, animate = true)
            onToggled?.invoke(checked)
        }
    }

    fun setChecked(on: Boolean, animate: Boolean = false) {
        if (checked == on && !animate) {
            pos = if (on) 1f else 0f
            stretch = 0f
            invalidate()
            return
        }
        checked = on
        anim?.cancel()
        val target = if (on) 1f else 0f
        if (!animate) {
            pos = target
            stretch = 0f
            invalidate()
            return
        }
        val start = pos
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300L
            interpolator = DecelerateInterpolator(1.9f)
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                pos = start + (target - start) * t
                stretch = sin(t * Math.PI).toFloat()
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    pos = target
                    stretch = 0f
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(dpF(54f).toInt(), dpF(30f).toInt())
    }

    private fun blend(c1: Int, c2: Int, f: Float): Int {
        val inv = 1f - f
        return Color.argb(
            (Color.alpha(c1) * inv + Color.alpha(c2) * f).toInt().coerceIn(0, 255),
            (Color.red(c1) * inv + Color.red(c2) * f).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * f).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * f).toInt().coerceIn(0, 255)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val isDark = AppTheme.of(context).isDark
        val offCol = if (isDark) Color.parseColor("#30FFFFFF") else Color.parseColor("#D6DDE8")
        val onCol = Color.parseColor("#34C759")

        trackPaint.color = blend(offCol, onCol, pos.coerceIn(0f, 1f))
        rect.set(dpF(1f), dpF(1f), w - dpF(1f), h - dpF(1f))
        val rad = h / 2f
        canvas.drawRoundRect(rect, rad, rad, trackPaint)

        trackStroke.color = if (isDark) Color.parseColor("#35FFFFFF") else Color.parseColor("#24192544")
        canvas.drawRoundRect(rect, rad, rad, trackStroke)

        val pad = dpF(3.5f)
        val baseD = h - pad * 2f
        val extraW = baseD * 0.44f * stretch
        val shrinkH = baseD * 0.10f * stretch
        val thumbW = baseD + extraW
        val thumbH = baseD - shrinkH
        val travel = (w - pad * 2f - thumbW).coerceAtLeast(0f)
        val left = pad + travel * pos.coerceIn(0f, 1f)
        val top = (h - thumbH) / 2f

        shadowPaint.color = Color.parseColor("#3A000000")
        rect.set(left, top + dpF(1.2f), left + thumbW, top + thumbH + dpF(1.2f))
        canvas.drawRoundRect(rect, thumbH / 2f, thumbH / 2f, shadowPaint)

        rect.set(left, top, left + thumbW, top + thumbH)
        canvas.drawRoundRect(rect, thumbH / 2f, thumbH / 2f, thumbPaint)
    }
}

// 2. Hold-to-Confirm Tactile Safety Button (fills smoothly 0% -> 100%, cancels safely if released early!)
class HoldToConfirmButton(
    ctx: Context,
    private val idleLabel: String,
    private val accentColor: Int = Color.parseColor("#EF4444"),
    private val onConfirmed: () -> Unit
) : View(ctx) {

    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    private var progress = 0f
    private var holding = false
    private var triggered = false
    private var fillAnim: ValueAnimator? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.68f * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 13f * density
    }
    private val rect = RectF()
    private val clipPath = Path()

    override fun onDetachedFromWindow() {
        fillAnim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(if (w > 0) w else dpF(180f).toInt(), dpF(44f).toInt())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                holding = true
                triggered = false
                animate().scaleX(0.96f).scaleY(0.96f).setDuration(110L).start()
                fillAnim?.cancel()
                fillAnim = ValueAnimator.ofFloat(progress, 1f).apply {
                    duration = ((1f - progress) * 850f).toLong().coerceAtLeast(180L)
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        progress = it.animatedValue as Float
                        invalidate()
                        if (progress >= 0.995f && !triggered && holding) {
                            triggered = true
                            holding = false
                            animate().scaleX(1.03f).scaleY(1.03f).setDuration(120L).withEndAction {
                                animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                                TouchSoundEngine.play(context, TouchSoundEngine.SoundType.DELETE)
                                onConfirmed()
                            }.start()
                        }
                    }
                    start()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                holding = false
                animate().scaleX(1f).scaleY(1f).setDuration(170L).setInterpolator(OvershootInterpolator(1.6f)).start()
                if (!triggered) {
                    fillAnim?.cancel()
                    fillAnim = ValueAnimator.ofFloat(progress, 0f).apply {
                        duration = 240L
                        interpolator = DecelerateInterpolator(1.8f)
                        addUpdateListener {
                            progress = it.animatedValue as Float
                            invalidate()
                        }
                        start()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val isDark = AppTheme.of(context).isDark
        val r = h / 2f

        bgPaint.color = if (isDark) Color.parseColor("#28EF4444") else Color.parseColor("#1FEF4444")
        rect.set(dpF(1f), dpF(1f), w - dpF(1f), h - dpF(1f))
        canvas.drawRoundRect(rect, r, r, bgPaint)

        // Clipped liquid progress fill
        if (progress > 0.005f) {
            canvas.save()
            clipPath.reset()
            clipPath.addRoundRect(rect, r, r, Path.Direction.CW)
            canvas.clipPath(clipPath)
            canvas.drawRect(0f, 0f, w * progress, h, fillPaint)
            canvas.restore()
        }

        strokePaint.color = Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        canvas.drawRoundRect(rect, r, r, strokePaint)

        val label = when {
            triggered -> "Done!"
            holding && progress > 0.05f -> "$idleLabel  ${(progress * 100f).toInt()}%"
            else -> idleLabel
        }
        val textY = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f

        // Dual-tone contrast text (white on filled portion, accent on unfilled!)
        textPaint.color = accentColor
        canvas.drawText(label, w / 2f, textY, textPaint)
        if (progress > 0.02f) {
            canvas.save()
            canvas.clipRect(0f, 0f, w * progress, h)
            textPaint.color = Color.WHITE
            canvas.drawText(label, w / 2f, textY, textPaint)
            canvas.restore()
        }
    }
}

// 3. Liquid-Fill Heart View (fills bottom-to-top with live sloshing wave when liked!)
class LiquidHeartView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private var liked = false
    private var fillLevel = 0f
    private var animStartMs = 0L
    private var startLevel = 0f
    private var targetLevel = 0f
    private var animating = false
    private var idleColor = Color.parseColor("#8899B0")
    private val accentColor = Color.parseColor("#FF3B5C")

    private val heartPath = Path()
    private val wavePath = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = accentColor }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun setIdleColor(col: Int) {
        if (idleColor != col) {
            idleColor = col
            invalidate()
        }
    }

    fun setLiked(on: Boolean, animate: Boolean = true) {
        if (liked == on && !animating) {
            fillLevel = if (on) 1f else 0f
            invalidate()
            return
        }
        liked = on
        targetLevel = if (on) 1f else 0f
        if (!animate) {
            fillLevel = targetLevel
            animating = false
            invalidate()
            return
        }
        startLevel = fillLevel
        animStartMs = SystemClock.uptimeMillis()
        animating = true
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (animating) {
            val t = ((SystemClock.uptimeMillis() - animStartMs) / 520f).coerceIn(0f, 1f)
            val ease = 1f - (1f - t) * (1f - t) * (1f - t)
            fillLevel = startLevel + (targetLevel - startLevel) * ease
            if (t >= 1f) {
                fillLevel = targetLevel
                animating = false
            } else {
                postInvalidateOnAnimation()
            }
        }

        val s = minOf(w, h) * 0.64f
        val ox = (w - s) / 2f
        val oy = (h - s) / 2f

        heartPath.reset()
        heartPath.moveTo(ox + s * 0.50f, oy + s * 0.85f)
        heartPath.cubicTo(ox + s * 0.14f, oy + s * 0.61f, ox + s * 0.08f, oy + s * 0.33f, ox + s * 0.25f, oy + s * 0.20f)
        heartPath.cubicTo(ox + s * 0.37f, oy + s * 0.11f, ox + s * 0.47f, oy + s * 0.19f, ox + s * 0.50f, oy + s * 0.29f)
        heartPath.cubicTo(ox + s * 0.53f, oy + s * 0.19f, ox + s * 0.63f, oy + s * 0.11f, ox + s * 0.75f, oy + s * 0.20f)
        heartPath.cubicTo(ox + s * 0.92f, oy + s * 0.33f, ox + s * 0.86f, oy + s * 0.61f, ox + s * 0.50f, oy + s * 0.85f)
        heartPath.close()

        // Liquid fill inside clipped heart contour with sloshing sine wave!
        if (fillLevel > 0.01f) {
            canvas.save()
            canvas.clipPath(heartPath)
            val topY = oy + s * 0.88f - (s * 0.80f * fillLevel)
            val amp = if (animating) (s * 0.11f * sin(fillLevel * Math.PI).toFloat()) else 0f
            val phase = (SystemClock.uptimeMillis() % 1000L) / 1000f * 6.283f * 2.2f

            wavePath.reset()
            wavePath.moveTo(ox - s * 0.1f, oy + s * 1.1f)
            wavePath.lineTo(ox - s * 0.1f, topY)
            val steps = 12
            for (i in 0..steps) {
                val frac = i / steps.toFloat()
                val px = ox - s * 0.1f + (s * 1.2f) * frac
                val py = topY + sin((frac * 6.283f + phase).toDouble()).toFloat() * amp
                wavePath.lineTo(px, py)
            }
            wavePath.lineTo(ox + s * 1.1f, oy + s * 1.1f)
            wavePath.close()
            canvas.drawPath(wavePath, fillPaint)
            canvas.restore()
        }

        strokePaint.strokeWidth = (s * 0.088f).coerceAtLeast(1.8f * density)
        strokePaint.color = if (fillLevel > 0.4f) accentColor else idleColor
        canvas.drawPath(heartPath, strokePaint)
    }
}

// 4A. Ultra-Fast 0.25x Crystal Liquid-Glass Refraction Container (Saturation + Convex Lens + Bevel Edge!)
open class GlassBlurLinearLayout(ctx: Context) : LinearLayout(ctx) {
    companion object { @Volatile var suspendNestedCapture: Boolean = false }
    private val blurDensity = ctx.resources.displayMetrics.density
    private fun bdp(v: Float) = v * blurDensity
    var blurRadiusDp: Float = 18f; var blurCornerDp: Float = 26f
    var blurSourcesProvider: (() -> List<View>)? = null
    private var blurNode: Any? = null; private var isCapturingBlur = false; private var blurDirty = true; private var lastScrollInvalidateMs = 0L
    private var cachedW = -1; private var cachedH = -1; private var cachedBlurPx = -1f; private var cachedCrystal = -1; private var cachedDark = false
    private val blurClipPath = Path(); private val blurClipRect = RectF()
    private val innerClipPath = Path(); private val innerClipRect = RectF()
    private val myLoc = IntArray(2); private val srcLoc = IntArray(2)
    private val scrollSyncListener = ViewTreeObserver.OnScrollChangedListener {
        if (visibility == VISIBLE && isAttachedToWindow && width > 0 && height > 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastScrollInvalidateMs >= 28L) { lastScrollInvalidateMs = now; blurDirty = true; invalidate() }
        }
    }
    init { setWillNotDraw(false) }
    fun invalidateBlurBackdrop() { blurDirty = true; cachedCrystal = -1; invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); blurDirty = true; try { viewTreeObserver.addOnScrollChangedListener(scrollSyncListener) } catch (_: Throwable) {} }
    override fun onDetachedFromWindow() {
        try { viewTreeObserver.removeOnScrollChangedListener(scrollSyncListener) } catch (_: Throwable) {}
        blurDirty = true; cachedW = -1; cachedH = -1; cachedCrystal = -1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { try { (blurNode as? RenderNode)?.discardDisplayList() } catch (_: Throwable) {} }
        super.onDetachedFromWindow()
    }
    override fun draw(canvas: Canvas) {
        val livePct = AppPrefs.getInnerBlurPct(context); val crystalPct = AppPrefs.getCrystalGlassPct(context); val crystal = crystalPct / 100f
        val liveRadiusDp = if (livePct <= 0) 0f else (blurRadiusDp * (livePct / 65f)).coerceIn(1.5f, 30f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated && !isCapturingBlur && !suspendNestedCapture && width > 2 && height > 2 && (liveRadiusDp > 0.4f || crystal > 0.05f)) {
            val sources = blurSourcesProvider?.invoke()
            if (!sources.isNullOrEmpty()) {
                isCapturingBlur = true
                try {
                    val node = (blurNode as? RenderNode) ?: RenderNode("PTGlassTabBlur").also { blurNode = it }
                    val w = width; val h = height; val scale = 0.25f
                    val sw = (w * scale).toInt().coerceAtLeast(16); val sh = (h * scale).toInt().coerceAtLeast(16)
                    val rPx = if (liveRadiusDp <= 0.4f) 0f else (bdp(liveRadiusDp) * scale).coerceIn(0.6f, 15f)
                    val dark = AppTheme.of(context).isDark
                    val needRecord = blurDirty || cachedW != w || cachedH != h || cachedDark != dark || !node.hasDisplayList()
                    if (abs(cachedBlurPx - rPx) > 0.12f || cachedCrystal != crystalPct) {
                        val cm = android.graphics.ColorMatrix().apply { setSaturation(1.0f + crystal * 0.50f) }
                        val lift = crystal * 7.5f; cm.array[4] += lift; cm.array[9] += lift; cm.array[14] += lift
                        val cfEff = RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(cm))
                        node.setRenderEffect(if (rPx > 0.4f) RenderEffect.createChainEffect(RenderEffect.createBlurEffect(rPx, rPx, Shader.TileMode.CLAMP), cfEff) else cfEff)
                        cachedBlurPx = rPx; cachedCrystal = crystalPct
                    }
                    if (needRecord) {
                        node.setPosition(0, 0, sw, sh); getLocationInWindow(myLoc)
                        val rec = node.beginRecording(sw, sh)
                        try {
                            rec.scale(scale, scale)
                            rec.drawColor(if (dark) Color.parseColor("#0B1020") else Color.parseColor("#EDF1F9"))
                            for (src in sources) {
                                if (src === this || src.visibility != VISIBLE || src.width <= 0 || src.height <= 0) continue
                                src.getLocationInWindow(srcLoc)
                                val dx = (srcLoc[0] - myLoc[0]).toFloat(); val dy = (srcLoc[1] - myLoc[1]).toFloat()
                                if (dx >= w || dy >= h || dx + src.width <= 0f || dy + src.height <= 0f) continue
                                val sc = rec.save(); rec.translate(dx, dy); src.draw(rec); rec.restoreToCount(sc)
                            }
                        } finally { node.endRecording() }
                        val cr = bdp(blurCornerDp).coerceAtMost(minOf(w, h) * 0.5f)
                        blurClipRect.set(0f, 0f, w.toFloat(), h.toFloat()); blurClipPath.reset(); blurClipPath.addRoundRect(blurClipRect, cr, cr, Path.Direction.CW)
                        val bev = bdp(4.5f)
                        if (w > bev * 4f && h > bev * 4f) {
                            innerClipRect.set(bev, bev, w - bev, h - bev)
                            innerClipPath.reset(); innerClipPath.addRoundRect(innerClipRect, (cr - bev * 0.7f).coerceAtLeast(0f), (cr - bev * 0.7f).coerceAtLeast(0f), Path.Direction.CW)
                        }
                        blurDirty = false; cachedW = w; cachedH = h; cachedDark = dark
                    }
                    if (node.hasDisplayList()) {
                        val invX = w.toFloat() / sw.toFloat(); val invY = h.toFloat() / sh.toFloat()
                        val coreZ = 1.0f + crystal * 0.068f
                        val save = canvas.save(); canvas.clipPath(blurClipPath)
                        canvas.save(); canvas.scale(coreZ, coreZ, w * 0.5f, h * 0.5f); canvas.scale(invX, invY); canvas.drawRenderNode(node); canvas.restore()
                        if (crystal > 0.14f && !innerClipPath.isEmpty) {
                            val edgeZ = 1.0f + crystal * 0.16f
                            val sE = canvas.save(); canvas.clipOutPath(innerClipPath); canvas.scale(edgeZ, edgeZ, w * 0.5f, h * 0.5f); canvas.scale(invX, invY); canvas.drawRenderNode(node); canvas.restoreToCount(sE)
                        }
                        canvas.restoreToCount(save)
                    }
                } catch (_: Throwable) {} finally { isCapturingBlur = false }
            }
        }
        super.draw(canvas)
    }
}

// 4. Crystal-Clear Water-Droplet Elastic Liquid-Glass Bottom Navigation Container
class ElasticLiquidNavContainer(ctx: Context) : GlassBlurLinearLayout(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density
    private var activeIndex = 0; private var curLeft = 0f; private var curRight = 0f; private var tgtLeft = 0f; private var tgtRight = 0f
    private var initialized = false; private var gliding = false; private var lastFrameMs = 0L
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.85f * density }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF(); private val rimMatrix = Matrix()
    private var isDarkTheme = true; private var cachedLensH = -1; private var cachedLensBlend = -1; private var cachedLensShine = -1; private var cachedLensDark = true
    private var rimSweep: android.graphics.SweepGradient? = null
    init { setWillNotDraw(false) }
    fun applyTheme() { isDarkTheme = AppTheme.of(context).isDark; cachedLensH = -1; invalidateBlurBackdrop() }
    fun glideToIndex(index: Int, animate: Boolean = true) {
        val clamped = index.coerceIn(0, (childCount - 1).coerceAtLeast(0)); activeIndex = clamped
        val child = getChildAt(clamped) ?: return
        if (child.width <= 0) { post { glideToIndex(clamped, animate) }; return }
        tgtLeft = child.left.toFloat() + dpF(2f); tgtRight = child.right.toFloat() - dpF(2f)
        if (!initialized || !animate) { curLeft = tgtLeft; curRight = tgtRight; initialized = true; gliding = false; invalidate() }
        else { lastFrameMs = SystemClock.uptimeMillis(); gliding = true; postInvalidateOnAnimation() }
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val child = getChildAt(activeIndex) ?: return
        if (child.width > 0) { tgtLeft = child.left.toFloat() + dpF(2f); tgtRight = child.right.toFloat() - dpF(2f); if (!initialized) { curLeft = tgtLeft; curRight = tgtRight; initialized = true } }
    }
    private fun ensureLensShaders(top: Float, bot: Float) {
        val blendPct = AppPrefs.glassBlendPctLive; val shinePct = AppPrefs.glassShinePctLive; val h = (bot - top).toInt()
        if (cachedLensH == h && cachedLensBlend == blendPct && cachedLensShine == shinePct && cachedLensDark == isDarkTheme && rimSweep != null) return
        cachedLensH = h; cachedLensBlend = blendPct; cachedLensShine = shinePct; cachedLensDark = isDarkTheme
        val b = blendPct.coerceIn(0, 100) / 100f; val sh = shinePct.coerceIn(0, 100) / 100f
        lensPaint.shader = LinearGradient(
            0f, top, 0f, bot,
            if (isDarkTheme) intArrayOf(Color.argb((30 + b * 40f).toInt(), 255, 255, 255), Color.argb((8 + b * 20f).toInt(), 110, 195, 255), Color.argb((22 + b * 36f).toInt(), 255, 255, 255))
            else intArrayOf(Color.argb((58 + b * 82f).toInt(), 255, 255, 255), Color.argb((10 + b * 36f).toInt(), 205, 234, 255), Color.argb((46 + b * 74f).toInt(), 255, 255, 255)),
            floatArrayOf(0f, 0.50f, 1f), Shader.TileMode.CLAMP
        )
        glowPaint.shader = LinearGradient(0f, top, 0f, top + (bot - top) * 0.34f, intArrayOf(Color.argb(((if (isDarkTheme) 110 else 225) * sh).toInt().coerceIn(0, 235), 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        val rA = (70 + sh * 185f).toInt().coerceIn(40, 255)
        rimSweep = android.graphics.SweepGradient(
            0f, 0f,
            if (isDarkTheme) intArrayOf(Color.argb((95 * sh).toInt(), 110, 212, 255), Color.argb(rA, 255, 255, 255), Color.argb((56 * sh).toInt(), 255, 255, 255), Color.argb(rA, 255, 255, 255), Color.argb((95 * sh).toInt(), 110, 212, 255))
            else intArrayOf(Color.argb((125 * sh).toInt(), 56, 182, 255), Color.argb(rA, 255, 255, 255), Color.argb((74 * sh).toInt(), 0, 122, 255), Color.argb(rA, 255, 255, 255), Color.argb((125 * sh).toInt(), 56, 182, 255)),
            floatArrayOf(0f, 0.16f, 0.44f, 0.68f, 1f)
        )
        rimPaint.shader = rimSweep
    }
    override fun dispatchDraw(canvas: Canvas) {
        if (initialized && curRight > curLeft + 4f && height > 0) {
            if (gliding) {
                val now = SystemClock.uptimeMillis(); val dt = ((now - lastFrameMs).coerceIn(4L, 34L)) / 16.67f; lastFrameMs = now
                val movingRight = tgtRight > curRight || tgtLeft > curLeft
                curLeft += (tgtLeft - curLeft) * ((if (movingRight) 0.20f else 0.40f) * dt).coerceAtMost(0.85f)
                curRight += (tgtRight - curRight) * ((if (movingRight) 0.40f else 0.20f) * dt).coerceAtMost(0.85f)
                if (abs(tgtLeft - curLeft) < 0.8f && abs(tgtRight - curRight) < 0.8f) { curLeft = tgtLeft; curRight = tgtRight; gliding = false }
                else postInvalidateOnAnimation()
            }
            val top = dpF(6f); val bot = height - dpF(6f); val rad = (bot - top) / 2f
            pillRect.set(curLeft, top, curRight, bot); ensureLensShaders(top, bot)
            canvas.drawRoundRect(pillRect, rad, rad, lensPaint); canvas.drawRoundRect(pillRect, rad, rad, glowPaint)
            rimMatrix.setTranslate(pillRect.centerX(), pillRect.centerY()); rimSweep?.setLocalMatrix(rimMatrix)
            canvas.drawRoundRect(pillRect, rad, rad, rimPaint)
        }
        super.dispatchDraw(canvas)
    }
}

// 5. Shimmering Skeleton Handoff View (video cards skeleton while Home / Search loads!)
class SkeletonFeedView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    private var shimmerPhase = 0f
    private var shimmerShader: LinearGradient? = null
    private var shimmerDarkCached: Boolean? = null
    private var shimmerWidthCached: Float = -1f
    private val shimmerMatrix = Matrix()
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1250L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            shimmerPhase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isClickable = false
        isFocusable = false
    }

    fun showSkeleton() {
        animate().cancel()
        visibility = VISIBLE
        alpha = 1f
        if (!anim.isStarted) anim.start()
    }

    fun handoffHide() {
        if (visibility != VISIBLE) return
        animate().cancel()
        animate()
            .alpha(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                anim.cancel()
                visibility = GONE
                alpha = 1f
            }
            .start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = AppTheme.of(context)
        canvas.drawColor(p.bg)

        basePaint.color = if (p.isDark) Color.parseColor("#1D2234") else Color.parseColor("#E3E8F2")
        val hiCol = if (p.isDark) Color.parseColor("#35FFFFFF") else Color.parseColor("#B0FFFFFF")

        if (shimmerShader == null || shimmerDarkCached != p.isDark || shimmerWidthCached != w) {
            shimmerDarkCached = p.isDark
            shimmerWidthCached = w
            shimmerShader = LinearGradient(
                0f, 0f, w * 0.55f, dpF(40f),
                intArrayOf(Color.TRANSPARENT, hiCol, Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            shimmerPaint.shader = shimmerShader
        }
        shimmerMatrix.setTranslate(-w * 0.6f + (w * 2.2f) * shimmerPhase, 0f)
        shimmerShader?.setLocalMatrix(shimmerMatrix)

        val pad = dpF(12f)
        val cardW = w - pad * 2f
        val thumbH = cardW * 0.56f
        var y = dpF(122f)

        fun drawBlock(l: Float, t: Float, r: Float, b: Float, rad: Float) {
            rect.set(l, t, r, b)
            canvas.drawRoundRect(rect, rad, rad, basePaint)
            canvas.drawRoundRect(rect, rad, rad, shimmerPaint)
        }

        for (i in 0 until 3) {
            if (y > h) break
            // 16:9 Thumbnail skeleton
            drawBlock(pad, y, pad + cardW, y + thumbH, dpF(16f))
            val metaY = y + thumbH + dpF(11f)
            // Channel avatar circle
            val avD = dpF(36f)
            drawBlock(pad, metaY, pad + avD, metaY + avD, avD / 2f)
            // 2 Title bars
            val txL = pad + avD + dpF(10f)
            drawBlock(txL, metaY + dpF(2f), pad + cardW - dpF(24f), metaY + dpF(14f), dpF(6f))
            drawBlock(txL, metaY + dpF(21f), pad + cardW * 0.62f, metaY + dpF(31f), dpF(5f))
            y = metaY + avD + dpF(22f)
        }
    }
}
