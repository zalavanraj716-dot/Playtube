package com.example.playtube
import android.content.ContextWrapper
import android.graphics.RenderEffect
import android.graphics.Shader
import java.util.WeakHashMap
import android.app.Activity
import android.media.AudioManager
import android.view.HapticFeedbackConstants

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

    private val popupBlurRefs = WeakHashMap<Activity, Int>()
    private const val TAG_POPUP_BLUR_HOOKED = 0x5074B101

    private fun unwrapActivity(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    fun applyPopupBlur(ctx: Context, win: Window?, @Suppress("UNUSED_PARAMETER") bottomSheet: Boolean = false) {
        if (win == null) return
        val isDark = AppTheme.of(ctx).isDark
        val winBlurPx = AppTheme.dp(ctx, 8).coerceIn(10, 22)
        try {
            win.setBackgroundDrawableResource(android.R.color.transparent)
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            val lp = win.attributes
            lp.dimAmount = if (isDark) 0.36f else 0.20f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                win.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                lp.blurBehindRadius = winBlurPx
            }
            win.attributes = lp
        } catch (_: Throwable) {}

        // Guaranteed subtle 60fps GPU RenderEffect blur on underlying Activity screen (Android 12+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val act = unwrapActivity(ctx)
            val isShareOverlay = act != null && act.javaClass.simpleName == "ShareDownloadActivity"
            if (act != null && !isShareOverlay) {
                val decor = try { win.decorView } catch (_: Throwable) { null }
                if (decor != null && decor.getTag(TAG_POPUP_BLUR_HOOKED) != true) {
                    decor.setTag(TAG_POPUP_BLUR_HOOKED, true)
                    val content = act.findViewById<View>(android.R.id.content)
                    var applied = false
                    fun addBlur() {
                        if (applied || content == null) return
                        applied = true
                        val cnt = (popupBlurRefs[act] ?: 0) + 1
                        popupBlurRefs[act] = cnt
                        if (cnt == 1) {
                            val r = AppTheme.dp(ctx, 6).toFloat().coerceIn(8f, 18f)
                            try {
                                content.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                            } catch (_: Throwable) {}
                        }
                    }
                    fun removeBlur() {
                        if (!applied || content == null) return
                        applied = false
                        val cnt = ((popupBlurRefs[act] ?: 1) - 1).coerceAtLeast(0)
                        if (cnt == 0) {
                            popupBlurRefs.remove(act)
                            try { content.setRenderEffect(null) } catch (_: Throwable) {}
                        } else {
                            popupBlurRefs[act] = cnt
                        }
                    }
                    decor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) { addBlur() }
                        override fun onViewDetachedFromWindow(v: View) { removeBlur() }
                    })
                    if (decor.isAttachedToWindow) addBlur()
                }
            }
        }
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

// 3. Instant 0ms Native Matte Video Controls Overlay (Clean YouTube UI, ZERO button text spam, Full YouTube Gestures & Frame Preview!)
class YouTubeSlimSeekBar(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private fun dpF(v: Float) = v * density

    var maxValue: Int = 1000
    var progress: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, maxValue)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }
    var onScrubStart: (() -> Unit)? = null
    var onValueChanged: ((Int, Boolean) -> Unit)? = null
    var onScrubEnd: ((Int) -> Unit)? = null

    private var dragging = false
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55FFFFFF")
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF3B5C")
        style = Paint.Style.FILL
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55FF3B5C")
        style = Paint.Style.FILL
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val pad = dpF(10f)
        val span = (width - pad * 2f).coerceAtLeast(1f)
        val frac = ((ev.x - pad) / span).coerceIn(0f, 1f)
        val newVal = (frac * maxValue).toInt().coerceIn(0, maxValue)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                progress = newVal
                onScrubStart?.invoke()
                onValueChanged?.invoke(progress, true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    progress = newVal
                    onValueChanged?.invoke(progress, true)
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging) {
                    dragging = false
                    progress = newVal
                    onScrubEnd?.invoke(progress)
                    invalidate()
                    return true
                }
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = dpF(10f)
        val cy = h * 0.5f
        val trackH = if (dragging) dpF(5.2f) else dpF(3.4f)
        val r = trackH * 0.5f
        val span = (w - pad * 2f).coerceAtLeast(1f)
        val frac = (progress.toFloat() / maxValue.coerceAtLeast(1)).coerceIn(0f, 1f)
        val thumbX = pad + span * frac

        canvas.drawRoundRect(RectF(pad, cy - r, w - pad, cy + r), r, r, trackPaint)
        canvas.drawRoundRect(RectF(pad, cy - r, thumbX.coerceAtLeast(pad + trackH), cy + r), r, r, fillPaint)
        if (dragging) {
            canvas.drawCircle(thumbX, cy, dpF(11f), haloPaint)
        }
        canvas.drawCircle(thumbX, cy, if (dragging) dpF(7.2f) else dpF(5.6f), thumbPaint)
    }
}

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
    private val onOpenCast: () -> Unit = {},
    private val onSetSpeed: (Float) -> Unit = {},
    private val onSwipeFullscreen: (Boolean) -> Unit = {},
    private val onPanDelta: (Float, Float) -> Unit = { _, _ -> }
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
    private val btnPlayPause: ImageView
    private val btnNext: ImageView
    private val btnFull: ImageView
    private val timeTv: TextView
    private val seekBar: YouTubeSlimSeekBar
    private lateinit var gesturePill: TextView
    private lateinit var speed2xPill: TextView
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

    // YouTube Gesture State (Double-tap cumulative ±10s, Hold 2x, Brightness/Volume/Fullscreen vertical swipe)
    private var lastTapMs = 0L
    private var lastTapX = 0f
    private var accumSeekSec = 0
    private var accumSeekRight = true
    private var pendingSingleTap: Runnable? = null

    private var downX = 0f
    private var downY = 0f
    private var lastPanX = 0f
    private var lastPanY = 0f
    private var zoomLevelNow = 0
    private var zoomScaleNow = 1f
    private var gestureMode = 0 // 0=none, 3=verticalSwipe(FS/Popup), 4=speed2x, 5=panZoom
    private var swipeHandled = false

    fun setZoomLevel(level: Int, scale: Float = 1f) {
        zoomLevelNow = level.coerceIn(0, 3)
        zoomScaleNow = scale.coerceIn(1f, 3.5f)
    }

    private val autoHideRunnable = Runnable {
        if (isPlayingNow && !userScrubbing) setControlsVisible(false)
    }

    private val hold2xRunnable = Runnable {
        if (gestureMode == 0 && !userScrubbing) {
            gestureMode = 4
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onSetSpeed(2.0f)
            if (::speed2xPill.isInitialized) { speed2xPill.animate().cancel()
            speed2xPill.visibility = View.VISIBLE
            speed2xPill.alpha = 0f
            speed2xPill.animate().alpha(1f).setDuration(110L).start() }
        }
    }

    private val hideGesturePillRunnable = Runnable {
        if (!::gesturePill.isInitialized) return@Runnable
        gesturePill.animate().alpha(0f).setDuration(180L).withEndAction {
            gesturePill.visibility = View.GONE
            accumSeekSec = 0
        }.start()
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
                    Color.parseColor("#4D0C1018"),
                    Color.parseColor("#120C1018"),
                    Color.parseColor("#660C1018")
                )
            )
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Top-right ultra-clean YouTube matte buttons: Cast | CC | Audio | Settings
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(12), dp(8), dp(12), dp(4))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        fun makeTopBtnBg(active: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (active) Color.parseColor("#E65B63F6") else Color.parseColor("#44141924"))
            setStroke(dp(1), Color.parseColor(if (active) "#CCFFFFFF" else "#24FFFFFF"))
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
        btnCast = makeMatteOverlayBtn(34) { IconMicroAnim.softPop(it); onOpenCast() }
        btnCc = makeMatteOverlayBtn(34) { IconMicroAnim.softPop(it); onToggleCaptions() }
        btnAudio = makeMatteOverlayBtn(34) { IconMicroAnim.softPop(it); onOpenAudioOutput() }
        btnSettings = makeMatteOverlayBtn(34) { IconMicroAnim.gearTurn(it); onOpenSettings() }
        btnCast.setImageDrawable(TvCastManager.castIcon(dp(17), Color.WHITE))
        btnCc.setImageDrawable(UiIcons.captions(dp(17), Color.WHITE))
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(16), Color.WHITE))
        btnSettings.setImageDrawable(AppIcons.settings(dp(16), Color.WHITE))
        TouchSoundEngine.tagSound(btnCast, TouchSoundEngine.SoundType.SHEET_OPEN)
        TouchSoundEngine.tagSound(btnCc, TouchSoundEngine.SoundType.TOGGLE_ON)
        TouchSoundEngine.tagSound(btnAudio, TouchSoundEngine.SoundType.SHEET_OPEN)
        TouchSoundEngine.tagSound(btnSettings, TouchSoundEngine.SoundType.SHEET_OPEN)
        listOf(btnCast, btnCc, btnAudio, btnSettings).forEach { b ->
            b.minimumWidth = dp(38)
            b.minimumHeight = dp(38)
            (b.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.marginStart = dp(4)
                lp.marginEnd = dp(4)
                b.layoutParams = lp
            }
        }
        topRow.bringToFront()
        topRow.translationZ = dp(12).toFloat()
        topRow.addView(btnCast); topRow.addView(btnCc); topRow.addView(btnAudio); topRow.addView(btnSettings)
        controlsLayer.addView(topRow)

        // Center Row: ONLY Clean Prev | Play/Pause | Next (NO -10/+10 buttons, NO text popups!)
        val centerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { topMargin = dp(12); marginStart = dp(14) }
        }
        fun makeCircleBg(alphaHex: String = "#8A141924", strokeHex: String = "#28FFFFFF") = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(alphaHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
        btnPrev = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipPrev(dp(22), Color.WHITE))
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(28) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, false)
                resetAutoHide()
                onPrev()
            }
        }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(28)))
            background = makeCircleBg("#C8181E2C", "#42FFFFFF")
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.playPausePop(this)
                val willPlay = !isPlayingNow
                isPlayingNow = willPlay
                setImageDrawable(if (willPlay) AppIcons.pause(dp(28)) else AppIcons.play(dp(28)))
                resetAutoHide()
                onPlayPause()
            }
        }
        btnNext = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipNext(dp(22), Color.WHITE))
            background = makeCircleBg()
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(28) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.skipNudge(this, true)
                resetAutoHide()
                onNext()
            }
        }
        centerRow.addView(btnPrev)
        centerRow.addView(btnPlayPause)
        centerRow.addView(btnNext)
        controlsLayer.addView(centerRow)

        // Bottom Bar: Clean Time + Sleek YouTube SeekBar + Fullscreen
        val bottomCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(10), dp(2), dp(10), dp(6))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        }
        val metaRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        timeTv = TextView(ctx).apply {
            text = "0:00 / 0:00"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#4C111620"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnFull = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.fullscreen(dp(17), Color.WHITE))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#44141924"))
                setStroke(dp(1), Color.parseColor("#24FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.softPop(this)
                resetAutoHide()
                onToggleFullscreen()
            }
        }
        metaRow.addView(timeTv); metaRow.addView(spacer); metaRow.addView(btnFull)

        seekBar = YouTubeSlimSeekBar(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26))
            onScrubStart = {
                userScrubbing = true
                handler.removeCallbacks(autoHideRunnable)
            }
            onValueChanged = { prog, fromUser ->
                if (fromUser && curDurMs > 0L) {
                    val targetMs = (curDurMs * prog) / 1000L
                    pendingSeekMs = targetMs
                    curPosMs = targetMs
                    timeTv.text = "${formatTime(targetMs)} / ${formatTime(curDurMs)}"
                    updateSeekPreview(prog, targetMs)
                }
            }
            onScrubEnd = { prog ->
                if (curDurMs > 0L) {
                    pendingSeekMs = (curDurMs * prog) / 1000L
                }
                finishScrubbing(commit = true)
            }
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
                bottomMargin = dp(64)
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

        // Gesture-Only Pill (Double-tap ±10s, Brightness %, Volume %)
        gesturePill = TextView(ctx).apply {
            textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#CC141824"))
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        // Top 2x Speed Pill (YouTube Hold-for-2x gesture)
        speed2xPill = TextView(ctx).apply {
            text = "2x ⏩"
            textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(13), dp(5), dp(13), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#D8141824"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(12)
            }
        }

        miniProgressTrack = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#38FFFFFF"))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        miniProgressFill = View(ctx).apply {
            setBackgroundColor(Color.parseColor("#FF3B5C"))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        }
        miniProgressTrack.addView(miniProgressFill)

        addView(miniProgressTrack)
        addView(controlsLayer)
        addView(previewCard)
        addView(gesturePill)
        addView(speed2xPill)

        // Complete YouTube Gesture Engine (NO Brightness/Volume):
        // - Single Tap: Toggle controls | Double Tap Left/Right: Cumulative -10s/+10s
        // - Press & Hold (380ms): 2x Speed
        // - Swipe Up: Enter Fullscreen | Swipe Down: Exit Fullscreen or Enter Floating Popup
        // - 1-Finger Drag when Zoomed (1.6x / 2.3x): Smooth Video Pan!
        setOnTouchListener { _, ev ->
            if (ev.pointerCount >= 2) {
                cancelHold2x()
                gestureMode = 0
                return@setOnTouchListener false
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    lastPanX = ev.x
                    lastPanY = ev.y
                    gestureMode = 0
                    swipeHandled = false
                    handler.removeCallbacks(hold2xRunnable)
                    handler.postDelayed(hold2xRunnable, 380L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val canPan = (zoomScaleNow > 1.02f || zoomLevelNow >= 2)
                    val slop = if (canPan) dp(6).toFloat() else dp(15).toFloat()
                    if (gestureMode == 0 && (abs(dx) > slop || abs(dy) > slop)) {
                        handler.removeCallbacks(hold2xRunnable)
                        gestureMode = if (canPan) {
                            lastPanX = ev.x
                            lastPanY = ev.y
                            5 // Instant 1-finger Photo-Gallery Pan!
                        } else if (abs(dy) > abs(dx) * 1.2f) {
                            3 // YouTube Swipe Up (Fullscreen) / Swipe Down (Normal/Popup)
                        } else {
                            0
                        }
                    }
                    when (gestureMode) {
                        5 -> {
                            val stepX = ev.x - lastPanX
                            val stepY = ev.y - lastPanY
                            lastPanX = ev.x
                            lastPanY = ev.y
                            onPanDelta(stepX, stepY)
                        }
                        3 -> {
                            if (!swipeHandled && abs(dy) > dp(52)) {
                                swipeHandled = true
                                onSwipeFullscreen(dy < 0f)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(hold2xRunnable)
                    if (gestureMode == 4) {
                        cancelHold2x()
                        gestureMode = 0
                        return@setOnTouchListener true
                    }
                    if (gestureMode != 0) {
                        gestureMode = 0
                        return@setOnTouchListener true
                    }
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        val tx = ev.x
                        val isRight = tx >= width * 0.5f
                        val withinDouble = (now - lastTapMs < 310L && abs(tx - lastTapX) < dp(88))
                        val withinChain = (accumSeekSec != 0 && accumSeekRight == isRight && now - lastTapMs < 650L)
                        if (withinDouble || withinChain) {
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            pendingSingleTap = null
                            lastTapMs = now
                            lastTapX = tx
                            accumSeekRight = isRight
                            val delta = if (isRight) 10 else -10
                            accumSeekSec += delta
                            onSeekDeltaSec(delta)
                            val lbl = if (accumSeekSec > 0) "+${accumSeekSec}s »" else "« ${accumSeekSec}s"
                            showGesturePill(lbl, if (isRight) width * 0.25f else -width * 0.25f, 0f)
                        } else {
                            lastTapMs = now
                            lastTapX = tx
                            accumSeekSec = 0
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            val r = Runnable {
                                setControlsVisible(!controlsVisible)
                            }
                            pendingSingleTap = r
                            handler.postDelayed(r, 185L)
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun cancelHold2x() {
        handler.removeCallbacks(hold2xRunnable)
        if (::speed2xPill.isInitialized && speed2xPill.visibility == View.VISIBLE) {
            onSetSpeed(1.0f)
            speed2xPill.animate().alpha(0f).setDuration(120L).withEndAction {
                speed2xPill.visibility = View.GONE
            }.start()
        }
    }

    private fun showGesturePill(label: String, tx: Float, ty: Float) {
        handler.removeCallbacks(hideGesturePillRunnable)
        gesturePill.text = label
        (gesturePill.layoutParams as? LayoutParams)?.let { lp ->
            lp.gravity = Gravity.TOP or Gravity.START
            lp.topMargin = dp(12)
            lp.marginStart = dp(14)
            gesturePill.layoutParams = lp
        }
        gesturePill.translationX = 0f
        gesturePill.translationY = 0f
        gesturePill.animate().cancel()
        gesturePill.visibility = View.VISIBLE
        gesturePill.alpha = 1f
        handler.postDelayed(hideGesturePillRunnable, 680L)
    }

    // Kept silent intentionally so tapping buttons never pops up distracting text
    fun showActionFeedback(@Suppress("UNUSED_PARAMETER") label: String) {}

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
            shape = GradientDrawable.OVAL
            setColor(if (active) Color.parseColor("#E65B63F6") else Color.parseColor("#44141924"))
            setStroke(dp(1), Color.parseColor(if (active) "#CCFFFFFF" else "#24FFFFFF"))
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
        previewCard.translationX = pad + (availW * frac)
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
        }, 220L)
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
        cancelHold2x()
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun showTemporarily() = setControlsVisible(true)
    fun hideImmediately() {
        controlsVisible = false
        userScrubbing = false
        pendingSeekMs = -1L
        cancelHold2x()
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
