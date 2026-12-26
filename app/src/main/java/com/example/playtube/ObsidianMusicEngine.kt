package com.example.playtube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Extracts harmonious dominant + vibrant colors from cover art (zero external libraries, <1ms)
object ObsidianArtPalette {
    private val bitmapCache = object : LruCache<String, Bitmap>(16) {}
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun extractColors(bmp: Bitmap?, isDark: Boolean): IntArray {
        val fallback = if (isDark) {
            intArrayOf(
                Color.parseColor("#101222"),
                Color.parseColor("#5B4BFF"),
                Color.parseColor("#FF3B6B"),
                Color.parseColor("#24B4FF")
            )
        } else {
            intArrayOf(
                Color.parseColor("#EEF2FC"),
                Color.parseColor("#7C88FF"),
                Color.parseColor("#FF7A9C"),
                Color.parseColor("#66CCFF")
            )
        }
        if (bmp == null || bmp.isRecycled || bmp.width < 4 || bmp.height < 4) return fallback

        return try {
            val small = Bitmap.createScaledBitmap(bmp, 12, 12, true)
            val hsv = FloatArray(3)
            var bestVibColor = fallback[1]
            var bestVibScore = -1f
            var secondColor = fallback[2]
            var secondScore = -1f
            var thirdColor = fallback[3]
            var thirdScore = -1f
            var sumR = 0L; var sumG = 0L; var sumB = 0L; var cnt = 0

            for (y in 0 until small.height) {
                for (x in 0 until small.width) {
                    val px = small.getPixel(x, y)
                    val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
                    sumR += r; sumG += g; sumB += b; cnt++
                    Color.RGBToHSV(r, g, b, hsv)
                    val sat = hsv[1]; val v = hsv[2]
                    if (v < 0.14f || v > 0.96f) continue
                    val score = sat * 1.6f + (1f - abs(v - 0.58f))
                    if (score > bestVibScore) {
                        bestVibScore = score
                        bestVibColor = px
                    }
                }
            }

            val bestHsv = FloatArray(3)
            Color.colorToHSV(bestVibColor, bestHsv)
            for (y in 0 until small.height) {
                for (x in 0 until small.width) {
                    val px = small.getPixel(x, y)
                    Color.colorToHSV(px, hsv)
                    val hueDiff = min(abs(hsv[0] - bestHsv[0]), 360f - abs(hsv[0] - bestHsv[0]))
                    val s2 = hsv[1] * 1.4f + (hueDiff / 180f)
                    if (hueDiff > 28f && hsv[2] > 0.2f && s2 > secondScore) {
                        secondScore = s2
                        secondColor = px
                    }
                    if (hueDiff > 75f && hsv[2] > 0.22f && s2 > thirdScore) {
                        thirdScore = s2
                        thirdColor = px
                    }
                }
            }
            if (small !== bmp) small.recycle()

            val avgColor = if (cnt > 0) Color.rgb((sumR / cnt).toInt(), (sumG / cnt).toInt(), (sumB / cnt).toInt()) else fallback[0]
            val baseBg = if (isDark) darken(avgColor, 0.16f) else lighten(avgColor, 0.86f)
            val orb1 = tuneOrb(bestVibColor, isDark, 0.72f)
            val orb2 = tuneOrb(secondColor, isDark, 0.65f)
            val orb3 = tuneOrb(thirdColor, isDark, 0.58f)
            intArrayOf(baseBg, orb1, orb2, orb3)
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun darken(c: Int, factor: Float): Int {
        return Color.rgb(
            (Color.red(c) * factor + 8f).toInt().coerceIn(8, 36),
            (Color.green(c) * factor + 9f).toInt().coerceIn(8, 36),
            (Color.blue(c) * factor + 16f).toInt().coerceIn(14, 48)
        )
    }

    private fun lighten(c: Int, mixWhite: Float): Int {
        val inv = 1f - mixWhite
        return Color.rgb(
            (Color.red(c) * inv + 246f * mixWhite).toInt().coerceIn(220, 250),
            (Color.green(c) * inv + 248f * mixWhite).toInt().coerceIn(222, 252),
            (Color.blue(c) * inv + 255f * mixWhite).toInt().coerceIn(228, 255)
        )
    }

    private fun tuneOrb(c: Int, isDark: Boolean, minVal: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[1] = hsv[1].coerceIn(if (isDark) 0.42f else 0.30f, 0.88f)
        hsv[2] = hsv[2].coerceIn(if (isDark) minVal else 0.72f, 0.94f)
        return Color.HSVToColor(hsv)
    }

    fun fetchHdUrlBitmap(url: String, onResult: (Bitmap?) -> Unit) {
        if (url.isBlank()) { onResult(null); return }
        val key = "hd_$url"
        bitmapCache.get(key)?.let { onResult(it); return }
        executor.execute {
            var conn: HttpURLConnection? = null
            var out: Bitmap? = null
            try {
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5500
                    readTimeout = 5500
                    instanceFollowRedirects = true
                }
                conn = c
                if (c.responseCode in 200..299) {
                    val raw = c.inputStream.use { BitmapFactory.decodeStream(it) }
                    if (raw != null) {
                        out = LocalArtLoader.cropLetterboxBars(raw)
                        bitmapCache.put(key, out)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
            mainHandler.post { onResult(out) }
        }
    }

    fun fetchUrlBitmap(url: String, onResult: (Bitmap?) -> Unit) {
        if (url.isBlank()) { onResult(null); return }
        bitmapCache.get(url)?.let { onResult(it); return }
        executor.execute {
            var conn: HttpURLConnection? = null
            var out: Bitmap? = null
            try {
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                }
                conn = c
                if (c.responseCode in 200..299) {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    out = c.inputStream.use { BitmapFactory.decodeStream(it, null, opts) }
                    if (out != null) bitmapCache.put(url, out)
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
            mainHandler.post { onResult(out) }
        }
    }
}

// Obsidian-style Animated Artwork-Tinted Liquid Mesh Background (zero-GC draw loop!)
class ObsidianMeshBackgroundView(ctx: Context) : View(ctx) {
    var isDarkTheme: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                targetColors = ObsidianArtPalette.extractColors(lastBitmap, value)
                rebuildShaders()
                invalidate()
            }
        }

    var isPlaying: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value && visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
            }
        }

    private var lastBitmap: Bitmap? = null
    private var currentColors = ObsidianArtPalette.extractColors(null, true)
    private var targetColors = currentColors.copyOf()
    private val orbShaders = arrayOfNulls<RadialGradient>(3)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private var lastFrameMs = 0L
    private var animPhase = 0f

    init {
        rebuildShaders()
    }

    fun getAccentColor(): Int = targetColors[1]

    fun getPaletteColors(): IntArray = intArrayOf(targetColors[1], targetColors[2], targetColors[3])

    fun updateFromBitmap(bmp: Bitmap?) {
        lastBitmap = bmp
        targetColors = ObsidianArtPalette.extractColors(bmp, isDarkTheme)
        postInvalidateOnAnimation()
    }

    private fun rebuildShaders() {
        val alpha1 = if (isDarkTheme) 128 else 86
        val alpha2 = if (isDarkTheme) 108 else 72
        val alpha3 = if (isDarkTheme) 96 else 64
        val alphas = intArrayOf(alpha1, alpha2, alpha3)
        for (i in 0 until 3) {
            val col = currentColors[i + 1]
            val r = Color.red(col); val g = Color.green(col); val b = Color.blue(col)
            orbShaders[i] = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(
                    Color.argb(alphas[i], r, g, b),
                    Color.argb(alphas[i] / 3, r, g, b),
                    Color.argb(0, r, g, b)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    private fun lerpColor(a: Int, b: Int, f: Float): Int {
        val inv = 1f - f
        return Color.rgb(
            (Color.red(a) * inv + Color.red(b) * f).toInt().coerceIn(0, 255),
            (Color.green(a) * inv + Color.green(b) * f).toInt().coerceIn(0, 255),
            (Color.blue(a) * inv + Color.blue(b) * f).toInt().coerceIn(0, 255)
        )
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs > 0L) ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.08f) else 0.016f
        lastFrameMs = now

        var colorTransitioning = false
        for (i in 0 until 4) {
            if (currentColors[i] != targetColors[i]) {
                val dr = abs(Color.red(currentColors[i]) - Color.red(targetColors[i]))
                val dg = abs(Color.green(currentColors[i]) - Color.green(targetColors[i]))
                val db = abs(Color.blue(currentColors[i]) - Color.blue(targetColors[i]))
                if (dr + dg + db <= 4) {
                    currentColors[i] = targetColors[i]
                } else {
                    currentColors[i] = lerpColor(currentColors[i], targetColors[i], (dt * 4.5f).coerceIn(0.05f, 0.35f))
                    colorTransitioning = true
                }
            }
        }
        if (colorTransitioning || orbShaders[0] == null) rebuildShaders()

        if (isPlaying) animPhase += dt * 0.42f

        // Base fill
        canvas.drawColor(currentColors[0])

        // 3 drifting liquid mesh orbs
        val rad0 = max(w, h) * 0.62f
        val rad1 = max(w, h) * 0.56f
        val rad2 = max(w, h) * 0.52f

        val cx0 = w * (0.24f + 0.18f * cos(animPhase * 1.0f))
        val cy0 = h * (0.22f + 0.14f * sin(animPhase * 0.85f))

        val cx1 = w * (0.78f + 0.16f * sin(animPhase * 0.9f + 1.4f))
        val cy1 = h * (0.48f + 0.16f * cos(animPhase * 0.72f + 0.8f))

        val cx2 = w * (0.36f + 0.22f * cos(animPhase * 0.65f + 2.6f))
        val cy2 = h * (0.82f + 0.12f * sin(animPhase * 1.05f + 2.1f))

        val coords = arrayOf(
            floatArrayOf(cx0, cy0, rad0),
            floatArrayOf(cx1, cy1, rad1),
            floatArrayOf(cx2, cy2, rad2)
        )
        for (i in 0 until 3) {
            val sh = orbShaders[i] ?: continue
            val c = coords[i]
            shaderMatrix.setScale(c[2], c[2])
            shaderMatrix.postTranslate(c[0], c[1])
            sh.setLocalMatrix(shaderMatrix)
            orbPaint.shader = sh
            canvas.drawCircle(c[0], c[1], c[2], orbPaint)
        }

        // Subtle readability vignette
        scrimPaint.color = if (isDarkTheme) Color.parseColor("#54080A14") else Color.parseColor("#38FFFFFF")
        canvas.drawRect(0f, 0f, w, h, scrimPaint)

        if ((isPlaying || colorTransitioning) && visibility == VISIBLE && isAttachedToWindow) {
            postInvalidateOnAnimation()
        }
    }
}

// Thumbnail-Reactive Flowing Gradient Squiggly SeekBar (matches One UI animated color-shifting progress line!)
class ObsidianSquigglySeekBar(ctx: Context) : View(ctx) {
    var onSeekCommitted: ((Long) -> Unit)? = null
    var onSeekPreview: ((Long) -> Unit)? = null

    var isDarkTheme: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                rebuildFlowShader()
                invalidate()
            }
        }
    var accentColor: Int = Color.parseColor("#FF4D6D")
        set(value) {
            field = value
            targetPalette[0] = value
            rebuildFlowShader()
            invalidate()
        }

    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    private var durationMs = 0L
    private var progressFrac = 0f
    private var isPlaying = false
    private var isDragging = false
    private var waveAmp = 0f
    private var wavePhase = 0f
    private var flowOffset = 0f
    private var lastFrameMs = 0L

    private val currentPalette = intArrayOf(
        Color.parseColor("#5B8CFF"),
        Color.parseColor("#B26BFF"),
        Color.parseColor("#FF5C8A")
    )
    private val targetPalette = currentPalette.copyOf()
    private var flowShader: LinearGradient? = null
    private var flowSpan = 360f
    private val flowMatrix = Matrix()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val waveGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
    }
    private val thumbHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wavePath = Path()
    private val thumbRect = RectF()

    fun setPaletteColors(colors: IntArray) {
        if (colors.size < 3) return
        targetPalette[0] = colors[0]
        targetPalette[1] = colors[1]
        targetPalette[2] = colors[2]
        accentColor = colors[0]
        if (visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
        else {
            currentPalette[0] = targetPalette[0]
            currentPalette[1] = targetPalette[1]
            currentPalette[2] = targetPalette[2]
            rebuildFlowShader()
            invalidate()
        }
    }

    private fun tuneForLine(c: Int, boostLight: Float = 0f): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        if (isDarkTheme) {
            hsv[1] = hsv[1].coerceIn(0.42f, 0.90f)
            hsv[2] = (hsv[2].coerceIn(0.84f, 0.98f) + boostLight).coerceIn(0f, 1f)
        } else {
            hsv[1] = hsv[1].coerceIn(0.55f, 0.94f)
            hsv[2] = (hsv[2].coerceIn(0.58f, 0.84f) + boostLight * 0.5f).coerceIn(0f, 0.92f)
        }
        return Color.HSVToColor(hsv)
    }

    private fun mixWhite(c: Int, amount: Float): Int {
        val inv = 1f - amount
        return Color.rgb(
            (Color.red(c) * inv + 255f * amount).toInt().coerceIn(0, 255),
            (Color.green(c) * inv + 255f * amount).toInt().coerceIn(0, 255),
            (Color.blue(c) * inv + 255f * amount).toInt().coerceIn(0, 255)
        )
    }

    private fun lerpColor(a: Int, b: Int, f: Float): Int {
        val inv = 1f - f
        return Color.rgb(
            (Color.red(a) * inv + Color.red(b) * f).toInt().coerceIn(0, 255),
            (Color.green(a) * inv + Color.green(b) * f).toInt().coerceIn(0, 255),
            (Color.blue(a) * inv + Color.blue(b) * f).toInt().coerceIn(0, 255)
        )
    }

    private fun rebuildFlowShader() {
        flowSpan = (width.toFloat() * 1.15f).coerceAtLeast(dpF(260f))
        val c0 = tuneForLine(currentPalette[0])
        val c1 = tuneForLine(currentPalette[1], 0.06f)
        val cGlow = if (isDarkTheme) mixWhite(c1, 0.48f) else mixWhite(c1, 0.18f)
        val c2 = tuneForLine(currentPalette[2])
        flowShader = LinearGradient(
            0f, 0f, flowSpan, 0f,
            intArrayOf(c0, c1, cGlow, c2, c0),
            floatArrayOf(0f, 0.28f, 0.52f, 0.78f, 1f),
            Shader.TileMode.REPEAT
        )
        wavePaint.shader = flowShader
        waveGlowPaint.shader = flowShader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildFlowShader()
    }

    fun updatePlayback(posMs: Long, durMs: Long, playing: Boolean) {
        durationMs = durMs.coerceAtLeast(0L)
        isPlaying = playing
        if (!isDragging) {
            progressFrac = if (durationMs > 0L) (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        }
        if (visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
        else invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = dpF(12f)
        val trackW = (width - pad * 2f).coerceAtLeast(1f)
        val frac = ((event.x - pad) / trackW).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                isDragging = true
                progressFrac = frac
                if (durationMs > 0L) onSeekPreview?.invoke((durationMs * frac).toLong())
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging) {
                    progressFrac = frac
                    if (durationMs > 0L) onSeekPreview?.invoke((durationMs * frac).toLong())
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    progressFrac = frac
                    if (durationMs > 0L) onSeekCommitted?.invoke((durationMs * frac).toLong())
                    parent?.requestDisallowInterceptTouchEvent(false)
                    postInvalidateOnAnimation()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs > 0L) ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.06f) else 0.016f
        lastFrameMs = now

        // Smoothly crossfade thumbnail colors when song changes
        var colorTransitioning = false
        for (i in 0 until 3) {
            if (currentPalette[i] != targetPalette[i]) {
                val dr = abs(Color.red(currentPalette[i]) - Color.red(targetPalette[i]))
                val dg = abs(Color.green(currentPalette[i]) - Color.green(targetPalette[i]))
                val db = abs(Color.blue(currentPalette[i]) - Color.blue(targetPalette[i]))
                if (dr + dg + db <= 4) {
                    currentPalette[i] = targetPalette[i]
                } else {
                    currentPalette[i] = lerpColor(currentPalette[i], targetPalette[i], (dt * 5.5f).coerceIn(0.06f, 0.38f))
                    colorTransitioning = true
                }
            }
        }
        if (flowShader == null || colorTransitioning) rebuildFlowShader()

        val targetAmp = if (isPlaying && !isDragging) dpF(2.8f) else 0f
        val diff = targetAmp - waveAmp
        if (abs(diff) < 0.08f) waveAmp = targetAmp else waveAmp += diff * (dt * 11f).coerceIn(0.08f, 0.45f)
        if (isPlaying || waveAmp > 0.1f) {
            wavePhase += dt * 5.0f
            flowOffset = (flowOffset + dt * dpF(66f)) % flowSpan
        }
        flowMatrix.setTranslate(flowOffset, 0f)
        flowShader?.setLocalMatrix(flowMatrix)

        val pad = dpF(12f)
        val startX = pad
        val endX = (w - pad).coerceAtLeast(startX + 1f)
        val cy = h / 2f
        val thumbX = startX + (endX - startX) * progressFrac

        // 1. Inactive right-side track
        trackPaint.strokeWidth = dpF(3.5f)
        trackPaint.color = if (isDarkTheme) Color.parseColor("#36FFFFFF") else Color.parseColor("#281A2238")
        canvas.drawLine(thumbX, cy, endX, cy, trackPaint)

        // 2. Active Flowing Thumbnail-Color Gradient Wave Line + Luminous Aura
        val activeLen = (thumbX - startX).coerceAtLeast(0f)
        if (activeLen > 1f) {
            wavePath.reset()
            val wavelength = dpF(20f)
            val step = dpF(2.8f)
            var x = startX
            var first = true
            while (x <= thumbX) {
                val distFromEnd = min(x - startX, thumbX - x)
                val taper = (distFromEnd / dpF(10f)).coerceIn(0f, 1f)
                val y = cy + sin(((x - startX) / wavelength) * (2f * PI.toFloat()) - wavePhase) * waveAmp * taper
                if (first) {
                    wavePath.moveTo(x, y)
                    first = false
                } else {
                    wavePath.lineTo(x, y)
                }
                x += step
            }
            wavePath.lineTo(thumbX, cy)

            waveGlowPaint.strokeWidth = dpF(8.6f)
            waveGlowPaint.alpha = if (isDarkTheme) 110 else 78
            canvas.drawPath(wavePath, waveGlowPaint)

            wavePaint.strokeWidth = dpF(3.8f)
            wavePaint.alpha = 255
            canvas.drawPath(wavePath, wavePaint)
        }

        // 3. Glowing Thumbnail-Matched Thumb
        val headBlend = ((sin(wavePhase * 0.45f) * 0.5f) + 0.5f).coerceIn(0f, 1f)
        val headColor = tuneForLine(lerpColor(currentPalette[0], currentPalette[1], headBlend))
        thumbHaloPaint.color = Color.argb(if (isDragging) 128 else 88, Color.red(headColor), Color.green(headColor), Color.blue(headColor))
        canvas.drawCircle(thumbX, cy, if (isDragging) dpF(14.5f) else dpF(10.5f), thumbHaloPaint)

        val pillW = if (isDragging) dpF(7.5f) else dpF(5.5f)
        val pillH = if (isDragging) dpF(20f) else dpF(15.5f)
        thumbPaint.color = if (isDarkTheme) Color.WHITE else Color.WHITE
        thumbRect.set(thumbX - pillW / 2f, cy - pillH / 2f, thumbX + pillW / 2f, cy + pillH / 2f)
        canvas.drawRoundRect(thumbRect, pillW, pillW, thumbPaint)
        thumbRimPaint.color = headColor
        canvas.drawRoundRect(thumbRect, pillW, pillW, thumbRimPaint)

        if ((isPlaying || colorTransitioning || abs(targetAmp - waveAmp) > 0.08f) && visibility == VISIBLE && isAttachedToWindow) {
            postInvalidateOnAnimation()
        }
    }
}

// Animated 3-bar mini equalizer shown on the currently playing track in Music Library
class MiniEqBarsView(ctx: Context) : View(ctx) {
    var active: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value && visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
                else invalidate()
            }
        }
    private val density = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val sec = SystemClock.uptimeMillis() / 1000f
        val barW = w / 5.2f
        val gap = (w - barW * 3f) / 4f
        val speeds = floatArrayOf(5.8f, 7.6f, 6.4f)
        val phases = floatArrayOf(0f, 1.7f, 3.1f)
        for (i in 0 until 3) {
            val amp = if (active) (0.28f + 0.72f * (sin((sec * speeds[i] + phases[i]).toDouble()) * 0.5 + 0.5).toFloat()) else 0.25f
            val bh = (h * amp).coerceAtLeast(3f * density)
            val l = gap + i * (barW + gap)
            rect.set(l, h - bh, l + barW, h)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint)
        }
        if (active && visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
    }
}

data class SyncedLyricLine(val timeMs: Long, val text: String)

data class LyricsResult(
    val synced: Boolean,
    val lines: List<SyncedLyricLine>,
    val source: String
)

// Free LrcLib Synced Lyrics Client (inspired by Obsidian's LrcLib.kt + LrcParser.kt)
object ObsidianLyricsClient {
    private val cache = HashMap<String, LyricsResult>()
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lrcRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]")

    private fun cleanQueryPart(raw: String): String {
        return raw
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("#\\S+"), " ")
            .replace(Regex("\\b(official|video|audio|lyrics|lyrical|song|songs|full|hd|4k|30 minutes|15 minutes|loop|slowed|reverb|status|new|2025|2026|2024|dj|remix)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[|\\-•·/]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun fetchLyrics(trackKey: String, title: String, artist: String, onDone: (LyricsResult?) -> Unit) {
        synchronized(cache) {
            cache[trackKey]?.let { onDone(it); return }
        }
        executor.execute {
            val cleanTitle = cleanQueryPart(title).take(48)
            val cleanArtist = cleanQueryPart(artist).let {
                if (it.equals("YouTube", true) || it.equals("Local Music", true) || it.equals("PlayTube", true)) "" else it.take(30)
            }
            val queries = listOfNotNull(
                if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else null,
                cleanTitle.takeIf { it.isNotBlank() },
                title.take(40).takeIf { it.isNotBlank() }
            ).distinct()

            var found: LyricsResult? = null
            for (q in queries) {
                found = searchLrcLib(q)
                if (found != null) break
            }
            if (found != null) {
                synchronized(cache) { cache[trackKey] = found }
            }
            mainHandler.post { onDone(found) }
        }
    }

    private fun searchLrcLib(query: String): LyricsResult? {
        var conn: HttpURLConnection? = null
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val c = (URL("https://lrclib.net/api/search?q=$enc").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6500
                readTimeout = 6500
                setRequestProperty("User-Agent", "PlayTube-Obsidian/3.5 (Android)")
                setRequestProperty("Accept", "application/json")
            }
            conn = c
            if (c.responseCode !in 200..299) return null
            val arr = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            var plainFallback: LyricsResult? = null
            for (i in 0 until min(arr.length(), 6)) {
                val obj = arr.optJSONObject(i) ?: continue
                val syncedRaw = obj.optString("syncedLyrics").trim()
                if (syncedRaw.isNotEmpty() && syncedRaw != "null") {
                    val parsed = parseLrc(syncedRaw)
                    if (parsed.size >= 3) return LyricsResult(true, parsed, "LrcLib Synced")
                }
                if (plainFallback == null) {
                    val plainRaw = obj.optString("plainLyrics").trim()
                    if (plainRaw.isNotEmpty() && plainRaw != "null") {
                        val lines = plainRaw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { SyncedLyricLine(-1L, it) }
                        if (lines.size >= 3) plainFallback = LyricsResult(false, lines, "LrcLib Plain")
                    }
                }
            }
            plainFallback
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseLrc(raw: String): List<SyncedLyricLine> {
        val out = mutableListOf<SyncedLyricLine>()
        for (line in raw.lines()) {
            val matches = lrcRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val text = lrcRegex.replace(line, "").trim()
            if (text.isBlank()) continue
            for (m in matches) {
                val minVal = m.groupValues[1].toLongOrNull() ?: 0L
                val secVal = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val msVal = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                out.add(SyncedLyricLine(minVal * 60_000L + secVal * 1000L + msVal, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }
}

// Obsidian-style Fluid Synced Lyrics Panel (Active-line glow, smooth auto-scroll, tap any line to seek!)
class ObsidianLyricsView(
    ctx: Context,
    private val onSeekMs: (Long) -> Unit
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val scrollView: ScrollView
    private val linesCol: LinearLayout
    private val statusBox: LinearLayout
    private val spinner: ProgressBar
    private val statusTv: TextView
    private val retryBtn: IconPillButton

    private val lineViews = mutableListOf<TextView>()
    private var currentResult: LyricsResult? = null
    private var activeIndex = -1
    private var loadedTrackKey = ""
    private var lastTitle = ""
    private var lastArtist = ""
    private var lastManualScrollMs = 0L

    init {
        scrollView = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_ALWAYS
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) {
                    lastManualScrollMs = SystemClock.uptimeMillis()
                }
                false
            }
        }
        linesCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(80))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        scrollView.addView(linesCol)

        statusBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        spinner = ProgressBar(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { bottomMargin = dp(10) }
        }
        statusTv = TextView(ctx).apply {
            text = "Searching synced lyrics..."
            textSize = 14f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        retryBtn = IconPillButton(ctx, "Retry Lyrics") {
            loadedTrackKey = ""
            loadForTrack(lastTitle + "_" + lastArtist, lastTitle, lastArtist, force = true)
        }.apply { visibility = View.GONE }

        statusBox.addView(spinner); statusBox.addView(statusTv); statusBox.addView(retryBtn)
        addView(scrollView); addView(statusBox)
        applyTheme()
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        statusTv.setTextColor(p.textSecondary)
        retryBtn.update(
            ExtraIcons.refresh(dp(14), p.chipSelText),
            "Retry Lyrics",
            p.chipSelText,
            GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
        )
        refreshLineColors()
    }

    fun loadForTrack(trackKey: String, title: String, artist: String, force: Boolean = false) {
        if (!force && trackKey == loadedTrackKey) return
        loadedTrackKey = trackKey
        lastTitle = title
        lastArtist = artist
        currentResult = null
        activeIndex = -1
        linesCol.removeAllViews()
        lineViews.clear()

        scrollView.visibility = View.GONE
        statusBox.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        retryBtn.visibility = View.GONE
        statusTv.text = "Searching synced lyrics..."

        ObsidianLyricsClient.fetchLyrics(trackKey, title, artist) { res ->
            if (loadedTrackKey != trackKey) return@fetchLyrics
            spinner.visibility = View.GONE
            if (res == null || res.lines.isEmpty()) {
                statusTv.text = "No lyrics found for this track yet."
                retryBtn.visibility = View.VISIBLE
                return@fetchLyrics
            }
            currentResult = res
            statusBox.visibility = View.GONE
            scrollView.visibility = View.VISIBLE
            buildLineViews(res)
        }
    }

    private fun buildLineViews(res: LyricsResult) {
        val p = AppTheme.of(context)
        linesCol.removeAllViews()
        lineViews.clear()

        linesCol.addView(TextView(context).apply {
            text = if (res.synced) "${res.source}  •  Tap any line to jump" else res.source
            textSize = 11f; setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            setPadding(dp(8), 0, dp(8), dp(14))
        })

        res.lines.forEach { entry ->
            val tv = TextView(context).apply {
                text = entry.text
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setLineSpacing(dp(4).toFloat(), 1.12f)
                setPadding(dp(10), dp(9), dp(10), dp(9))
                pivotX = 0f
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                }
                if (res.synced && entry.timeMs >= 0L) {
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        lastManualScrollMs = 0L
                        onSeekMs(entry.timeMs)
                    }
                }
            }
            lineViews.add(tv)
            linesCol.addView(tv)
        }
        refreshLineColors()
    }

    private fun refreshLineColors() {
        val p = AppTheme.of(context)
        val res = currentResult ?: return
        val activeBg = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (p.isDark) Color.parseColor("#24FFFFFF") else Color.parseColor("#186366F1"))
        }
        lineViews.forEachIndexed { idx, tv ->
            val isAct = res.synced && idx == activeIndex
            tv.setTextColor(
                when {
                    !res.synced -> p.textPrimary
                    isAct -> if (p.isDark) Color.WHITE else Color.parseColor("#11162B")
                    idx < activeIndex -> if (p.isDark) Color.parseColor("#5CFFFFFF") else Color.parseColor("#661A2238")
                    else -> if (p.isDark) Color.parseColor("#88FFFFFF") else Color.parseColor("#881A2238")
                }
            )
            tv.background = if (isAct) activeBg else null
            val targetScale = if (isAct) 1.04f else 0.96f
            if (abs(tv.scaleX - targetScale) > 0.01f) {
                tv.animate().scaleX(targetScale).scaleY(targetScale).setDuration(220L).start()
            }
        }
    }

    fun updatePosition(posMs: Long) {
        val res = currentResult ?: return
        if (!res.synced || res.lines.isEmpty()) return
        var idx = -1
        for (i in res.lines.indices) {
            if (res.lines[i].timeMs <= posMs + 180L) idx = i else break
        }
        if (idx == activeIndex) return
        activeIndex = idx
        refreshLineColors()
        if (idx in lineViews.indices && (SystemClock.uptimeMillis() - lastManualScrollMs > 3000L)) {
            val targetView = lineViews[idx]
            val targetY = (targetView.top - (scrollView.height / 3)).coerceAtLeast(0)
            scrollView.smoothScrollTo(0, targetY)
        }
    }
}


// Obsidian-Inspired Pencil-Sketch Artwork Transition View (draws Sobel pencil contours then blooms into full HD cover!)
class SketchArtworkView(ctx: Context) : View(ctx) {
    var isDarkTheme: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val sketchExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = ctx.resources.displayMetrics.density

    private var currentKey: String = ""
    private var prevBmp: Bitmap? = null
    private var targetBmp: Bitmap? = null
    private var sketchBmp: Bitmap? = null
    private var animStartMs: Long = 0L
    private var animating: Boolean = false
    private val animDurationMs = 1120f

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sketchPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.2f * density
    }
    private val hatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
    }
    private val drawRect = RectF()
    private val clipPath = Path()
    private val srcRect = android.graphics.Rect()
    private val placeholderNote = UiIcons.musicNote((64f * density).toInt(), Color.parseColor("#88FFFFFF"))

    fun setArtwork(key: String, bmp: Bitmap?, animate: Boolean = true) {
        if (key == currentKey && bmp === targetBmp) return
        val shouldAnimate = animate && targetBmp != null && bmp != null && key != currentKey
        val old = targetBmp
        currentKey = key

        if (bmp == null) {
            prevBmp = null
            targetBmp = null
            sketchBmp = null
            animating = false
            invalidate()
            return
        }

        if (!shouldAnimate) {
            prevBmp = null
            targetBmp = bmp
            sketchBmp = null
            animating = false
            invalidate()
            return
        }

        val darkCopy = isDarkTheme
        sketchExecutor.execute {
            val contour = buildPencilSketchBitmap(bmp, darkCopy)
            mainHandler.post {
                if (currentKey != key) return@post
                prevBmp = old
                targetBmp = bmp
                sketchBmp = contour
                animStartMs = SystemClock.uptimeMillis()
                animating = true
                postInvalidateOnAnimation()
            }
        }
    }

    // Fast Sobel edge detector producing crisp graphite-pencil or luminous silver-chalk sketch contours
    private fun buildPencilSketchBitmap(src: Bitmap, darkPaper: Boolean): Bitmap? {
        return try {
            val sz = 144
            val small = Bitmap.createScaledBitmap(src, sz, sz, true)
            val pixels = IntArray(sz * sz)
            small.getPixels(pixels, 0, sz, 0, 0, sz, sz)
            if (small !== src) small.recycle()

            val lum = IntArray(sz * sz)
            for (i in pixels.indices) {
                val c = pixels[i]
                lum[i] = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
            }

            val out = IntArray(sz * sz)
            val bgR = if (darkPaper) 16 else 244
            val bgG = if (darkPaper) 18 else 242
            val bgB = if (darkPaper) 28 else 238
            val inkR = if (darkPaper) 236 else 26
            val inkG = if (darkPaper) 242 else 28
            val inkB = if (darkPaper) 255 else 38

            for (y in 1 until sz - 1) {
                val row = y * sz
                for (x in 1 until sz - 1) {
                    val tl = lum[row - sz + x - 1]
                    val tc = lum[row - sz + x]
                    val tr = lum[row - sz + x + 1]
                    val ml = lum[row + x - 1]
                    val mr = lum[row + x + 1]
                    val bl = lum[row + sz + x - 1]
                    val bc = lum[row + sz + x]
                    val br = lum[row + sz + x + 1]

                    val gx = -tl + tr - 2 * ml + 2 * mr - bl + br
                    val gy = -tl - 2 * tc - tr + bl + 2 * bc + br
                    val mag = ((abs(gx) + abs(gy)) * 1.45f).toInt().coerceIn(0, 255)
                    val strength = if (mag < 26) 0f else ((mag - 26) / 185f).coerceIn(0f, 1f)

                    val r = (bgR + (inkR - bgR) * strength).toInt().coerceIn(0, 255)
                    val g = (bgG + (inkG - bgG) * strength).toInt().coerceIn(0, 255)
                    val b = (bgB + (inkB - bgB) * strength).toInt().coerceIn(0, 255)
                    out[row + x] = Color.rgb(r, g, b)
                }
            }
            val result = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
            result.setPixels(out, 0, sz, 0, 0, sz, sz)
            result
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawSmartFitted(canvas: Canvas, bmp: Bitmap, alpha: Int, paint: Paint) {
        val vw = width.toFloat(); val vh = height.toFloat()
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || vw <= 0f || vh <= 0f) return
        paint.alpha = alpha.coerceIn(0, 255)

        val aspect = bw / bh
        if (aspect > 1.32f) {
            // Wide poster: soft dark canvas + fit-center so Gujarati text never gets cropped
            val fitH = vw / aspect
            val top = (vh - fitH) / 2f
            drawRect.set(0f, top, vw, top + fitH)
            canvas.drawBitmap(bmp, null, drawRect, paint)
        } else {
            // Square/portrait: center-crop cleanly
            val scale = max(vw / bw, vh / bh)
            val cropW = (vw / scale).toInt().coerceIn(1, bmp.width)
            val cropH = (vh / scale).toInt().coerceIn(1, bmp.height)
            val left = (bmp.width - cropW) / 2
            val top = (bmp.height - cropH) / 2
            srcRect.set(left, top, left + cropW, top + cropH)
            drawRect.set(0f, 0f, vw, vh)
            canvas.drawBitmap(bmp, srcRect, drawRect, paint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawColor(if (isDarkTheme) Color.parseColor("#141724") else Color.parseColor("#EFECE6"))
        val cur = targetBmp
        if (cur == null || cur.isRecycled) {
            val s = (64f * density).toInt()
            placeholderNote.setBounds((width - s) / 2, (height - s) / 2, (width + s) / 2, (height + s) / 2)
            placeholderNote.draw(canvas)
            return
        }

        if (!animating || sketchBmp == null) {
            drawSmartFitted(canvas, cur, 255, bmpPaint)
            return
        }

        val t = ((SystemClock.uptimeMillis() - animStartMs) / animDurationMs).coerceIn(0f, 1f)
        val sk = sketchBmp!!

        // Stage 1 (0.0 -> 0.34): Old artwork fades cleanly into paper
        val old = prevBmp
        if (old != null && !old.isRecycled && t < 0.38f) {
            val oldAlpha = ((1f - (t / 0.38f)) * 255f).toInt()
            drawSmartFitted(canvas, old, oldAlpha, bmpPaint)
        }

        // Stage 2 (0.08 -> 0.78): Diagonal pencil-sketch sweep draws the new album contours!
        val drawFrac = ((t - 0.06f) / 0.62f).coerceIn(0f, 1f)
        val easeDraw = 1f - (1f - drawFrac) * (1f - drawFrac)
        val diagLimit = (w + h) * easeDraw

        canvas.save()
        clipPath.reset()
        clipPath.moveTo(0f, 0f)
        clipPath.lineTo(diagLimit, 0f)
        clipPath.lineTo(0f, diagLimit)
        clipPath.close()
        canvas.clipPath(clipPath)

        val skAlpha = if (t < 0.72f) 255 else (((1f - (t - 0.72f) / 0.28f) * 255f).toInt().coerceIn(0, 255))
        drawSmartFitted(canvas, sk, skAlpha, sketchPaint)

        // Subtle hand-drawn pencil hatching strokes along the drawing edge
        if (t < 0.74f) {
            hatchPaint.color = if (isDarkTheme) Color.argb(58, 220, 236, 255) else Color.argb(46, 36, 40, 56)
            val step = 14f * density
            var d = (diagLimit - 42f * density).coerceAtLeast(0f)
            while (d < diagLimit) {
                canvas.drawLine(d, 0f, 0f, d, hatchPaint)
                d += step
            }
        }
        canvas.restore()

        // Luminous pencil-tip stroke sweeping diagonally across the canvas
        if (drawFrac > 0.02f && drawFrac < 0.98f) {
            sweepPaint.color = if (isDarkTheme) Color.argb(175, 225, 240, 255) else Color.argb(145, 70, 90, 140)
            canvas.drawLine(diagLimit.coerceAtMost(w), (diagLimit - w).coerceAtLeast(0f), (diagLimit - h).coerceAtLeast(0f), diagLimit.coerceAtMost(h), sweepPaint)
        }

        // Stage 3 (0.62 -> 1.0): Full vivid cover artwork blooms out of the pencil sketch!
        if (t > 0.60f) {
            val colorFrac = ((t - 0.60f) / 0.40f).coerceIn(0f, 1f)
            val smoothColor = colorFrac * colorFrac * (3f - 2f * colorFrac)
            drawSmartFitted(canvas, cur, (smoothColor * 255f).toInt(), bmpPaint)
        }

        if (t < 1f) {
            postInvalidateOnAnimation()
        } else {
            animating = false
            prevBmp = null
            invalidate()
        }
    }
}
