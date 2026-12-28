package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import java.net.URLEncoder
import android.view.ViewOutlineProvider
import android.util.LruCache
import android.graphics.Outline
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

// 1. True Matte Neumorphism Surface Engine (Day #E8EEF5 & Night #1D222C — zero harsh borders!)
object NeumorphStyle {
    fun bgColor(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#191D28") else Color.parseColor("#EDF1F7")

    fun cardColor(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#202634") else Color.parseColor("#F3F6FB")

    fun accentColor(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#8B92FF") else Color.parseColor("#5B63F6")

    fun accentTintBg(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#272F4D") else Color.parseColor("#E6EBFF")

    fun raised(radiusPx: Float, isDark: Boolean, customFill: Int? = null): Drawable {
        val base = customFill ?: cardColor(isDark)
        val lightRim = if (isDark) Color.parseColor("#2D3548") else Color.parseColor("#FFFFFFFF")
        val darkRim = if (isDark) Color.parseColor("#0F131B") else Color.parseColor("#CFD8E6")
        val subtleEdge = if (isDark) Color.parseColor("#18FFFFFF") else Color.parseColor("#88FFFFFF")

        val shadow = GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(darkRim)
        }
        val highlight = GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(lightRim)
        }
        val topTone = blend(base, lightRim, if (isDark) 0.10f else 0.36f)
        val botTone = blend(base, darkRim, if (isDark) 0.12f else 0.10f)
        val face = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(topTone, base, botTone)
        ).apply {
            cornerRadius = (radiusPx - 1.5f).coerceAtLeast(0f)
            setStroke(1, subtleEdge)
        }

        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val hi = (1.6f * d).toInt().coerceIn(2, 6)
        val in2 = (1.1f * d).toInt().coerceIn(2, 4)
        return LayerDrawable(arrayOf(shadow, highlight, face)).apply {
            setLayerInset(0, hi, hi, 0, 0)
            setLayerInset(1, 0, 0, hi, hi)
            setLayerInset(2, in2, in2, in2, in2)
        }
    }

    fun chipSelected(radiusPx: Float, isDark: Boolean): Drawable {
        val base = accentTintBg(isDark)
        val lightRim = if (isDark) Color.parseColor("#353F66") else Color.parseColor("#FFFFFFFF")
        val darkRim = if (isDark) Color.parseColor("#111626") else Color.parseColor("#C7D1E8")
        val accentEdge = if (isDark) Color.parseColor("#668B92FF") else Color.parseColor("#555B63F6")

        val shadow = GradientDrawable().apply { cornerRadius = radiusPx; setColor(darkRim) }
        val highlight = GradientDrawable().apply { cornerRadius = radiusPx; setColor(lightRim) }
        val face = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(blend(base, lightRim, 0.25f), base)
        ).apply {
            cornerRadius = (radiusPx - 1.5f).coerceAtLeast(0f)
            setStroke(2, accentEdge)
        }
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val hi = (1.4f * d).toInt().coerceIn(2, 5)
        val in2 = (1.0f * d).toInt().coerceIn(2, 4)
        return LayerDrawable(arrayOf(shadow, highlight, face)).apply {
            setLayerInset(0, hi, hi, 0, 0)
            setLayerInset(1, 0, 0, hi, hi)
            setLayerInset(2, in2, in2, in2, in2)
        }
    }

    fun inset(radiusPx: Float, isDark: Boolean): Drawable {
        val well = if (isDark) Color.parseColor("#151923") else Color.parseColor("#E3E9F3")
        val topShade = if (isDark) Color.parseColor("#0D1017") else Color.parseColor("#C8D2E2")
        val botLight = if (isDark) Color.parseColor("#2A3244") else Color.parseColor("#FFFFFFFF")

        val outerDark = GradientDrawable().apply { cornerRadius = radiusPx; setColor(topShade) }
        val outerLight = GradientDrawable().apply { cornerRadius = radiusPx; setColor(botLight) }
        val inner = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(blend(well, topShade, 0.24f), well, blend(well, botLight, 0.20f))
        ).apply {
            cornerRadius = (radiusPx - 1.5f).coerceAtLeast(0f)
        }
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val hi = (1.3f * d).toInt().coerceIn(2, 5)
        val in2 = (1.0f * d).toInt().coerceIn(2, 4)
        return LayerDrawable(arrayOf(outerDark, outerLight, inner)).apply {
            setLayerInset(0, 0, 0, hi, hi)
            setLayerInset(1, hi, hi, 0, 0)
            setLayerInset(2, in2, in2, in2, in2)
        }
    }

    fun oval(isDark: Boolean, customFill: Int? = null): Drawable {
        val base = customFill ?: cardColor(isDark)
        val lightRim = if (isDark) Color.parseColor("#2E374A") else Color.parseColor("#FFFFFFFF")
        val darkRim = if (isDark) Color.parseColor("#0E121A") else Color.parseColor("#CDD7E6")

        val shadow = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(darkRim) }
        val highlight = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(lightRim) }
        val face = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(blend(base, lightRim, if (isDark) 0.14f else 0.35f), base, blend(base, darkRim, 0.10f))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(1, if (isDark) Color.parseColor("#1AFFFFFF") else Color.parseColor("#99FFFFFF"))
        }
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val hi = (1.5f * d).toInt().coerceIn(2, 5)
        val in2 = (1.0f * d).toInt().coerceIn(2, 4)
        return LayerDrawable(arrayOf(shadow, highlight, face)).apply {
            setLayerInset(0, hi, hi, 0, 0)
            setLayerInset(1, 0, 0, hi, hi)
            setLayerInset(2, in2, in2, in2, in2)
        }
    }

    // Signature Mockup Play/Pause Large Matte Circle with Soft Lavender-Indigo Halo Ring!
    fun accentRingOval(isDark: Boolean): Drawable {
        val base = if (isDark) Color.parseColor("#23293B") else Color.parseColor("#F1F4FB")
        val lightRim = if (isDark) Color.parseColor("#353F5C") else Color.parseColor("#FFFFFFFF")
        val darkRim = if (isDark) Color.parseColor("#0E121D") else Color.parseColor("#C7D2E6")
        val haloCol = if (isDark) Color.parseColor("#558B92FF") else Color.parseColor("#447882FF")

        val shadow = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(darkRim) }
        val highlight = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(lightRim) }
        val ring = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                if (isDark) Color.parseColor("#2C3450") else Color.parseColor("#FAFBFD"),
                base,
                if (isDark) Color.parseColor("#1D2234") else Color.parseColor("#E5EBF7")
            )
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(
                (2.2f * android.content.res.Resources.getSystem().displayMetrics.density).toInt().coerceAtLeast(3),
                haloCol
            )
        }
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val hi = (2.2f * d).toInt().coerceIn(3, 7)
        val in2 = (1.5f * d).toInt().coerceIn(2, 5)
        return LayerDrawable(arrayOf(shadow, highlight, ring)).apply {
            setLayerInset(0, hi, hi, 0, 0)
            setLayerInset(1, 0, 0, hi, hi)
            setLayerInset(2, in2, in2, in2, in2)
        }
    }

    fun makePopupHandle(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density
        val isDark = AppTheme.of(ctx).isDark
        return View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = 3f * d
                setColor(if (isDark) Color.parseColor("#3D465C") else Color.parseColor("#C6D0E0"))
            }
            layoutParams = LinearLayout.LayoutParams((40f * d).toInt(), (4.5f * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (12f * d).toInt()
            }
        }
    }

    fun applyPopupBlur(ctx: Context, window: Window?, bottomSheet: Boolean = false) {
        window ?: return
        try {
            val isDark = AppTheme.of(ctx).isDark
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(if (isDark) 0.48f else 0.26f)
            if (bottomSheet) {
                window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                val wPx = (ctx.resources.displayMetrics.widthPixels - AppTheme.dp(ctx, 18)).coerceAtLeast(AppTheme.dp(ctx, 280))
                window.setLayout(wPx, ViewGroup.LayoutParams.WRAP_CONTENT)
                window.attributes = window.attributes.apply {
                    y = AppTheme.dp(ctx, 12)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = AppTheme.dp(ctx, 14)
                }
                try {
                    window.setBackgroundBlurRadius(AppTheme.dp(ctx, 12))
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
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
}

// 2. GPU-Friendly Lightweight Rubber-Band Overscroll (translationY only — zero layout/GPU jank!)
object RubberBandPhysics {
    private val pausedViews = java.util.WeakHashMap<View, Boolean>()

    fun setPaused(v: View, paused: Boolean) {
        if (paused) {
            pausedViews[v] = true
            v.animate().cancel()
            if (v.translationY != 0f) v.translationY = 0f
        } else {
            pausedViews.remove(v)
        }
    }

    fun attach(scrollable: View) {
        val d = scrollable.resources.displayMetrics.density
        val maxPull = 34f * d
        var lastY = 0f
        var pulling = false

        scrollable.overScrollMode = View.OVER_SCROLL_NEVER
        scrollable.setOnTouchListener { v, ev ->
            if (pausedViews[v] == true) {
                pulling = false
                return@setOnTouchListener false
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastY = ev.rawY
                    pulling = false
                    if (abs(v.translationY) > 0.5f) {
                        v.animate().cancel()
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - lastY
                    lastY = ev.rawY
                    val atTop = !v.canScrollVertically(-1)
                    val atBottom = !v.canScrollVertically(1)
                    if ((atTop && dy > 0f && v.translationY >= 0f) || (atBottom && dy < 0f && v.translationY <= 0f)) {
                        pulling = true
                        val cur = v.translationY
                        val resist = (1f - (abs(cur) / (maxPull * 1.45f))).coerceIn(0.14f, 0.45f)
                        v.translationY = (cur + dy * resist).coerceIn(-maxPull, maxPull)
                        return@setOnTouchListener true
                    } else if (pulling && abs(v.translationY) > 0.5f) {
                        val next = v.translationY + dy * 0.65f
                        if ((v.translationY > 0f && next <= 0f) || (v.translationY < 0f && next >= 0f)) {
                            v.translationY = 0f
                            pulling = false
                        } else {
                            v.translationY = next.coerceIn(-maxPull, maxPull)
                            return@setOnTouchListener true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (abs(v.translationY) > 0.5f) {
                        v.animate()
                            .translationY(0f)
                            .setDuration(250L)
                            .setInterpolator(OvershootInterpolator(0.85f))
                            .start()
                    }
                    pulling = false
                }
            }
            false
        }
    }
}

// 3. Instant 0ms Native Matte Video Controls Overlay (With Cast, Active CC, ±10s, Visual Feedback & Seekbar Frame Preview!)
class NativeVideoControlsOverlay(
    ctx: Context,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrev: () -> Unit,
    private val onSeekMs: (Long) -> Unit,
    private val onSeekDeltaSec: (Int) -> Unit,
    private val onToggleCaptions: () -> Unit,
    private val onOpenAudioOutput: () -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onToggleFullscreen: () -> Unit,
    private val onOpenCast: () -> Unit = {}
) : FrameLayout(ctx) {

    private data class StoryboardLevel(
        val baseUrl: String,
        val levelIdx: Int,
        val frameW: Int,
        val frameH: Int,
        val count: Int,
        val cols: Int,
        val rows: Int,
        val intervalMs: Long,
        val nameTpl: String,
        val sigh: String
    )

    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val handler = Handler(Looper.getMainLooper())
    private val previewExec = Executors.newFixedThreadPool(2)
    private val previewCache = object : LruCache<String, Bitmap>(8) {}

    private val controlsLayer: FrameLayout
    private val btnCast: ImageView
    private val btnCc: ImageView
    private val btnAudio: ImageView
    private val btnSettings: ImageView
    private val btnPrev: ImageView
    private val btnRew10: TextView
    private val btnPlayPause: ImageView
    private val btnFwd10: TextView
    private val btnNext: ImageView
    private val btnFull: ImageView
    private val timeTv: TextView
    private val seekBar: PremiumThickSlider
    private val seekFeedbackPill: TextView
    private val miniProgressTrack: FrameLayout
    private val miniProgressFill: View

    // Seekbar Floating Thumbnail Preview Popup
    private val previewCard: FrameLayout
    private val previewImg: ImageView
    private val previewTimeTv: TextView

    private var controlsVisible = false
    private var isPlayingNow = false
    private var captionsActive = false
    private var curPosMs = 0L
    private var curDurMs = 0L
    private var userScrubbing = false
    private var pendingSeekMs = -1L
    private var currentVideoId = ""
    @Volatile private var storyboardLevel: StoryboardLevel? = null
    @Volatile private var lastRequestedPreviewKey = ""

    private var lastTapMs = 0L
    private var lastTapX = 0f
    private var pendingSingleTap: Runnable? = null

    private val autoHideRunnable = Runnable {
        if (isPlayingNow && !userScrubbing) setControlsVisible(false)
    }

    private val scrubReleaseRunnable = Runnable {
        finishScrubbing(commit = true)
    }

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        clipToPadding = false

        controlsLayer = FrameLayout(ctx).apply {
            clipChildren = false
            clipToPadding = false
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#8A111520"),
                    Color.parseColor("#44111520"),
                    Color.parseColor("#A8111520")
                )
            )
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Top-right clean matte controls: Cast | CC | Audio Output | Quality/Speed
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(10), dp(8), dp(10), dp(4))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        fun makeTopBtnBg(active: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (active) Color.parseColor("#DD5B63F6") else Color.parseColor("#99202634"))
            setStroke(dp(1), Color.parseColor(if (active) "#AAFFFFFF" else "#2AFFFFFF"))
        }
        fun makeMatteOverlayBtn(size: Int, onClick: (ImageView) -> Unit) = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = makeTopBtnBg(false)
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                resetAutoHide()
                onClick(this)
            }
        }
        btnCast = makeMatteOverlayBtn(34) {
            IconMicroAnim.softPop(it)
            showActionFeedback("Cast to TV")
            onOpenCast()
        }
        btnCc = makeMatteOverlayBtn(34) {
            IconMicroAnim.softPop(it)
            onToggleCaptions()
        }
        btnAudio = makeMatteOverlayBtn(34) {
            IconMicroAnim.softPop(it)
            showActionFeedback("Audio Output")
            onOpenAudioOutput()
        }
        btnSettings = makeMatteOverlayBtn(34) {
            IconMicroAnim.gearTurn(it)
            onOpenSettings()
        }
        btnCast.setImageDrawable(TvCastManager.castIcon(dp(17), Color.WHITE))
        btnCc.setImageDrawable(UiIcons.captions(dp(18), Color.WHITE))
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(17), Color.WHITE))
        btnSettings.setImageDrawable(AppIcons.settings(dp(17), Color.WHITE))
        topRow.addView(btnCast); topRow.addView(btnCc); topRow.addView(btnAudio); topRow.addView(btnSettings)
        controlsLayer.addView(topRow)

        // Center Row: Prev | -10s | Play/Pause | +10s | Next
        val centerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        fun makeCircleBg(alphaHex: String = "#991F2533", strokeHex: String = "#26FFFFFF") = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(alphaHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
        btnPrev = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipPrev(dp(20), Color.WHITE))
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, false)
                resetAutoHide()
                showActionFeedback("⏮ Previous")
                onPrev()
            }
        }
        btnRew10 = TextView(ctx).apply {
            text = "-10"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(14) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, false)
                resetAutoHide()
                onSeekDeltaSec(-10)
                showSeekPill("« -10s", false)
            }
        }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(28)))
            background = makeCircleBg("#D8232A3A", "#44FFFFFF")
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.playPausePop(this)
                val willPlay = !isPlayingNow
                isPlayingNow = willPlay
                setImageDrawable(if (willPlay) AppIcons.pause(dp(28)) else AppIcons.play(dp(28)))
                showActionFeedback(if (willPlay) "▶ Playing" else "❚❚ Paused")
                resetAutoHide()
                onPlayPause()
            }
        }
        btnFwd10 = TextView(ctx).apply {
            text = "+10"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(14) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, true)
                resetAutoHide()
                onSeekDeltaSec(10)
                showSeekPill("+10s »", true)
            }
        }
        btnNext = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipNext(dp(20), Color.WHITE))
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(10) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, true)
                resetAutoHide()
                showActionFeedback("Next ⏭")
                onNext()
            }
        }
        centerRow.addView(btnPrev)
        centerRow.addView(btnRew10)
        centerRow.addView(btnPlayPause)
        centerRow.addView(btnFwd10)
        centerRow.addView(btnNext)
        controlsLayer.addView(centerRow)

        // Bottom Bar: Time + Instant Matte SeekBar + Fullscreen
        val bottomCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(10), dp(2), dp(10), dp(6))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        }
        val metaRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        timeTv = TextView(ctx).apply {
            text = "0:00 / 0:00"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(9).toFloat()
                setColor(Color.parseColor("#88161B26"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnFull = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.fullscreen(dp(18), Color.WHITE))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#881F2533"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(32))
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.softPop(this)
                resetAutoHide()
                onToggleFullscreen()
            }
        }
        metaRow.addView(timeTv); metaRow.addView(spacer); metaRow.addView(btnFull)

        seekBar = PremiumThickSlider(ctx, centerZero = false).apply {
            isDarkTheme = true
            maxValue = 1000
            progress = 0
            valueFormatter = { v ->
                val ms = if (curDurMs > 0L) (curDurMs * v) / 1000L else 0L
                formatTime(ms)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28))
            onValueChanged = { prog, fromUser ->
                if (fromUser && curDurMs > 0L) {
                    userScrubbing = true
                    handler.removeCallbacks(autoHideRunnable)
                    handler.removeCallbacks(scrubReleaseRunnable)
                    val targetMs = (curDurMs * prog) / 1000L
                    pendingSeekMs = targetMs
                    curPosMs = targetMs
                    timeTv.text = "${formatTime(targetMs)} / ${formatTime(curDurMs)}"
                    updateSeekPreview(prog, targetMs)
                    handler.postDelayed(scrubReleaseRunnable, 420L)
                }
            }
        }
        seekBar.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(autoHideRunnable)
                    handler.removeCallbacks(scrubReleaseRunnable)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(scrubReleaseRunnable)
                    if (userScrubbing || pendingSeekMs >= 0L) {
                        finishScrubbing(commit = true)
                    }
                }
            }
            false
        }
        bottomCol.addView(metaRow)
        bottomCol.addView(seekBar)
        controlsLayer.addView(bottomCol)

        // Floating Video Frame Preview Popup (YouTube-style scrub preview)
        previewCard = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(11).toFloat()
                setColor(Color.parseColor("#EE141824"))
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            elevation = dp(10).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, dp(11).toFloat())
                }
            }
            clipToOutline = true
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(dp(128), dp(74), Gravity.BOTTOM or Gravity.START).apply {
                bottomMargin = dp(66)
            }
        }
        previewImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#141824"))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        previewTimeTv = TextView(ctx).apply {
            text = "0:00"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(7).toFloat()
                setColor(Color.parseColor("#CC0F131E"))
            }
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(4)
            }
        }
        previewCard.addView(previewImg)
        previewCard.addView(previewTimeTv)

        // Action & Double-tap ±10s Feedback Pill
        seekFeedbackPill = TextView(ctx).apply {
            textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#D81B2130"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        miniProgressTrack = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#38FFFFFF"))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        miniProgressFill = View(ctx).apply {
            setBackgroundColor(Color.parseColor("#FF4D5E"))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        }
        miniProgressTrack.addView(miniProgressFill)

        addView(miniProgressTrack)
        addView(controlsLayer)
        addView(previewCard)
        addView(seekFeedbackPill)

        // Single-tap toggles native overlay instantly; double-tap left/right seeks -10s/+10s!
        setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                val tx = ev.x
                if (now - lastTapMs < 290L && abs(tx - lastTapX) < dp(72)) {
                    pendingSingleTap?.let { handler.removeCallbacks(it) }
                    pendingSingleTap = null
                    lastTapMs = 0L
                    val isRight = tx >= width * 0.5f
                    val delta = if (isRight) 10 else -10
                    onSeekDeltaSec(delta)
                    showSeekPill(if (isRight) "+10s »" else "« -10s", isRight)
                } else {
                    lastTapMs = now
                    lastTapX = tx
                    pendingSingleTap?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        setControlsVisible(!controlsVisible)
                    }
                    pendingSingleTap = r
                    handler.postDelayed(r, 175L)
                }
            }
            true
        }
    }

    fun setCurrentVideoId(vid: String) {
        if (vid.length == 11 && vid != currentVideoId) {
            currentVideoId = vid
            storyboardLevel = null
            lastRequestedPreviewKey = ""
        }
    }

    fun setCaptionsActive(active: Boolean) {
        captionsActive = active
        btnCc.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (active) Color.parseColor("#DD5B63F6") else Color.parseColor("#99202634"))
            setStroke(dp(1), Color.parseColor(if (active) "#CCFFFFFF" else "#2AFFFFFF"))
        }
    }

    fun setStoryboardSpec(vid: String, spec: String) {
        if (vid.length != 11 || spec.isBlank()) return
        currentVideoId = vid
        storyboardLevel = parseStoryboardSpec(spec)
    }

    private fun parseStoryboardSpec(spec: String): StoryboardLevel? {
        return try {
            val parts = spec.split("|")
            if (parts.size < 2) return null
            val baseUrl = parts[0]
            val chosenIdx = when {
                parts.size > 3 -> 3
                parts.size > 2 -> 2
                else -> 1
            }
            val levelNum = chosenIdx - 1
            val f = parts[chosenIdx].split("#")
            if (f.size < 7) return null
            val fw = f[0].toIntOrNull() ?: return null
            val fh = f[1].toIntOrNull() ?: return null
            val count = f[2].toIntOrNull() ?: return null
            val cols = f[3].toIntOrNull() ?: return null
            val rows = f[4].toIntOrNull() ?: return null
            val interval = f[5].toLongOrNull() ?: 0L
            val nameTpl = f[6]
            val sigh = if (f.size > 7) f[7] else ""
            if (fw <= 0 || fh <= 0 || count <= 0 || cols <= 0 || rows <= 0) return null
            StoryboardLevel(baseUrl, levelNum, fw, fh, count, cols, rows, interval, nameTpl, sigh)
        } catch (_: Throwable) {
            null
        }
    }

    private fun updateSeekPreview(prog: Int, targetMs: Long) {
        val frac = (prog / 1000f).coerceIn(0f, 1f)
        previewTimeTv.text = formatTime(targetMs)
        val cardW = dp(128)
        val pad = dp(10)
        val availW = (width - cardW - pad * 2).coerceAtLeast(1)
        val xPos = pad + (availW * frac)
        previewCard.translationX = xPos
        if (previewCard.visibility != View.VISIBLE) {
            previewCard.visibility = View.VISIBLE
            previewCard.animate().cancel()
            previewCard.alpha = 0f
            previewCard.scaleX = 0.92f
            previewCard.scaleY = 0.92f
            previewCard.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(110L).start()
        }
        loadPreviewFrame(targetMs, frac)
    }

    private fun loadPreviewFrame(targetMs: Long, frac: Float) {
        val sb = storyboardLevel
        if (sb != null && curDurMs > 0L) {
            val rawIdx = if (sb.intervalMs > 0L) (targetMs / sb.intervalMs).toInt() else (frac * sb.count).toInt()
            val frameIdx = rawIdx.coerceIn(0, sb.count - 1)
            val perSheet = (sb.cols * sb.rows).coerceAtLeast(1)
            val sheetIdx = frameIdx / perSheet
            val inSheet = frameIdx % perSheet
            val row = inSheet / sb.cols
            val col = inSheet % sb.cols

            val sheetName = sb.nameTpl.replace("\$M", sheetIdx.toString())
            var url = sb.baseUrl
                .replace("\$L", sb.levelIdx.toString())
                .replace("\$N", sheetName)
            if (sb.sigh.isNotBlank() && !url.contains("sigh=")) {
                val sep = if (url.contains("?")) "&" else "?"
                url = "$url${sep}sigh=${URLEncoder.encode(sb.sigh, "UTF-8")}"
            }
            val key = "$url#$col,$row"
            lastRequestedPreviewKey = key

            val cachedSheet = previewCache.get(url)
            if (cachedSheet != null && !cachedSheet.isRecycled) {
                applyCroppedStoryboardFrame(cachedSheet, col, row, sb.frameW, sb.frameH)
                return
            }

            // Show quick fallback thumb while sprite sheet fetches
            showFallbackThumb(frac, applyOnlyIfNoSheet = true)

            previewExec.execute {
                val bmp = fetchBitmapRgb565(url)
                if (bmp != null) {
                    previewCache.put(url, bmp)
                    handler.post {
                        if (lastRequestedPreviewKey == key && userScrubbing && !bmp.isRecycled) {
                            applyCroppedStoryboardFrame(bmp, col, row, sb.frameW, sb.frameH)
                        }
                    }
                }
            }
        } else {
            showFallbackThumb(frac, applyOnlyIfNoSheet = false)
        }
    }

    private fun applyCroppedStoryboardFrame(sheet: Bitmap, col: Int, row: Int, fw: Int, fh: Int) {
        try {
            val sx = (col * fw).coerceIn(0, (sheet.width - 1).coerceAtLeast(0))
            val sy = (row * fh).coerceIn(0, (sheet.height - 1).coerceAtLeast(0))
            val cw = fw.coerceAtMost(sheet.width - sx)
            val ch = fh.coerceAtMost(sheet.height - sy)
            if (cw > 2 && ch > 2) {
                val cropped = Bitmap.createBitmap(sheet, sx, sy, cw, ch)
                previewImg.setImageBitmap(cropped)
            }
        } catch (_: Throwable) {}
    }

    private fun showFallbackThumb(frac: Float, applyOnlyIfNoSheet: Boolean) {
        val vid = currentVideoId
        if (vid.length != 11) return
        val idx = when {
            frac < 0.34f -> 1
            frac < 0.67f -> 2
            else -> 3
        }
        val url = "https://i.ytimg.com/vi/$vid/hq$idx.jpg"
        val cached = previewCache.get(url)
        if (cached != null && !cached.isRecycled) {
            previewImg.setImageBitmap(cached)
            return
        }
        if (!applyOnlyIfNoSheet) lastRequestedPreviewKey = url
        previewExec.execute {
            val bmp = fetchBitmapRgb565(url) ?: fetchBitmapRgb565("https://i.ytimg.com/vi/$vid/hqdefault.jpg")
            if (bmp != null) {
                previewCache.put(url, bmp)
                handler.post {
                    if (userScrubbing && !bmp.isRecycled) {
                        previewImg.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    private fun fetchBitmapRgb565(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.RGB_565
                    })
                }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun finishScrubbing(commit: Boolean) {
        val target = pendingSeekMs
        pendingSeekMs = -1L
        if (previewCard.visibility == View.VISIBLE) {
            previewCard.animate().cancel()
            previewCard.animate().alpha(0f).setDuration(120L).withEndAction {
                previewCard.visibility = View.GONE
            }.start()
        }
        if (commit && target >= 0L) {
            onSeekMs(target)
        }
        handler.postDelayed({
            userScrubbing = false
            resetAutoHide()
        }, 260L)
    }

    fun showActionFeedback(label: String) {
        seekFeedbackPill.text = label
        seekFeedbackPill.translationX = 0f
        seekFeedbackPill.translationY = -dp(52).toFloat()
        seekFeedbackPill.animate().cancel()
        seekFeedbackPill.visibility = View.VISIBLE
        seekFeedbackPill.scaleX = 0.88f; seekFeedbackPill.scaleY = 0.88f; seekFeedbackPill.alpha = 0f
        seekFeedbackPill.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(120L)
            .withEndAction {
                seekFeedbackPill.animate()
                    .alpha(0f).setStartDelay(560L).setDuration(180L)
                    .withEndAction { seekFeedbackPill.visibility = View.GONE }
                    .start()
            }.start()
    }

    private fun showSeekPill(label: String, onRight: Boolean) {
        seekFeedbackPill.text = label
        seekFeedbackPill.translationY = 0f
        seekFeedbackPill.translationX = if (onRight) width * 0.24f else -width * 0.24f
        seekFeedbackPill.animate().cancel()
        seekFeedbackPill.visibility = View.VISIBLE
        seekFeedbackPill.scaleX = 0.85f; seekFeedbackPill.scaleY = 0.85f; seekFeedbackPill.alpha = 0f
        seekFeedbackPill.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(130L)
            .withEndAction {
                seekFeedbackPill.animate()
                    .alpha(0f).setStartDelay(500L).setDuration(190L)
                    .withEndAction { seekFeedbackPill.visibility = View.GONE }
                    .start()
            }.start()
    }

    private fun resetAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        if (controlsVisible && isPlayingNow && !userScrubbing) {
            handler.postDelayed(autoHideRunnable, 3400L)
        }
    }

    fun setControlsVisible(show: Boolean) {
        controlsVisible = show
        handler.removeCallbacks(autoHideRunnable)
        controlsLayer.animate().cancel()
        miniProgressTrack.visibility = if (show) View.GONE else View.VISIBLE
        if (show) {
            controlsLayer.visibility = View.VISIBLE
            controlsLayer.animate().alpha(1f).setDuration(165L).setInterpolator(DecelerateInterpolator()).start()
            if (isPlayingNow && !userScrubbing) handler.postDelayed(autoHideRunnable, 3400L)
        } else {
            if (previewCard.visibility == View.VISIBLE) {
                previewCard.visibility = View.GONE
                previewCard.alpha = 0f
            }
            controlsLayer.animate().alpha(0f).setDuration(160L).withEndAction {
                if (!controlsVisible) controlsLayer.visibility = View.GONE
            }.start()
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun showTemporarily() = setControlsVisible(true)
    fun hideImmediately() {
        controlsVisible = false
        userScrubbing = false
        pendingSeekMs = -1L
        handler.removeCallbacksAndMessages(null)
        controlsLayer.animate().cancel()
        controlsLayer.visibility = View.GONE
        controlsLayer.alpha = 0f
        previewCard.visibility = View.GONE
        previewCard.alpha = 0f
    }

    fun updatePlayback(playing: Boolean, posMs: Long, durMs: Long) {
        isPlayingNow = playing
        btnPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(28)) else AppIcons.play(dp(28)))
        if (!userScrubbing) {
            curPosMs = posMs.coerceAtLeast(0L)
            curDurMs = durMs.coerceAtLeast(0L)
            timeTv.text = "${formatTime(curPosMs)} / ${formatTime(curDurMs)}"
            if (curDurMs > 0L) {
                val frac = (curPosMs.toFloat() / curDurMs.toFloat()).coerceIn(0f, 1f)
                seekBar.progress = (frac * 1000f).toInt().coerceIn(0, 1000)
                val tw = miniProgressTrack.width
                if (tw > 0) {
                    val lp = miniProgressFill.layoutParams
                    val targetW = (tw * frac).toInt().coerceIn(0, tw)
                    if (lp.width != targetW) {
                        lp.width = targetW
                        miniProgressFill.layoutParams = lp
                    }
                }
            }
        }
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }
}

// 4. Lightweight Quick Smart Updater (Updates ONLY ~2 MB yt-dlp Engine, OR checks GitHub Release before downloading APK!)
object SmartUpdater {
    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun openDefaultMusicAppSettings(ctx: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            Toast.makeText(ctx, "Tap 'Open by default' or tap any MP3 and select PlayTube → Always", Toast.LENGTH_LONG).show()
        } catch (_: Throwable) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {}
        }
    }

    fun show(ctx: Context) { TempHotUpdater.show(ctx) }
}
