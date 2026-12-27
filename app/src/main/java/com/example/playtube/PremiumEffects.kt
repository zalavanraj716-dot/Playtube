package com.example.playtube

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

object PremiumGlass {
    // 3D Raised Tactile Liquid Glass (single crisp hairline + convex top-highlight + bottom depth shade, ZERO double lines!)
    fun rect(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val rimWidth = strokePx.coerceAtLeast(1)
        val refinedTop = if (isDark) {
            blendColor(topColor, Color.parseColor("#F0262D47"), 0.42f)
        } else {
            blendColor(topColor, Color.parseColor("#FCFFFFFF"), 0.55f)
        }
        val refinedBot = if (isDark) {
            blendColor(botColor, Color.parseColor("#EA0E1222"), 0.44f)
        } else {
            blendColor(botColor, Color.parseColor("#F0E4ECFA"), 0.48f)
        }
        val refinedStroke = if (isDark) {
            Color.parseColor("#38FFFFFF")
        } else {
            Color.parseColor("#2E1D2B4C")
        }

        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(refinedTop, refinedBot)
        ).apply {
            cornerRadius = radiusPx
            setStroke(rimWidth, refinedStroke)
        }

        val innerRad = (radiusPx - rimWidth).coerceAtLeast(0f)
        // Top-left bright convex highlight for genuine 3D raised feel
        val sheenTop = if (isDark) Color.parseColor("#30FFFFFF") else Color.parseColor("#B8FFFFFF")
        val sheenMid = if (isDark) Color.parseColor("#0AFFFFFF") else Color.parseColor("#26FFFFFF")
        val sheenBot = if (isDark) Color.parseColor("#22000000") else Color.parseColor("#181D2B4C")
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(sheenTop, sheenMid, Color.TRANSPARENT, sheenBot)
        ).apply {
            cornerRadius = innerRad
        }

        // Subtle vertical top-bevel light & bottom-edge depth
        val bevel = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#90FFFFFF"),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                if (isDark) Color.parseColor("#36000000") else Color.parseColor("#1C1A2540")
            )
        ).apply {
            cornerRadius = innerRad
        }

        return LayerDrawable(arrayOf(base, sheen, bevel)).apply {
            setLayerInset(1, rimWidth, rimWidth, rimWidth, rimWidth)
            setLayerInset(2, rimWidth, rimWidth, rimWidth, rimWidth)
        }
    }

    fun squircle(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        strokePx: Int,
        isDark: Boolean
    ): Drawable = rect(topColor, botColor, strokeColor, radiusPx, strokePx, isDark)

    fun oval(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val rimWidth = strokePx.coerceAtLeast(1)
        val refinedTop = if (isDark) {
            blendColor(topColor, Color.parseColor("#EE29314D"), 0.42f)
        } else {
            blendColor(topColor, Color.parseColor("#FCFFFFFF"), 0.55f)
        }
        val refinedBot = if (isDark) {
            blendColor(botColor, Color.parseColor("#E6101526"), 0.44f)
        } else {
            blendColor(botColor, Color.parseColor("#EEE3EBFA"), 0.48f)
        }
        val refinedStroke = if (isDark) {
            Color.parseColor("#3EFFFFFF")
        } else {
            Color.parseColor("#301D2B4C")
        }
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(refinedTop, refinedBot)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(rimWidth, refinedStroke)
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                if (isDark) Color.parseColor("#34FFFFFF") else Color.parseColor("#B5FFFFFF"),
                Color.TRANSPARENT,
                if (isDark) Color.parseColor("#2A000000") else Color.parseColor("#1A1A2540")
            )
        ).apply {
            shape = GradientDrawable.OVAL
        }
        return LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, rimWidth, rimWidth, rimWidth, rimWidth)
        }
    }

    // Adds soft 360-degree 3D raised shadow around any button, icon, card, or thumbnail
    fun apply3d(view: View, elevDp: Float = 6f, isDark: Boolean = true) {
        val d = view.resources.displayMetrics.density
        view.elevation = elevDp * d
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineAmbientShadowColor = if (isDark) Color.parseColor("#99000000") else Color.parseColor("#44141E3A")
            view.outlineSpotShadowColor = if (isDark) Color.parseColor("#CC000000") else Color.parseColor("#62141E3A")
        }
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val a = (Color.alpha(c1) * inv + Color.alpha(c2) * ratio).toInt().coerceIn(0, 255)
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }
}

// Synthesized low-latency crystal shimmer chime synced to the dot-matrix ripple (never grabs AudioFocus)
object TouchSoundEngine {
    private var soundPool: SoundPool? = null
    private var soundId: Int = 0
    @Volatile private var loaded: Boolean = false
    private var lastPlayMs: Long = 0L

    fun init(ctx: Context) {
        if (soundPool != null) return
        try {
            val appCtx = ctx.applicationContext
            val wavFile = File(appCtx.cacheDir, "pt_dot_ripple_v1.wav")
            if (!wavFile.exists() || wavFile.length() < 100L) {
                writeRippleChimeWav(wavFile)
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build()
            sp.setOnLoadCompleteListener { _, id, status ->
                if (status == 0 && id == soundId) loaded = true
            }
            soundPool = sp
            soundId = sp.load(wavFile.absolutePath, 1)
        } catch (_: Throwable) {}
    }

    private fun writeRippleChimeWav(outFile: File) {
        val sampleRate = 44100
        val durationSec = 0.068
        val numSamples = (sampleRate * durationSec).toInt()
        val dataBytes = numSamples * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)

        // Standard 44-byte PCM WAV header
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // Mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)

        var phase1 = 0.0
        var phase2 = 0.0
        var phase3 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate.toDouble()
            // Gentle upward shimmer glide + glassy harmonic blend
            val glide = 1.0 + 0.045 * (1.0 - exp(-t * 95.0))
            phase1 += 2.0 * PI * (1046.5 * glide) / sampleRate
            phase2 += 2.0 * PI * (1568.0 * glide) / sampleRate
            phase3 += 2.0 * PI * (2349.3 * glide) / sampleRate

            val attack = min(1.0, t / 0.0045)
            val env1 = attack * exp(-t * 52.0)
            val env2 = (if (t > 0.004) min(1.0, (t - 0.004) / 0.005) else 0.0) * exp(-t * 62.0)
            val env3 = attack * exp(-t * 95.0)

            val sample = (sin(phase1) * 0.48 * env1) +
                (sin(phase2) * 0.30 * env2) +
                (sin(phase3) * 0.16 * env3)
            val pcm = (sample * 11500.0).toInt().coerceIn(-32767, 32767).toShort()
            buf.putShort(pcm)
        }
        FileOutputStream(outFile).use { it.write(buf.array()) }
    }

    fun play(ctx: Context, forcePreview: Boolean = false) {
        if (!forcePreview && !AppPrefs.isTouchSoundEnabled(ctx)) return
        val now = SystemClock.uptimeMillis()
        if (!forcePreview && now - lastPlayMs < 46L) return
        lastPlayMs = now
        if (soundPool == null) init(ctx)
        if (!loaded || soundId <= 0) return
        try {
            val pitch = 0.97f + Random.nextFloat() * 0.07f
            soundPool?.play(soundId, 0.42f, 0.42f, 1, 0, pitch)
        } catch (_: Throwable) {}
    }

    fun release() {
        loaded = false
        soundId = 0
        try { soundPool?.release() } catch (_: Throwable) {}
        soundPool = null
    }
}

// Compact Liquid-White Glow Ripple (tight 22dp radius, pre-cached shaders -> ZERO GC / ZERO LAG)
class GeminiSparkleOverlayView(ctx: Context) : View(ctx) {
    private class Burst {
        var active = false
        var x = 0f
        var y = 0f
        var startMs = 0L
        var scale = 1f
    }

    var isDarkTheme: Boolean = true
    private val pool = Array(5) { Burst() }
    private var nextIdx = 0
    private var lastTrailMs = 0L
    private val screenLoc = IntArray(2)
    private val durationMs = 380f
    private val density = ctx.resources.displayMetrics.density
    private val baseMaxRadius = 32f * density
    private val dotSpacing = 5.0f * density

    private val shaderMatrix = Matrix()
    private val liquidWhiteDark = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            Color.argb(235, 255, 255, 255),
            Color.argb(145, 238, 246, 255),
            Color.argb(0, 220, 238, 255)
        ),
        floatArrayOf(0f, 0.48f, 1f),
        Shader.TileMode.CLAMP
    )
    private val liquidWhiteLight = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            Color.argb(225, 255, 255, 255),
            Color.argb(118, 175, 202, 248),
            Color.argb(0, 150, 185, 245)
        ),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP
    )

    private val centerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val dotCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun spawn(rawX: Float, rawY: Float, scale: Float = 1f, playSound: Boolean = true) {
        getLocationOnScreen(screenLoc)
        val b = pool[nextIdx]
        nextIdx = (nextIdx + 1) % pool.size
        b.x = rawX - screenLoc[0]
        b.y = rawY - screenLoc[1]
        b.startMs = SystemClock.uptimeMillis()
        b.scale = scale
        b.active = true
        if (playSound) TouchSoundEngine.play(context)
        postInvalidateOnAnimation()
    }

    fun spawnTrail(rawX: Float, rawY: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTrailMs < 80L) return
        lastTrailMs = now
        spawn(rawX, rawY, scale = 0.72f, playSound = false)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var anyActive = false
        val activeShader = if (isDarkTheme) liquidWhiteDark else liquidWhiteLight
        centerGlowPaint.shader = activeShader
        rimPaint.color = if (isDarkTheme) Color.WHITE else Color.rgb(245, 249, 255)
        dotCorePaint.color = if (isDarkTheme) Color.WHITE else Color.rgb(248, 251, 255)

        for (b in pool) {
            if (!b.active) continue
            val t = (now - b.startMs) / durationMs
            if (t >= 1f) {
                b.active = false
                continue
            }
            anyActive = true

            val inv = 1f - t
            val ease = 1f - inv * inv * inv
            val maxR = baseMaxRadius * b.scale
            val waveR = maxR * (0.16f + 0.84f * ease)
            val bandHalf = 11.2f * density * b.scale
            val env = inv * (0.30f + 0.70f * inv)

            val bloomR = (9f * density + maxR * 0.92f * ease).coerceAtLeast(2f)
            shaderMatrix.setScale(bloomR, bloomR)
            shaderMatrix.postTranslate(b.x, b.y)
            activeShader.setLocalMatrix(shaderMatrix)
            centerGlowPaint.alpha = (env * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(b.x, b.y, bloomR, centerGlowPaint)

            rimPaint.alpha = (inv * inv * (if (isDarkTheme) 195f else 170f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(b.x, b.y, waveR, rimPaint)

            val outerBound = min(maxR, waveR + bandHalf)
            val innerBound = (waveR - bandHalf).coerceAtLeast(0f)
            val outerSq = outerBound * outerBound
            val innerSq = innerBound * innerBound

            val startCol = floor(((b.x - outerBound) / dotSpacing).toDouble()).toInt()
            val endCol = floor(((b.x + outerBound) / dotSpacing).toDouble()).toInt()
            val startRow = floor(((b.y - outerBound) / dotSpacing).toDouble()).toInt()
            val endRow = floor(((b.y + outerBound) / dotSpacing).toDouble()).toInt()

            for (row in startRow..endRow) {
                val py = row * dotSpacing
                val dy = py - b.y
                val dySq = dy * dy
                if (dySq > outerSq) continue
                for (col in startCol..endCol) {
                    val px = col * dotSpacing
                    val dx = px - b.x
                    val dSq = dx * dx + dySq
                    if (dSq > outerSq || dSq < innerSq) continue

                    val dist = sqrt(dSq)
                    val norm = abs(dist - waveR) / bandHalf
                    if (norm >= 1f) continue

                    val bell = cos(norm * (PI.toFloat() * 0.5f))
                    val intensity = bell * bell * env
                    if (intensity < 0.08f) continue

                    val dotR = (0.45f + 1.35f * intensity) * density
                    dotCorePaint.alpha = (intensity * 245f).toInt().coerceIn(0, 255)
                    canvas.drawCircle(px, py, dotR, dotCorePaint)
                }
            }
        }
        if (anyActive) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        for (b in pool) b.active = false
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

    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2AFFFFFF") }
    private val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val playPath = Path()
    private val barRect = RectF()
    private val sweepMatrix = Matrix()
    private val glowMatrix = Matrix()
    private val tripleColors = intArrayOf(
        Color.parseColor("#60D5FF"),
        Color.parseColor("#9B7BFF"),
        Color.parseColor("#FF5C8A")
    )
    private val sweepShader = SweepGradient(
        0f, 0f,
        intArrayOf(
            Color.parseColor("#00FFFFFF"),
            Color.parseColor("#60D5FF"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#FF5C8A"),
            Color.parseColor("#00FFFFFF")
        ),
        floatArrayOf(0f, 0.25f, 0.55f, 0.85f, 1f)
    )
    private val ambientShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Color.parseColor("#507C5CFF"), Color.parseColor("#2860D5FF"), Color.TRANSPARENT),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP
    )

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1450L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#F4070912"))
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

        val breath = 1f + 0.055f * sin(phase * 2.0 * PI).toFloat()

        // 1. Soft breathing aurora glow behind the triple ripple
        val ambR = dpF(74f) * breath
        glowMatrix.setScale(ambR, ambR)
        glowMatrix.postTranslate(cx, cy)
        ambientShader.setLocalMatrix(glowMatrix)
        glowPaint.shader = ambientShader
        canvas.drawCircle(cx, cy, ambR, glowPaint)

        // 2. Triple-Ring Liquid Expanding Ripples (3 staggered concentric waves!)
        for (i in 0 until 3) {
            val p = (phase + i / 3f) % 1f
            val inv = 1f - p
            val ease = 1f - inv * inv
            val rad = dpF(24f) + dpF(42f) * ease
            ringPaint.color = tripleColors[i]
            ringPaint.strokeWidth = dpF(2.2f) * inv + dpF(0.45f)
            ringPaint.alpha = (inv * inv * 210f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, rad, ringPaint)
        }

        // 3. Smooth rotating specular halo ring
        val ringR = dpF(27f)
        sweepMatrix.setRotate(phase * 360f)
        sweepMatrix.postTranslate(cx, cy)
        sweepShader.setLocalMatrix(sweepMatrix)
        auroraPaint.shader = sweepShader
        auroraPaint.strokeWidth = dpF(3.0f)
        canvas.drawCircle(cx, cy, ringR, auroraPaint)

        // 4. Frosted liquid-glass center orb
        val orbR = dpF(21f) * breath
        orbPaint.color = Color.parseColor("#D6191D30")
        canvas.drawCircle(cx, cy, orbR, orbPaint)
        ringPaint.color = Color.parseColor("#88FFFFFF")
        ringPaint.strokeWidth = dpF(1.1f)
        ringPaint.alpha = 200
        canvas.drawCircle(cx, cy, orbR, ringPaint)

        // 5. Crisp Play triangle inside orb
        val s = dpF(8.6f) * breath
        playPath.reset()
        playPath.moveTo(cx - s * 0.42f, cy - s * 0.72f)
        playPath.lineTo(cx + s * 0.86f, cy)
        playPath.lineTo(cx - s * 0.42f, cy + s * 0.72f)
        playPath.close()
        canvas.drawPath(playPath, playPaint)

        // 6. Sleek glowing liquid loading pill below orb
        val barW = dpF(92f)
        val barH = dpF(3.2f)
        val barL = cx - barW / 2f
        val barT = cy + dpF(48f)
        barRect.set(barL, barT, barL + barW, barT + barH)
        canvas.drawRoundRect(barRect, barH, barH, barTrackPaint)

        val segW = barW * 0.40f
        val travel = barW + segW
        val segL = (barL - segW + travel * phase).coerceIn(barL, barL + barW)
        val segR = (barL + travel * phase).coerceIn(barL, barL + barW)
        if (segR > segL + 1f) {
            barFillPaint.color = Color.parseColor("#78D2FF")
            barRect.set(segL, barT, segR, barT + barH)
            canvas.drawRoundRect(barRect, barH, barH, barFillPaint)
        }
    }
}
