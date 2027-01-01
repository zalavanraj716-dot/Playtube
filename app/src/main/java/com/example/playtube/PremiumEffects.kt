package com.example.playtube
import android.media.AudioManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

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
    fun rect(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        @Suppress("UNUSED_PARAMETER") strokePx: Int,
        isDark: Boolean
    ): Drawable = OriginalButtonEngine.glassSurface(topColor, botColor, strokeColor, radiusPx, isOval = false, isDark = isDark)

    fun squircle(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        radiusPx: Float,
        @Suppress("UNUSED_PARAMETER") strokePx: Int,
        isDark: Boolean
    ): Drawable = OriginalButtonEngine.glassSurface(topColor, botColor, strokeColor, radiusPx, isOval = false, isDark = isDark)

    fun inset(radiusPx: Float, isDark: Boolean): Drawable = NeumorphStyle.inset(radiusPx, isDark)

    fun oval(
        topColor: Int,
        botColor: Int,
        strokeColor: Int,
        @Suppress("UNUSED_PARAMETER") strokePx: Int,
        isDark: Boolean
    ): Drawable = OriginalButtonEngine.glassSurface(topColor, botColor, strokeColor, 999f, isOval = true, isDark = isDark)

    fun apply3d(view: View, elevDp: Float = 5f, isDark: Boolean = true) {
        val d = view.resources.displayMetrics.density
        view.elevation = (elevDp * 0.28f) * d
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineAmbientShadowColor = if (isDark) Color.parseColor("#24000000") else Color.parseColor("#12000000")
            view.outlineSpotShadowColor = if (isDark) Color.parseColor("#38000000") else Color.parseColor("#1C000000")
        }
    }
}

// Synthesized low-latency crystal shimmer chime synced to the dot-matrix ripple (never grabs AudioFocus)
object TouchSoundEngine {
    enum class SoundType(val fileName: String, val volume: Float) {
        TAP("sfx_tap.wav", 0.80f),
        NAV_TAB("sfx_nav.wav", 0.80f),
        CHIP("sfx_chip.wav", 0.80f),
        TOGGLE_ON("sfx_on.wav", 0.80f),
        TOGGLE_OFF("sfx_off.wav", 0.80f),
        PLAY_PAUSE("sfx_play.wav", 0.80f),
        SKIP("sfx_skip.wav", 0.80f),
        HEART("sfx_heart.wav", 0.80f),
        DOWNLOAD("sfx_dl.wav", 0.80f),
        DELETE("sfx_del.wav", 0.80f),
        SHEET_OPEN("sfx_sheet.wav", 0.80f),
        TICK("sfx_tick.wav", 0.80f)
    }

    private const val TAG_SOUND_TYPE = 0x50745301
    private const val SAMPLE_RATE = 44100

    private val exec = Executors.newSingleThreadExecutor()
    private val soundIds = EnumMap<SoundType, Int>(SoundType::class.java)
    private val loadedIds = ConcurrentHashMap.newKeySet<Int>()

    @Volatile private var soundPool: SoundPool? = null
    @Volatile private var appCtx: Context? = null
    @Volatile private var initialized = false
    @Volatile private var lastPlayedMs = 0L

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (initialized && soundPool != null) return
        initialized = true
        val c = ctx.applicationContext
        exec.execute {
            try {
                @Suppress("DEPRECATION")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setLegacyStreamType(AudioManager.STREAM_SYSTEM)
                    .build()
                val sp = SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build()
                sp.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) loadedIds.add(sampleId)
                }
                val dir = File(c.cacheDir, "pt_sfx_v3").apply { mkdirs() }
                for (st in SoundType.values()) {
                    val f = File(dir, st.fileName)
                    if (!f.exists() || f.length() < 128L) {
                        writeWav(f, synthSamples(st))
                    }
                    val sid = sp.load(f.absolutePath, 1)
                    if (sid > 0) soundIds[st] = sid
                }
                soundPool = sp
            } catch (_: Throwable) {}
        }
    }

    fun tagSound(view: View, type: SoundType) {
        view.setTag(TAG_SOUND_TYPE, type)
    }

    fun play(ctx: Context? = null, type: SoundType = SoundType.TAP, force: Boolean = false, forcePreview: Boolean = false) {
        val c = ctx?.applicationContext ?: appCtx ?: return
        if (!initialized) init(c)
        val forced = force || forcePreview
        if (!forced && !AppPrefs.isTouchSoundEnabled(c)) return
        val now = SystemClock.uptimeMillis()
        if (!forced && now - lastPlayedMs < 58L) return
        lastPlayedMs = now
        val sp = soundPool ?: return
        val sid = soundIds[type] ?: soundIds[SoundType.TAP] ?: return
        if (sid !in loadedIds) return
        try {
            val v = type.volume
            sp.play(sid, v, v, 1, 0, 1.0f)
        } catch (_: Throwable) {}
    }

    fun play(type: SoundType) = play(null, type, false)
    fun playTap(ctx: Context? = null) = play(ctx, SoundType.TAP)
    fun playClick(ctx: Context? = null) = play(ctx, SoundType.TAP)
    fun playDrop(ctx: Context? = null) = play(ctx, SoundType.TAP)
    fun playRipple(ctx: Context? = null) = play(ctx, SoundType.TAP)
    fun playPop(ctx: Context? = null) = play(ctx, SoundType.SHEET_OPEN)
    fun playTick(ctx: Context? = null) = play(ctx, SoundType.TICK)
    fun playSpark(ctx: Context? = null) = play(ctx, SoundType.TAP)
    fun playSoft(ctx: Context? = null) = play(ctx, SoundType.CHIP)

    fun playForView(view: View) {
        val ctx = view.context ?: return
        val tagged = view.getTag(TAG_SOUND_TYPE) as? SoundType
        val chosen = tagged ?: classifyView(view)
        play(ctx, chosen, force = false)
    }

    private fun extractLabel(v: View): String {
        if (v is TextView) return v.text?.toString().orEmpty().trim()
        if (v is ViewGroup) {
            val sb = StringBuilder()
            val lim = minOf(v.childCount, 4)
            for (i in 0 until lim) {
                val ch = v.getChildAt(i)
                if (ch is TextView) {
                    val t = ch.text?.toString().orEmpty().trim()
                    if (t.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(t)
                    }
                }
            }
            return sb.toString()
        }
        return ""
    }

    private fun classifyView(v: View): SoundType {
        if (v is SquashToggleSwitch) return if (v.checked) SoundType.TOGGLE_OFF else SoundType.TOGGLE_ON
        if (v is LiquidHeartView) return SoundType.HEART
        if (v is CircularDownloadButton) return SoundType.DOWNLOAD
        if (v is HoldToConfirmButton) return SoundType.TAP
        if (v is SeekBar || v is EditText) return SoundType.TICK

        val label = extractLabel(v).lowercase(Locale.US)
        if (label.isBlank()) return SoundType.TAP

        return when {
            label.contains("delete") || label.contains("block") || label.contains("hide") ||
                label.contains("trash") || label.contains("unblock") -> SoundType.DELETE

            label.contains("download") || label.contains("qualit") || label.contains("batch") ||
                label.contains("paste") || label.contains("resume") || label.contains("mp3") ||
                label.contains("m4a") || label.contains("video hd") || label.contains("1080p") ||
                label.contains("720p") || label.contains("480p") || label.contains("360p") ||
                label.contains("144p") -> SoundType.DOWNLOAD

            label.contains("fav") || label.contains("like") || label.contains("watch later") ||
                (label.contains("save") && !label.contains("off")) -> SoundType.HEART

            label.contains("play all") || label == "play" || label == "pause" ||
                label.contains("play next") || label.contains("music mode") -> SoundType.PLAY_PAUSE

            label.contains("shuffle") || label.contains("repeat") || label.contains("sort") ||
                label.contains("newest") || label.contains("largest") || label.contains("a-z") ||
                label.contains("speed") || label.contains("slowed") || label.contains("1.0x") ||
                label.contains("1.25x") || label.contains("0.75x") || label.contains("0.85x") -> SoundType.SKIP

            label.contains("cancel") || label.contains("close") || label.contains("not now") ||
                label.contains("clear") || label.contains("remove") || label.endsWith("off") ||
                label.contains(": off") || label.contains("sound off") || label.contains("save off") -> SoundType.TOGGLE_OFF

            label.endsWith("on") || label.contains(": on") || label.contains("allow") ||
                label.contains("apply") || label.contains("autoplay") || label.contains("dolby") ||
                label.contains("connect") || label.contains("cast") || label.contains("pair") -> SoundType.TOGGLE_ON

            label.contains("settings") || label.contains("equalizer") || label == "eq" ||
                label.contains("folder") || label.contains("queue") || label.contains("share") ||
                label.contains("sleep") || label.contains("speaker") -> SoundType.SHEET_OPEN

            label.length <= 16 -> SoundType.CHIP
            else -> SoundType.TAP
        }
    }

    private fun synthSamples(type: SoundType): ShortArray {
        val sr = SAMPLE_RATE.toDouble()
        fun make(ms: Int, gen: (t: Double, dur: Double) -> Double): ShortArray {
            val n = ((SAMPLE_RATE * ms) / 1000).coerceAtLeast(64)
            val dur = n / sr
            val out = ShortArray(n)
            val atk = minOf(0.0022, dur * 0.14)
            val rel = minOf(0.006, dur * 0.28)
            for (i in 0 until n) {
                val t = i / sr
                var env = 1.0
                if (t < atk) env *= 0.5 * (1.0 - cos(PI * t / atk))
                if (t > dur - rel) env *= 0.5 * (1.0 - cos(PI * (dur - t) / rel))
                val sample = (gen(t, dur) * env).coerceIn(-0.95, 0.95)
                out[i] = (sample * 32767.0).toInt().toShort()
            }
            return out
        }

        return when (type) {
            // 1. Classic iPhone warm wood/glass keyboard "tock"
            SoundType.TAP -> make(24) { t, dur ->
                val f = 1120.0 - 680.0 * (t / dur)
                val body = sin(2.0 * PI * f * t) * exp(-t * 155.0)
                val click = sin(2.0 * PI * 2700.0 * t) * exp(-t * 680.0) * 0.30
                (body * 0.80 + click)
            }
            // 2. Silky bottom-tab warm pop
            SoundType.NAV_TAB -> make(38) { t, dur ->
                val f = 510.0 + 270.0 * (t / dur)
                val p1 = sin(2.0 * PI * f * t) * exp(-t * 82.0)
                val p2 = sin(2.0 * PI * (f * 2.0) * t) * exp(-t * 145.0) * 0.22
                (p1 + p2) * 0.78
            }
            // 3. Delicate crisp glass pebble tap for filter/category chips
            SoundType.CHIP -> make(26) { t, dur ->
                val f = 1360.0 - 380.0 * (t / dur)
                val p1 = sin(2.0 * PI * f * t) * exp(-t * 140.0)
                val p2 = sin(2.0 * PI * 2900.0 * t) * exp(-t * 420.0) * 0.18
                (p1 * 0.78 + p2)
            }
            // 4. iOS Switch ON — bright ascending micro-double-click
            SoundType.TOGGLE_ON -> make(36) { t, _ ->
                val c1 = sin(2.0 * PI * 860.0 * t) * exp(-t * 260.0) * 0.45
                val t2 = (t - 0.008).coerceAtLeast(0.0)
                val c2 = if (t >= 0.008) sin(2.0 * PI * (940.0 + 420.0 * (t2 / 0.028)) * t2) * exp(-t2 * 115.0) * 0.78 else 0.0
                c1 + c2
            }
            // 5. iOS Switch OFF — gentle descending soft click
            SoundType.TOGGLE_OFF -> make(34) { t, dur ->
                val f = 800.0 - 330.0 * (t / dur)
                val c1 = sin(2.0 * PI * f * t) * exp(-t * 125.0) * 0.76
                val click = sin(2.0 * PI * 1850.0 * t) * exp(-t * 520.0) * 0.20
                c1 + click
            }
            // 6. Velvety media Play/Pause pulse
            SoundType.PLAY_PAUSE -> make(44) { t, dur ->
                val f = 350.0 + 185.0 * (t / dur)
                val body = sin(2.0 * PI * f * t) * exp(-t * 72.0) * 0.82
                val warm = sin(2.0 * PI * (f * 2.0) * t) * exp(-t * 120.0) * 0.24
                body + warm
            }
            // 7. Precision Apple Watch crown / picker wheel tick
            SoundType.SKIP -> make(18) { t, dur ->
                val f = 1780.0 - 820.0 * (t / dur)
                sin(2.0 * PI * f * t) * exp(-t * 230.0) * 0.82
            }
            // 8. Crystal double-note musical sparkle for Like / Favorite
            SoundType.HEART -> make(72) { t, _ ->
                val n1 = sin(2.0 * PI * 880.0 * t) * exp(-t * 68.0) * 0.55
                val t2 = (t - 0.022).coerceAtLeast(0.0)
                val n2 = if (t >= 0.022) {
                    (sin(2.0 * PI * 1318.5 * t2) + 0.28 * sin(2.0 * PI * 2637.0 * t2)) * exp(-t2 * 56.0) * 0.58
                } else 0.0
                n1 + n2
            }
            // 9. Smooth liquid confirmation ping for Downloads
            SoundType.DOWNLOAD -> make(64) { t, _ ->
                val n1 = sin(2.0 * PI * 659.25 * t) * exp(-t * 75.0) * 0.52
                val t2 = (t - 0.018).coerceAtLeast(0.0)
                val n2 = if (t >= 0.018) {
                    (sin(2.0 * PI * 987.77 * t2) + 0.22 * sin(2.0 * PI * 1975.5 * t2)) * exp(-t2 * 60.0) * 0.62
                } else 0.0
                n1 + n2
            }
            // 10. Subtle low damped thud for Delete / Block / Hide
            SoundType.DELETE -> make(42) { t, dur ->
                val f = 260.0 - 140.0 * (t / dur)
                val sub = sin(2.0 * PI * f * t) * exp(-t * 88.0) * 0.85
                val tap = sin(2.0 * PI * 620.0 * t) * exp(-t * 320.0) * 0.18
                sub + tap
            }
            // 11. Soft airy bloom pop for Settings / Popups / Menus
            SoundType.SHEET_OPEN -> make(38) { t, dur ->
                val f = 450.0 + 260.0 * (t / dur)
                val b1 = sin(2.0 * PI * f * t) * exp(-t * 88.0) * 0.72
                val b2 = sin(2.0 * PI * (f * 1.5) * t) * exp(-t * 140.0) * 0.20
                b1 + b2
            }
            // 12. Ultra-quiet micro tick for sliders/inputs
            SoundType.TICK -> make(13) { t, _ ->
                sin(2.0 * PI * 1920.0 * t) * exp(-t * 310.0) * 0.65
            }
        }
    }

    private fun writeWav(file: File, samples: ShortArray) {
        val dataSize = samples.size * 2
        val totalSize = 36 + dataSize
        val hdr = ByteArray(44)
        fun putStr(off: Int, s: String) { for (i in s.indices) hdr[off + i] = s[i].code.toByte() }
        fun putInt(off: Int, v: Int) {
            hdr[off] = (v and 0xFF).toByte()
            hdr[off + 1] = ((v shr 8) and 0xFF).toByte()
            hdr[off + 2] = ((v shr 16) and 0xFF).toByte()
            hdr[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        fun putShort(off: Int, v: Int) {
            hdr[off] = (v and 0xFF).toByte()
            hdr[off + 1] = ((v shr 8) and 0xFF).toByte()
        }
        putStr(0, "RIFF"); putInt(4, totalSize); putStr(8, "WAVE")
        putStr(12, "fmt "); putInt(16, 16); putShort(20, 1); putShort(22, 1)
        putInt(24, SAMPLE_RATE); putInt(28, SAMPLE_RATE * 2); putShort(32, 2); putShort(34, 16)
        putStr(36, "data"); putInt(40, dataSize)

        val pcm = ByteArray(dataSize)
        var j = 0
        for (s in samples) {
            val v = s.toInt()
            pcm[j++] = (v and 0xFF).toByte()
            pcm[j++] = ((v shr 8) and 0xFF).toByte()
        }
        FileOutputStream(file).use { fos ->
            fos.write(hdr)
            fos.write(pcm)
        }
    }

    fun release() {
        try { soundPool?.release() } catch (_: Throwable) {}
        soundPool = null
        soundIds.clear()
        loadedIds.clear()
        initialized = false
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

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ovalRect = RectF()
    private val sweepMatrix = Matrix()
    private val glowMatrix = Matrix()

    private val rippleColors = intArrayOf(
        Color.parseColor("#60D5FF"),
        Color.parseColor("#9B7BFF"),
        Color.parseColor("#FF5C8A"),
        Color.parseColor("#38BDF8")
    )
    private val vortexShader = SweepGradient(
        0f, 0f,
        intArrayOf(
            Color.parseColor("#00FFFFFF"),
            Color.parseColor("#CC60D5FF"),
            Color.parseColor("#FF9B7BFF"),
            Color.parseColor("#FFFF5C8A"),
            Color.parseColor("#00FFFFFF")
        ),
        floatArrayOf(0f, 0.24f, 0.56f, 0.84f, 1f)
    )
    private val centerGlow = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Color.parseColor("#557C5CFF"), Color.parseColor("#2460D5FF"), Color.TRANSPARENT),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP
    )

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1350L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#F0080A14"))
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

        // 1. Soft breathing liquid glow center
        val pulse = 1f + 0.08f * sin(phase * 2.0 * PI).toFloat()
        val glowR = dpF(66f) * pulse
        glowMatrix.setScale(glowR, glowR)
        glowMatrix.postTranslate(cx, cy)
        centerGlow.setLocalMatrix(glowMatrix)
        glowPaint.shader = centerGlow
        canvas.drawCircle(cx, cy, glowR, glowPaint)

        // 2. 4 Expanding Liquid Touch-Ripple Waves radiating outward smoothly
        for (i in 0 until 4) {
            val p = (phase + i * 0.25f) % 1f
            val inv = 1f - p
            val ease = 1f - inv * inv
            val r = dpF(10f) + dpF(54f) * ease
            ringPaint.color = rippleColors[i]
            ringPaint.strokeWidth = dpF(2.8f) * inv + dpF(0.6f)
            ringPaint.alpha = (inv * inv * 225f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r, ringPaint)
        }

        // 3. Outer clockwise rotating glossy vortex ripple arc
        val rOut = dpF(32f)
        sweepMatrix.setRotate(phase * 360f)
        sweepMatrix.postTranslate(cx, cy)
        vortexShader.setLocalMatrix(sweepMatrix)
        arcPaint.shader = vortexShader
        arcPaint.strokeWidth = dpF(4.0f)
        ovalRect.set(cx - rOut, cy - rOut, cx + rOut, cy + rOut)
        canvas.drawArc(ovalRect, phase * 360f, 255f, false, arcPaint)

        // 4. Inner counter-rotating liquid ripple arc
        val rIn = dpF(19f)
        sweepMatrix.setRotate(-phase * 360f + 120f)
        sweepMatrix.postTranslate(cx, cy)
        vortexShader.setLocalMatrix(sweepMatrix)
        arcPaint.strokeWidth = dpF(3.0f)
        ovalRect.set(cx - rIn, cy - rIn, cx + rIn, cy + rIn)
        canvas.drawArc(ovalRect, -phase * 360f, 210f, false, arcPaint)

        // 5. Orbiting luminous water-droplet beads
        for (k in 0 until 3) {
            val ang = (phase * 2.0 * PI) + (k * (2.0 * PI / 3.0))
            val dx = cx + kotlin.math.cos(ang).toFloat() * rOut
            val dy = cy + sin(ang).toFloat() * rOut
            dotPaint.color = rippleColors[k]
            dotPaint.alpha = 235
            canvas.drawCircle(dx, dy, dpF(3.6f), dotPaint)
            dotPaint.color = Color.WHITE
            dotPaint.alpha = 210
            canvas.drawCircle(dx, dy, dpF(1.7f), dotPaint)
        }
    }
}
