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
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioAttributes
import android.media.SoundPool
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
    fun rect(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, botColor)).apply {
            cornerRadius = radiusPx
            setStroke(strokePx, strokeColor)
        }
        val sheenTop = if (isDark) Color.parseColor("#30FFFFFF") else Color.parseColor("#88FFFFFF")
        val sheenMid = if (isDark) Color.parseColor("#0BFFFFFF") else Color.parseColor("#22FFFFFF")
        val sheenBot = if (isDark) Color.parseColor("#14A5C8FF") else Color.parseColor("#18B8D4FF")
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(sheenTop, sheenMid, Color.TRANSPARENT, sheenBot)
        ).apply {
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
        }
        val innerRim = GradientDrawable().apply {
            cornerRadius = (radiusPx - strokePx).coerceAtLeast(0f)
            setColor(Color.TRANSPARENT)
            setStroke(
                strokePx.coerceAtLeast(1),
                if (isDark) Color.parseColor("#2AFFFFFF") else Color.parseColor("#66FFFFFF")
            )
        }
        return LayerDrawable(arrayOf(base, sheen, innerRim)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
            setLayerInset(2, strokePx, strokePx, strokePx, strokePx * 2)
        }
    }

    fun oval(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        strokePx: Int,
        isDark: Boolean
    ): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topColor, botColor)).apply {
            shape = GradientDrawable.OVAL
            setStroke(strokePx, strokeColor)
        }
        val sheenTop = if (isDark) Color.parseColor("#38FFFFFF") else Color.parseColor("#90FFFFFF")
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(sheenTop, Color.TRANSPARENT, if (isDark) Color.parseColor("#1AA5C8FF") else Color.parseColor("#20A8CEFF"))
        ).apply {
            shape = GradientDrawable.OVAL
        }
        return LayerDrawable(arrayOf(base, sheen)).apply {
            setLayerInset(1, strokePx, strokePx, strokePx, strokePx)
        }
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

// Galaxy AI Halftone Dot-Matrix Wave Ripple with Soft Luminous Glow (matched to video_1.mp4)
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
    private val durationMs = 520f
    private val density = ctx.resources.displayMetrics.density
    private val baseMaxRadius = 74f * density
    private val dotSpacing = 6.8f * density

    private val waveGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
        if (now - lastTrailMs < 82L) return
        lastTrailMs = now
        spawn(rawX, rawY, scale = 0.68f, playSound = false)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var anyActive = false

        val glowRgb = if (isDarkTheme) Color.rgb(120, 214, 255) else Color.rgb(74, 134, 255)
        val haloRgb = if (isDarkTheme) Color.rgb(156, 218, 255) else Color.rgb(92, 132, 255)
        val coreRgb = if (isDarkTheme) Color.rgb(245, 251, 255) else Color.rgb(66, 108, 248)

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
            val waveR = maxR * (0.14f + 0.92f * ease)
            val bandHalf = 23f * density * b.scale
            val env = min(1f, t / 0.14f) * (inv * (0.35f + 0.65f * inv))

            // 1. Soft luminous wave glow following the expanding dot crest
            val glowOuter = (waveR + bandHalf * 1.15f).coerceAtLeast(4f)
            val crestStop = (waveR / glowOuter).coerceIn(0.10f, 0.86f)
            val innerStop = ((waveR - bandHalf * 0.9f) / glowOuter).coerceIn(0f, crestStop - 0.05f)
            val glowAlpha = (env * (if (isDarkTheme) 84f else 56f)).toInt().coerceIn(0, 255)
            waveGlowPaint.shader = RadialGradient(
                b.x, b.y, glowOuter,
                intArrayOf(
                    Color.argb(0, Color.red(glowRgb), Color.green(glowRgb), Color.blue(glowRgb)),
                    Color.argb(glowAlpha, Color.red(glowRgb), Color.green(glowRgb), Color.blue(glowRgb)),
                    Color.argb(0, Color.red(glowRgb), Color.green(glowRgb), Color.blue(glowRgb))
                ),
                floatArrayOf(innerStop, crestStop, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(b.x, b.y, glowOuter, waveGlowPaint)

            // 2. Crisp halftone dot-matrix wave locked to a uniform geometric grid
            val outerBound = min(maxR, waveR + bandHalf)
            val innerBound = (waveR - bandHalf).coerceAtLeast(0f)
            val outerSq = outerBound * outerBound
            val innerSq = innerBound * innerBound

            val startCol = floor(((b.x - outerBound) / dotSpacing).toDouble()).toInt()
            val endCol = floor(((b.x + outerBound) / dotSpacing).toDouble()).toInt()
            val startRow = floor(((b.y - outerBound) / dotSpacing).toDouble()).toInt()
            val endRow = floor(((b.y + outerBound) / dotSpacing).toDouble()).toInt()

            dotHaloPaint.color = haloRgb
            dotCorePaint.color = coreRgb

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

                    // Smooth bell-curve crest so dots grow & shrink organically without any gap
                    val bell = cos(norm * (PI.toFloat() * 0.5f))
                    val edgeFade = (1f - (dist / maxR) * (dist / maxR)).coerceIn(0f, 1f)
                    val intensity = bell * bell * env * (0.25f + 0.75f * edgeFade)
                    if (intensity < 0.04f) continue

                    val dotR = (0.48f + 2.10f * intensity) * density
                    if (intensity > 0.28f) {
                        dotHaloPaint.alpha = (intensity * (if (isDarkTheme) 98f else 72f)).toInt().coerceIn(0, 255)
                        canvas.drawCircle(px, py, dotR * 1.85f, dotHaloPaint)
                    }
                    dotCorePaint.alpha = (intensity * (if (isDarkTheme) 248f else 215f)).toInt().coerceIn(0, 255)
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

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glassCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val playPath = Path()

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#EE08080E"))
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

        for (i in 0 until 2) {
            val p = (phase + i * 0.5f) % 1f
            val inv = 1f - p
            val rad = dpF(22f) + dpF(34f) * p
            ringPaint.color = if (i == 0) Color.parseColor("#8B7BFF") else Color.parseColor("#60C5FF")
            ringPaint.strokeWidth = dpF(2.2f) * inv + dpF(0.6f)
            ringPaint.alpha = (inv * inv * 190f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, rad, ringPaint)
        }

        val pulseScale = 1f + 0.05f * sin(phase * 2.0 * PI).toFloat()
        val baseR = dpF(22f) * pulseScale
        glassCirclePaint.color = Color.parseColor("#CC1E2030")
        canvas.drawCircle(cx, cy, baseR, glassCirclePaint)
        ringPaint.color = Color.parseColor("#66FFFFFF")
        ringPaint.strokeWidth = dpF(1.2f)
        ringPaint.alpha = 160
        canvas.drawCircle(cx, cy, baseR, ringPaint)

        val s = dpF(9f) * pulseScale
        playPath.reset()
        playPath.moveTo(cx - s * 0.45f, cy - s * 0.72f)
        playPath.lineTo(cx + s * 0.85f, cy)
        playPath.lineTo(cx - s * 0.45f, cy + s * 0.72f)
        playPath.close()
        canvas.drawPath(playPath, playPaint)
    }
}
