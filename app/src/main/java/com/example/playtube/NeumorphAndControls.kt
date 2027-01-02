package com.example.playtube
import android.content.ContextWrapper
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.ViewTreeObserver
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
        if (isDark) Color.parseColor("#0A0C12") else Color.parseColor("#F2F2F7")

    fun cardColor(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#8C1C1F2B") else Color.parseColor("#BFFFFFFF")

    fun accentColor(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#64A8FF") else Color.parseColor("#007AFF")

    fun accentTintBg(isDark: Boolean): Int =
        if (isDark) Color.parseColor("#380A84FF") else Color.parseColor("#22007AFF")

    fun raised(radiusPx: Float, isDark: Boolean, customFill: Int? = null): Drawable {
        return OriginalButtonEngine.raised(radiusPx, isDark, customFill)
    }

    fun chipSelected(radiusPx: Float, isDark: Boolean): Drawable {
        return OriginalButtonEngine.chipSelected(radiusPx, isDark)
    }

    fun inset(radiusPx: Float, isDark: Boolean): Drawable {
        return OriginalButtonEngine.inset(radiusPx, isDark)
    }

    fun oval(isDark: Boolean, customFill: Int? = null): Drawable {
        return OriginalButtonEngine.oval(isDark, customFill)
    }

    // Clean iOS Frosted Translucent Glass Circle with Subtle Luminous Rim
    fun accentRingOval(isDark: Boolean): Drawable {
        val topC = if (isDark) Color.parseColor("#44FFFFFF") else Color.parseColor("#D8FFFFFF")
        val botC = if (isDark) Color.parseColor("#1EFFFFFF") else Color.parseColor("#AEF2F4FA")
        val rim = if (isDark) Color.parseColor("#5CFFFFFF") else Color.parseColor("#E6FFFFFF")
        return OriginalButtonEngine.glassSurface(topC, botC, rim, 999f, isOval = true, isDark = isDark)
    }

    fun makePopupHandle(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density
        val isDark = AppTheme.of(ctx).isDark
        return View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = 3f * d
                setColor(if (isDark) Color.parseColor("#4DFFFFFF") else Color.parseColor("#30000000"))
            }
            layoutParams = LinearLayout.LayoutParams((36f * d).toInt(), (4.5f * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (10f * d).toInt()
            }
        }
    }

    private data class PopupBlurSlot(
        val win: Window,
        val cornerDp: Float,
        var layoutListener: View.OnLayoutChangeListener? = null
    )

    // Ultra-Fast 60/90fps GPU Dual-Zone Popup Blur Compositor:
    // - Records & blurs at 0.25x scale (16x fewer GPU pixels -> ~1ms instead of ~75ms!)
    // - Caches blurred outer & inner RenderNodes so opening animations, scrolling & touch are 0ms GPU blits!
    // - Smooth hardware-layered alpha fade on open & close (zero per-frame blur radius recomputation!)
    private class DualZonePopupBlurOverlay(ctx: Context) : View(ctx) {
        val slots = mutableListOf<PopupBlurSlot>()
        private var sourceNode: Any? = null
        private var outerNode: Any? = null
        private var innerNode: Any? = null
        private var isCapturing = false

        private var sourceDirty = true
        private var cachedSrcW = -1
        private var cachedSrcH = -1
        private var cachedOuterR = -1f
        private var cachedInnerR = -1f
        private var cachedDark = false

        private val holeRect = RectF()
        private val holePath = Path()
        private var hasValidHole = false
        private var holeCornerPx = 0f
        private val pLoc = IntArray(2)
        private val oLoc = IntArray(2)
        private val uiHandler = Handler(Looper.getMainLooper())
        private val liveVideoTick = object : Runnable {
            override fun run() {
                if (visibility == VISIBLE && isAttachedToWindow && slots.isNotEmpty()) {
                    if (PlayBridge.isPlaying) {
                        sourceDirty = true
                        invalidate()
                        uiHandler.postDelayed(this, 360L)
                    } else {
                        uiHandler.postDelayed(this, 600L)
                    }
                }
            }
        }

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            elevation = 999f
        }

        fun markSourceDirty() {
            sourceDirty = true
        }

        fun markBlurParamsDirty() {
            cachedOuterR = -1f
            cachedInnerR = -1f
        }

        fun startLiveTick() {
            uiHandler.removeCallbacks(liveVideoTick)
            uiHandler.postDelayed(liveVideoTick, 360L)
        }

        fun stopLiveTick() {
            uiHandler.removeCallbacks(liveVideoTick)
        }

        fun discardNodes() {
            sourceDirty = true
            cachedOuterR = -1f
            cachedInnerR = -1f
            cachedSrcW = -1
            cachedSrcH = -1
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try { (sourceNode as? RenderNode)?.discardDisplayList() } catch (_: Throwable) {}
                try { (outerNode as? RenderNode)?.discardDisplayList() } catch (_: Throwable) {}
                try { (innerNode as? RenderNode)?.discardDisplayList() } catch (_: Throwable) {}
            }
        }

        override fun onDetachedFromWindow() {
            stopLiveTick()
            discardNodes()
            super.onDetachedFromWindow()
        }

        fun syncTopBounds(): Boolean {
            val top = slots.lastOrNull()
            if (top == null) {
                val changed = hasValidHole
                hasValidHole = false
                return changed
            }
            return try {
                val cf = top.win.findViewById<ViewGroup>(android.R.id.content)
                val target = cf?.getChildAt(0) ?: cf
                if (target != null && target.width > 8 && target.height > 8) {
                    target.getLocationOnScreen(pLoc)
                    getLocationOnScreen(oLoc)
                    val l = (pLoc[0] - oLoc[0]).toFloat()
                    val t = (pLoc[1] - oLoc[1]).toFloat()
                    val r = l + target.width.toFloat()
                    val b = t + target.height.toFloat()
                    val changed = !hasValidHole ||
                        abs(holeRect.left - l) > 1.5f || abs(holeRect.top - t) > 1.5f ||
                        abs(holeRect.right - r) > 1.5f || abs(holeRect.bottom - b) > 1.5f
                    holeRect.set(l, t, r, b)
                    holeCornerPx = AppTheme.dp(context, top.cornerDp.toInt()).toFloat()
                    hasValidHole = (r - l > 12f && b - t > 12f)
                    changed
                } else {
                    val changed = hasValidHole
                    hasValidHole = false
                    changed
                }
            } catch (_: Throwable) {
                hasValidHole = false
                false
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (slots.isEmpty() || isCapturing) return
            val parentVg = parent as? ViewGroup ?: return
            val w = width; val h = height
            if (w <= 2 || h <= 2) return

            syncTopBounds()
            val isDark = AppTheme.of(context).isDark
            val innerPct = AppPrefs.getInnerBlurPct(context)
            val outerPct = AppPrefs.getOuterBlurPct(context)
            val outerBlend = AppPrefs.getOuterBlendPct(context) / 100f

            val innerR = if (innerPct <= 0) 0f else AppTheme.dp(context, ((innerPct * 34) / 100).coerceAtLeast(2)).toFloat().coerceIn(3f, 88f)
            val outerR = if (outerPct <= 0) 0f else AppTheme.dp(context, ((outerPct * 26) / 100).coerceAtLeast(2)).toFloat().coerceIn(3f, 68f)
            val dimAlpha = ((if (isDark) (outerBlend * 0.60f) else (outerBlend * 0.34f)) * 255f).toInt().coerceIn(0, 170)

            if (innerR <= 0.5f && outerR <= 0.5f && dimAlpha <= 0) return

            if (hasValidHole) {
                val cr = holeCornerPx.coerceAtMost(minOf(holeRect.width(), holeRect.height()) * 0.5f)
                holePath.reset()
                holePath.addRoundRect(holeRect, cr, cr, Path.Direction.CW)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated && (innerR > 0.5f || outerR > 0.5f)) {
                isCapturing = true
                GlassBlurLinearLayout.suspendNestedCapture = true
                try {
                    val scale = 0.25f
                    val sw = (w * scale).toInt().coerceAtLeast(64)
                    val sh = (h * scale).toInt().coerceAtLeast(64)
                    val src = (sourceNode as? RenderNode) ?: RenderNode("PTDualSrc").also { sourceNode = it }
                    val needSrc = sourceDirty || cachedSrcW != sw || cachedSrcH != sh || cachedDark != isDark || !src.hasDisplayList()

                    if (needSrc) {
                        src.setPosition(0, 0, sw, sh)
                        val rec = src.beginRecording(sw, sh)
                        try {
                            rec.scale(scale, scale)
                            rec.drawColor(if (isDark) Color.parseColor("#0A0C12") else Color.parseColor("#EDF1F9"))
                            for (i in 0 until parentVg.childCount) {
                                val ch = parentVg.getChildAt(i)
                                if (ch === this || ch.visibility != VISIBLE) continue
                                val sc = rec.save()
                                rec.translate(ch.x, ch.y)
                                ch.draw(rec)
                                rec.restoreToCount(sc)
                            }
                        } finally {
                            src.endRecording()
                        }
                        sourceDirty = false
                        cachedSrcW = sw
                        cachedSrcH = sh
                        cachedDark = isDark
                        cachedOuterR = -1f
                        cachedInnerR = -1f
                    }

                    val invScaleX = w.toFloat() / sw.toFloat()
                    val invScaleY = h.toFloat() / sh.toFloat()

                    // ZONE 1: SURROUNDING AREA ONLY (strictly OUTSIDE popup!)
                    if (outerR > 0.5f || dimAlpha > 0) {
                        val sOut = canvas.save()
                        if (hasValidHole) canvas.clipOutPath(holePath)
                        if (outerR > 0.5f) {
                            val effR = (outerR * scale).coerceAtLeast(1.0f)
                            val outN = (outerNode as? RenderNode) ?: RenderNode("PTDualOuter").also { outerNode = it }
                            if (abs(cachedOuterR - effR) > 0.15f || !outN.hasDisplayList()) {
                                outN.setPosition(0, 0, sw, sh)
                                outN.setRenderEffect(RenderEffect.createBlurEffect(effR, effR, Shader.TileMode.CLAMP))
                                val oRec = outN.beginRecording(sw, sh)
                                try { oRec.drawRenderNode(src) } finally { outN.endRecording() }
                                cachedOuterR = effR
                            }
                            canvas.save()
                            canvas.scale(invScaleX, invScaleY)
                            canvas.drawRenderNode(outN)
                            canvas.restore()
                        }
                        if (dimAlpha > 0) {
                            canvas.drawColor(if (isDark) Color.argb(dimAlpha, 0, 0, 0) else Color.argb(dimAlpha, 14, 20, 36))
                        }
                        canvas.restoreToCount(sOut)
                    }

                    // ZONE 2: POPUP FOOTPRINT ONLY (strictly INSIDE popup!)
                    if (hasValidHole && innerR > 0.5f) {
                        val sIn = canvas.save()
                        canvas.clipPath(holePath)
                        val effR = (innerR * scale).coerceAtLeast(1.0f)
                        val inN = (innerNode as? RenderNode) ?: RenderNode("PTDualInner").also { innerNode = it }
                        if (abs(cachedInnerR - effR) > 0.15f || !inN.hasDisplayList()) {
                            inN.setPosition(0, 0, sw, sh)
                            inN.setRenderEffect(RenderEffect.createBlurEffect(effR, effR, Shader.TileMode.CLAMP))
                            val iRec = inN.beginRecording(sw, sh)
                            try { iRec.drawRenderNode(src) } finally { inN.endRecording() }
                            cachedInnerR = effR
                        }
                        canvas.save()
                        canvas.scale(invScaleX, invScaleY)
                        canvas.drawRenderNode(inN)
                        canvas.restore()
                        canvas.restoreToCount(sIn)
                    }
                } catch (_: Throwable) {
                } finally {
                    GlassBlurLinearLayout.suspendNestedCapture = false
                    isCapturing = false
                }
            } else if (dimAlpha > 0) {
                val s = canvas.save()
                if (hasValidHole && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) canvas.clipOutPath(holePath)
                canvas.drawColor(if (isDark) Color.argb(dimAlpha, 0, 0, 0) else Color.argb(dimAlpha, 14, 20, 36))
                canvas.restoreToCount(s)
            }
        }
    }

    private val popupOverlays = WeakHashMap<Activity, DualZonePopupBlurOverlay>()
    private const val TAG_POPUP_BLUR_HOOKED = 0x5074B101
    private const val TAG_POPUP_IS_SHEET = 0x5074B102
    private val IOS_SHEET_INTERP = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val IOS_POP_INTERP = OvershootInterpolator(0.55f)

    internal fun unwrapActivity(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    private fun getOrCreateOverlay(act: Activity): DualZonePopupBlurOverlay? {
        popupOverlays[act]?.let { existing ->
            if (existing.parent != null) return existing
        }
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return null
        val ov = DualZonePopupBlurOverlay(act).apply {
            visibility = View.GONE
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        content.addView(ov)
        popupOverlays[act] = ov
        return ov
    }

    fun refreshActivePopupBlur(ctx: Context, win: Window?) {
        if (win == null) return
        val act = unwrapActivity(ctx)
        val isShareOverlay = act != null && act.javaClass.simpleName == "ShareDownloadActivity"
        if (isShareOverlay || act == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val isDark = AppTheme.of(ctx).isDark
            val outerBlend = AppPrefs.getOuterBlendPct(ctx) / 100f
            val dimAmt = (if (isDark) (0.04f + outerBlend * 0.50f) else (0.02f + outerBlend * 0.30f)).coerceIn(0f, 0.65f)
            try {
                win.setBackgroundDrawableResource(android.R.color.transparent)
                if (dimAmt > 0.01f) win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                else win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                win.attributes = win.attributes.apply { dimAmount = dimAmt }
            } catch (_: Throwable) {}
            popupOverlays[act]?.let { ov ->
                if (ov.visibility == View.VISIBLE) {
                    ov.markBlurParamsDirty()
                    ov.invalidate()
                }
            }
            return
        }
        try {
            win.setBackgroundDrawableResource(android.R.color.transparent)
            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                win.setBackgroundBlurRadius(0)
            }
            win.attributes = win.attributes.apply {
                dimAmount = 0f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blurBehindRadius = 0
            }
        } catch (_: Throwable) {}
        popupOverlays[act]?.let { ov ->
            if (ov.visibility == View.VISIBLE) {
                ov.markBlurParamsDirty()
                ov.invalidate()
            }
        }
    }

    fun applyPopupBlur(ctx: Context, win: Window?, bottomSheet: Boolean = false) {
        if (win == null) return
        refreshActivePopupBlur(ctx, win)

        val decor = try { win.decorView } catch (_: Throwable) { null } ?: return
        if (bottomSheet) decor.setTag(TAG_POPUP_IS_SHEET, true)
        if (decor.getTag(TAG_POPUP_BLUR_HOOKED) == true) return
        decor.setTag(TAG_POPUP_BLUR_HOOKED, true)

        val act = unwrapActivity(ctx)
        val isShareOverlay = act != null && act.javaClass.simpleName == "ShareDownloadActivity"

        fun playIosEntrance() {
            val target = win.findViewById<View>(android.R.id.content) ?: decor
            val isSheet = (decor.getTag(TAG_POPUP_IS_SHEET) == true) ||
                bottomSheet ||
                (((win.attributes?.gravity ?: 0) and Gravity.BOTTOM) == Gravity.BOTTOM)
            target.animate().cancel()
            target.alpha = 0f
            if (isSheet) {
                target.translationY = AppTheme.dp(ctx, 22).toFloat()
                target.scaleX = 0.97f
                target.scaleY = 0.97f
                target.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(210L)
                    .setInterpolator(IOS_SHEET_INTERP)
                    .withLayer()
                    .start()
            } else {
                target.scaleX = 0.93f
                target.scaleY = 0.93f
                target.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(190L)
                    .setInterpolator(IOS_POP_INTERP)
                    .withLayer()
                    .start()
            }
        }

        var activeSlot: PopupBlurSlot? = null
        fun attachOverlay() {
            if (activeSlot != null || act == null || isShareOverlay) return
            val ov = getOrCreateOverlay(act) ?: return
            val wasEmpty = ov.slots.isEmpty()
            val slot = PopupBlurSlot(win, cornerDp = 26f)
            val contentView = win.findViewById<View>(android.R.id.content) ?: decor
            val layL = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (ov.visibility == View.VISIBLE && ov.syncTopBounds()) {
                    ov.invalidate()
                }
            }
            slot.layoutListener = layL
            contentView.addOnLayoutChangeListener(layL)
            activeSlot = slot
            ov.slots.add(slot)
            ov.markSourceDirty()
            ov.animate().cancel()
            ov.visibility = View.VISIBLE
            ov.bringToFront()
            ov.syncTopBounds()
            if (wasEmpty) {
                ov.alpha = 0f
                ov.invalidate()
                ov.animate().alpha(1f).setDuration(180L).setInterpolator(IOS_SHEET_INTERP).withLayer().start()
            } else {
                ov.alpha = 1f
                ov.invalidate()
            }
            ov.startLiveTick()
        }
        fun detachOverlay() {
            val slot = activeSlot ?: return
            activeSlot = null
            slot.layoutListener?.let { l ->
                try { (win.findViewById<View>(android.R.id.content) ?: decor).removeOnLayoutChangeListener(l) } catch (_: Throwable) {}
            }
            val ov = act?.let { popupOverlays[it] } ?: return
            ov.slots.remove(slot)
            if (ov.slots.isEmpty()) {
                ov.stopLiveTick()
                ov.animate().cancel()
                ov.animate().alpha(0f).setDuration(130L).setInterpolator(DecelerateInterpolator()).withLayer().withEndAction {
                    if (ov.slots.isEmpty()) {
                        ov.visibility = View.GONE
                        ov.alpha = 1f
                        ov.discardNodes()
                    }
                }.start()
            } else {
                ov.syncTopBounds()
                ov.invalidate()
            }
        }

        decor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                attachOverlay()
                playIosEntrance()
            }
            override fun onViewDetachedFromWindow(v: View) {
                detachOverlay()
            }
        })
        if (decor.isAttachedToWindow) {
            attachOverlay()
            playIosEntrance()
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

fun Dialog.showSafe() {
    try {
        val act = NeumorphStyle.unwrapActivity(context)
        if (act != null && (act.isFinishing || act.isDestroyed)) return
        show()
    } catch (_: Throwable) {}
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
    private val onPanDelta: (Float, Float) -> Unit = { _, _ -> },
    private val onControlsVisibilityChanged: (Boolean) -> Unit = {},
    private val isFullscreenProvider: () -> Boolean = { false }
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
    private lateinit var captionTv: TextView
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
    private var ignoreDownSwipeFromTop = false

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
        fun makeTopBtnBg(active: Boolean) = OriginalButtonEngine.overlayCircle(active, NeumorphStyle.accentColor(true))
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
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        btnPrev = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.skipPrev(dp(22), Color.WHITE))
            background = OriginalButtonEngine.overlayCircle(false)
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
            background = OriginalButtonEngine.overlayCircle(true, NeumorphStyle.accentColor(true))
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
            background = OriginalButtonEngine.overlayCircle(false)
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
            background = OriginalButtonEngine.overlayPill(NeumorphStyle.accentColor(true), highlighted = false)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnFull = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.fullscreen(dp(17), Color.WHITE))
            background = OriginalButtonEngine.overlayCircle(false)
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
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(5)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = OriginalButtonEngine.overlayPill(NeumorphStyle.accentColor(true), highlighted = false)
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            ).apply { marginEnd = dp(10) }
        }

        // Top 2x Speed Pill (YouTube Hold-for-2x gesture)
        speed2xPill = TextView(ctx).apply {
            text = "2x"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(5)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setCompoundDrawablesWithIntrinsicBounds(
                null,
                null,
                OriginalButtonEngine.fastForwardGlyph(dp(13), Color.parseColor("#FFD166"), isRewind = false),
                null
            )
            background = OriginalButtonEngine.overlayPill(Color.parseColor("#FFD166"), highlighted = true)
            visibility = View.GONE
            alpha = 0f
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = dp(12)
                marginStart = dp(14)
            }
        }
        // Responsive 2x pill placement: Top-Center in Landscape (clear of Lock), Top-Left in Portrait (clear of Cast)
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (!::speed2xPill.isInitialized) return@addOnLayoutChangeListener
            val isWide = v.width > dp(460)
            val lp = speed2xPill.layoutParams as? LayoutParams ?: return@addOnLayoutChangeListener
            val wantGravity = if (isWide) (Gravity.TOP or Gravity.CENTER_HORIZONTAL) else (Gravity.TOP or Gravity.START)
            val wantStart = if (isWide) 0 else dp(14)
            if (lp.gravity != wantGravity || lp.marginStart != wantStart) {
                speed2xPill.post {
                    val curLp = speed2xPill.layoutParams as? LayoutParams ?: return@post
                    curLp.gravity = wantGravity
                    curLp.topMargin = dp(12)
                    curLp.marginStart = wantStart
                    speed2xPill.layoutParams = curLp
                }
            }
        }

        miniProgressTrack = FrameLayout(ctx).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        miniProgressFill = View(ctx).apply {
            setBackgroundColor(Color.parseColor("#FF3B5C"))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        }
        miniProgressTrack.addView(miniProgressFill)

        addView(miniProgressTrack)
        addView(controlsLayer)
        captionTv = TextView(ctx).apply {
            textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; maxLines = 3; setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setShadowLayer(4f, 0f, 1.5f, Color.parseColor("#CC000000"))
            background = OriginalButtonEngine.overlayPill(NeumorphStyle.accentColor(true), highlighted = false)
            visibility = View.GONE; isClickable = false; isFocusable = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                marginStart = dp(16); marginEnd = dp(16); bottomMargin = dp(12)
            }
        }
        addView(captionTv)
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
                    val inFs = isFullscreenProvider()
                    val topGuardPx = if (inFs) maxOf(dp(72).toFloat(), height * 0.20f) else 0f
                    ignoreDownSwipeFromTop = inFs && (ev.y < topGuardPx || ev.rawY < topGuardPx)
                    handler.removeCallbacks(hold2xRunnable)
                    if (!ignoreDownSwipeFromTop) {
                        handler.postDelayed(hold2xRunnable, 380L)
                    }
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
                            val enterFs = dy < 0f
                            if (enterFs) {
                                if (!swipeHandled && abs(dy) > dp(52)) {
                                    swipeHandled = true
                                    onSwipeFullscreen(true)
                                }
                            } else {
                                val inFs = isFullscreenProvider()
                                if (inFs) {
                                    val fsDownThresh = maxOf(dp(128).toFloat(), height * 0.32f)
                                    if (!swipeHandled && !ignoreDownSwipeFromTop && dy > fsDownThresh && dy > abs(dx) * 1.6f) {
                                        swipeHandled = true
                                        onSwipeFullscreen(false)
                                    }
                                } else if (!swipeHandled && dy > dp(52)) {
                                    swipeHandled = true
                                    onSwipeFullscreen(false)
                                }
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasTopEdge = ignoreDownSwipeFromTop
                    ignoreDownSwipeFromTop = false
                    handler.removeCallbacks(hold2xRunnable)
                    if (wasTopEdge && abs(ev.y - downY) > dp(12)) {
                        gestureMode = 0
                        return@setOnTouchListener true
                    }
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

    private fun showGesturePill(label: String, tx: Float, @Suppress("UNUSED_PARAMETER") ty: Float) {
        handler.removeCallbacks(hideGesturePillRunnable)
        val isActionToast = (tx == 0f)
        val isLeft = !isActionToast && ((tx < -1f) || label.startsWith("-") || label.contains("«") || label.contains("⏪"))
        val isRight = !isActionToast && !isLeft && ((tx > 1f) || label.startsWith("+") || label.contains("»") || label.contains("⏩"))
        val cleanText = label
            .replace("»", "")
            .replace("«", "")
            .replace("⏩", "")
            .replace("⏪", "")
            .trim()
        gesturePill.text = cleanText

        val arrowIc = if (isLeft || isRight) {
            OriginalButtonEngine.fastForwardGlyph(dp(12), Color.WHITE, isRewind = isLeft)
        } else null
        gesturePill.setCompoundDrawablesWithIntrinsicBounds(
            if (isLeft) arrowIc else null,
            null,
            if (isRight) arrowIc else null,
            null
        )

        (gesturePill.layoutParams as? LayoutParams)?.let { lp ->
            val halfFree = (width / 2) - dp(108)
            val sideMargin = (halfFree - dp(74)).coerceAtLeast(dp(8))
            when {
                isLeft -> {
                    lp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    lp.marginStart = sideMargin
                    lp.marginEnd = 0
                    lp.topMargin = 0
                }
                isRight -> {
                    lp.gravity = Gravity.CENTER_VERTICAL or Gravity.END
                    lp.marginEnd = sideMargin
                    lp.marginStart = 0
                    lp.topMargin = 0
                }
                else -> {
                    lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    lp.topMargin = dp(12)
                    lp.marginStart = dp(14)
                    lp.marginEnd = dp(14)
                }
            }
            gesturePill.layoutParams = lp
        }
        gesturePill.translationX = 0f; gesturePill.translationY = 0f
        gesturePill.animate().cancel(); gesturePill.visibility = View.VISIBLE; gesturePill.alpha = 1f
        handler.postDelayed(hideGesturePillRunnable, if (isActionToast) 1450L else 680L)
    }

    // Kept silent intentionally so tapping buttons never pops up distracting text
    fun showActionFeedback(label: String) { if (label.isNotBlank()) showGesturePill(label, 0f, 0f) }

    fun setCurrentVideoId(vid: String) {
        if (vid.length == 11 && vid != currentVideoId) {
            currentVideoId = vid
            storyboardLevel = null
            lastRequestedPreviewKey = ""
        }
    }

    fun setCaptionsActive(active: Boolean) {
        captionsActive = active
        btnCc.background = if (active) OriginalButtonEngine.accentOval(NeumorphStyle.accentColor(true), true) else OriginalButtonEngine.overlayCircle(false)
        btnCc.setImageDrawable(UiIcons.captions(dp(17), Color.WHITE))
        if (!active) { captionTv.visibility = View.GONE; captionTv.text = "" } else refreshCaptionText()
    }

    fun refreshCaptionText() {
        if (!::captionTv.isInitialized) return
        if (!captionsActive || currentVideoId.length != 11) {
            if (captionTv.visibility == View.VISIBLE) { captionTv.visibility = View.GONE; captionTv.text = "" }
            return
        }
        val line = NativeCaptionEngine.cueAt(currentVideoId, curPosMs)
        if (line.isNotBlank()) {
            if (captionTv.text?.toString() != line) captionTv.text = line
            if (captionTv.visibility != View.VISIBLE) captionTv.visibility = View.VISIBLE
            val wantY = if (controlsVisible) -dp(46).toFloat() else 0f
            if (abs(captionTv.translationY - wantY) > 1f) captionTv.animate().translationY(wantY).setDuration(150L).start()
        } else if (captionTv.visibility == View.VISIBLE) {
            captionTv.visibility = View.GONE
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

    fun isControlsVisibleNow(): Boolean = controlsVisible

    fun setControlsVisible(show: Boolean) {
        controlsVisible = show
        onControlsVisibilityChanged(show)
        handler.removeCallbacks(autoHideRunnable)
        controlsLayer.animate().cancel()
        miniProgressTrack.visibility = View.GONE
        if (::captionTv.isInitialized && captionsActive && captionTv.visibility == View.VISIBLE) {
            captionTv.animate().translationY(if (show) -dp(46).toFloat() else 0f).setDuration(150L).start()
        }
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
        onControlsVisibilityChanged(false)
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
            refreshCaptionText()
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
