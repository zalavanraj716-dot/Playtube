package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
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
                    blurBehindRadius = AppTheme.dp(ctx, 20)
                }
                try {
                    window.setBackgroundBlurRadius(AppTheme.dp(ctx, 16))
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
    fun attach(scrollable: View) {
        val d = scrollable.resources.displayMetrics.density
        val maxPull = 34f * d
        var lastY = 0f
        var pulling = false

        scrollable.overScrollMode = View.OVER_SCROLL_NEVER
        scrollable.setOnTouchListener { v, ev ->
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

// 3. Instant 0ms Native Matte Video Controls Overlay (Replaces delayed YouTube web buttons!)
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
    private val onToggleFullscreen: () -> Unit
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val handler = Handler(Looper.getMainLooper())

    private val controlsLayer: FrameLayout
    private val btnCc: ImageView
    private val btnAudio: ImageView
    private val btnSettings: ImageView
    private val btnPrev: ImageView
    private val btnPlayPause: ImageView
    private val btnNext: ImageView
    private val btnFull: ImageView
    private val timeTv: TextView
    private val seekBar: PremiumThickSlider
    private val seekFeedbackPill: TextView

    private var controlsVisible = false
    private var isPlayingNow = false
    private var curPosMs = 0L
    private var curDurMs = 0L
    private var userScrubbing = false

    private var lastTapMs = 0L
    private var lastTapX = 0f
    private var pendingSingleTap: Runnable? = null

    private val autoHideRunnable = Runnable {
        if (isPlayingNow && !userScrubbing) setControlsVisible(false)
    }

    init {
        isClickable = true
        isFocusable = true

        controlsLayer = FrameLayout(ctx).apply {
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

        // Top-right clean matte controls: CC | Audio Output | Quality/Speed
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(10), dp(8), dp(10), dp(4))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        fun makeMatteOverlayBtn(size: Int, iconSize: Int, onClick: (ImageView) -> Unit) = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(13).toFloat()
                setColor(Color.parseColor("#99202634"))
                setStroke(dp(1), Color.parseColor("#2AFFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                resetAutoHide()
                onClick(this)
            }
        }
        btnCc = makeMatteOverlayBtn(34, 18) { IconMicroAnim.softPop(it); onToggleCaptions() }
        btnAudio = makeMatteOverlayBtn(34, 17) { IconMicroAnim.softPop(it); onOpenAudioOutput() }
        btnSettings = makeMatteOverlayBtn(34, 17) { IconMicroAnim.gearTurn(it); onOpenSettings() }
        btnCc.setImageDrawable(UiIcons.captions(dp(18), Color.WHITE))
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(17), Color.WHITE))
        btnSettings.setImageDrawable(AppIcons.settings(dp(17), Color.WHITE))
        topRow.addView(btnCc); topRow.addView(btnAudio); topRow.addView(btnSettings)
        controlsLayer.addView(topRow)

        // Center Prev / Play-Pause / Next
        val centerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        btnPrev = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipPrev(dp(22), Color.WHITE))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#991F2533"))
                setStroke(dp(1), Color.parseColor("#26FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(24) }
            AppTheme.attachBounce(this)
            setOnClickListener { IconMicroAnim.skipNudge(this, false); resetAutoHide(); onPrev() }
        }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(28)))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#D8232A3A"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            AppTheme.attachBounce(this)
            setOnClickListener { IconMicroAnim.playPausePop(this); resetAutoHide(); onPlayPause() }
        }
        btnNext = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipNext(dp(22), Color.WHITE))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#991F2533"))
                setStroke(dp(1), Color.parseColor("#26FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(24) }
            AppTheme.attachBounce(this)
            setOnClickListener { IconMicroAnim.skipNudge(this, true); resetAutoHide(); onNext() }
        }
        centerRow.addView(btnPrev); centerRow.addView(btnPlayPause); centerRow.addView(btnNext)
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
            setOnClickListener { IconMicroAnim.softPop(this); resetAutoHide(); onToggleFullscreen() }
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
                    resetAutoHide()
                    val targetMs = (curDurMs * prog) / 1000L
                    curPosMs = targetMs
                    timeTv.text = "${formatTime(targetMs)} / ${formatTime(curDurMs)}"
                    onSeekMs(targetMs)
                    handler.postDelayed({ userScrubbing = false }, 350L)
                }
            }
        }
        bottomCol.addView(metaRow)
        bottomCol.addView(seekBar)
        controlsLayer.addView(bottomCol)

        // Double-tap ±10s Seek Pill
        seekFeedbackPill = TextView(ctx).apply {
            textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#CC1B2130"))
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }

        addView(controlsLayer)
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
                    handler.postDelayed(r, 230L)
                }
            }
            true
        }
    }

    private fun showSeekPill(label: String, onRight: Boolean) {
        seekFeedbackPill.text = label
        seekFeedbackPill.translationX = if (onRight) width * 0.22f else -width * 0.22f
        seekFeedbackPill.animate().cancel()
        seekFeedbackPill.visibility = View.VISIBLE
        seekFeedbackPill.scaleX = 0.85f; seekFeedbackPill.scaleY = 0.85f; seekFeedbackPill.alpha = 0f
        seekFeedbackPill.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(140L)
            .withEndAction {
                seekFeedbackPill.animate()
                    .alpha(0f).setStartDelay(520L).setDuration(200L)
                    .withEndAction { seekFeedbackPill.visibility = View.GONE }
                    .start()
            }.start()
    }

    private fun resetAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        if (controlsVisible && isPlayingNow) {
            handler.postDelayed(autoHideRunnable, 3200L)
        }
    }

    fun setControlsVisible(show: Boolean) {
        controlsVisible = show
        handler.removeCallbacks(autoHideRunnable)
        controlsLayer.animate().cancel()
        if (show) {
            controlsLayer.visibility = View.VISIBLE
            controlsLayer.animate().alpha(1f).setDuration(165L).setInterpolator(DecelerateInterpolator()).start()
            if (isPlayingNow) handler.postDelayed(autoHideRunnable, 3200L)
        } else {
            controlsLayer.animate().alpha(0f).setDuration(160L).withEndAction {
                if (!controlsVisible) controlsLayer.visibility = View.GONE
            }.start()
        }
    }

    fun showTemporarily() = setControlsVisible(true)
    fun hideImmediately() {
        controlsVisible = false
        handler.removeCallbacks(autoHideRunnable)
        controlsLayer.animate().cancel()
        controlsLayer.visibility = View.GONE
        controlsLayer.alpha = 0f
    }

    fun updatePlayback(playing: Boolean, posMs: Long, durMs: Long) {
        isPlayingNow = playing
        btnPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(28)) else AppIcons.play(dp(28)))
        if (!userScrubbing) {
            curPosMs = posMs.coerceAtLeast(0L)
            curDurMs = durMs.coerceAtLeast(0L)
            timeTv.text = "${formatTime(curPosMs)} / ${formatTime(curDurMs)}"
            if (curDurMs > 0L) {
                seekBar.progress = ((curPosMs * 1000L) / curDurMs).toInt().coerceIn(0, 1000)
            }
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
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

    fun show(ctx: Context) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(24).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        root.addView(TextView(ctx).apply {
            text = "Smart Update (Save MB)"
            textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        })
        root.addView(TextView(ctx).apply {
            text = "Update only the ~2 MB download engine without redownloading the whole APK — or check if a core release is available."
            textSize = 11.5f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4); bottomMargin = dp(12)
            }
        })

        val statusTv = TextView(ctx).apply {
            text = "Ready to check lightweight updates"
            textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#6366F1"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = NeumorphStyle.inset(dp(12).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val progBar = ProgressBar(ctx).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(8)
            }
        }
        root.addView(statusTv)
        root.addView(progBar)

        val btnEngineUpd = IconPillButton(ctx, "Quick Engine Patch (~2 MB)") {
            progBar.visibility = View.VISIBLE
            statusTv.text = "Updating yt-dlp & extractor patch (~2 MB)..."
            YtDlpEngine.updateManualAsync(ctx) { updated ->
                progBar.visibility = View.GONE
                statusTv.text = if (updated) "Engine patch updated! (Saved ~90 MB)" else "Engine is already on latest version!"
                Toast.makeText(ctx, statusTv.text, Toast.LENGTH_SHORT).show()
            }
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            update(
                ExtraIcons.refresh(dp(16), Color.WHITE),
                "Quick Engine Patch (~2 MB)",
                Color.WHITE,
                GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor("#6366F1"), Color.parseColor("#3B82F6"))
                ).apply { cornerRadius = dp(15).toFloat() }
            )
        }

        val btnCheckCore = IconPillButton(ctx, "Check Core APK Release") {
            progBar.visibility = View.VISIBLE
            statusTv.text = "Checking latest GitHub release..."
            exec.execute {
                var msg = "No newer release found on GitHub."
                var apkUrl = ""
                var apkName = "PlayTube_Update.apk"
                var apkSize = 0L
                var conn: HttpURLConnection? = null
                try {
                    val c = (URL("https://api.github.com/repos/zalavanraj716-dot/Playtube/releases/latest").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 7000; readTimeout = 7000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "PlayTube-Updater")
                    }
                    conn = c
                    if (c.responseCode in 200..299) {
                        val obj = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        val tag = obj.optString("tag_name").ifBlank { obj.optString("name") }
                        val assets = obj.optJSONArray("assets")
                        if (assets != null) {
                            for (i in 0 until assets.length()) {
                                val a = assets.optJSONObject(i) ?: continue
                                val n = a.optString("name")
                                if (n.endsWith(".apk", true)) {
                                    apkName = n
                                    apkUrl = a.optString("browser_download_url")
                                    apkSize = a.optLong("size", 0L)
                                    break
                                }
                            }
                        }
                        msg = if (apkUrl.isNotBlank()) {
                            "Latest Release: $tag (${MediaDownloadManager.formatSize(apkSize)})\nDownloading via 8-Thread IDM..."
                        } else {
                            "Latest tag: $tag (No APK attached)"
                        }
                    } else {
                        msg = "You are on the latest GitHub Actions build."
                    }
                } catch (_: Throwable) {
                    msg = "Could not check release (check internet)."
                } finally {
                    conn?.disconnect()
                }
                mainHandler.post {
                    progBar.visibility = View.GONE
                    statusTv.text = msg
                    if (apkUrl.isNotBlank()) {
                        val opt = DownloadOption(
                            label = "PlayTube Update APK",
                            subLabel = "8-Thread IDM • Downloads/PlayTube",
                            isAudio = false,
                            formatSelector = "__DIRECT_IDM__",
                            audioCodec = null,
                            audioQuality = null,
                            mimeType = "application/vnd.android.package-archive",
                            ext = "apk",
                            approxBytes = apkSize,
                            height = 0
                        )
                        MediaDownloadManager.startDownload(ctx, "", apkName.removeSuffix(".apk"), "PlayTube", "", opt, mediaUrl = apkUrl)
                        dialog.dismiss()
                    }
                }
            }
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            update(
                UiIcons.download(dp(16), p.textPrimary),
                "Check Core APK Release",
                p.textPrimary,
                NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            )
        }

        root.addView(btnEngineUpd)
        root.addView(btnCheckCore)

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.8f)).start()
    }
}
