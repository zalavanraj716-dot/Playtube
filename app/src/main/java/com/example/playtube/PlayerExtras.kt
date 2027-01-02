package com.example.playtube
import java.util.Locale

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import android.graphics.Outline
import android.view.ViewOutlineProvider
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Collections

object YoutubeLinkHelper {
    private val urlRegex = Regex("""https?://(?:www\.|m\.|music\.)?(?:youtube\.com|youtu\.be)/[^\s]+""", RegexOption.IGNORE_CASE)

    fun extractTarget(intent: Intent?): String? {
        if (intent == null) return null
        val raw = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { urlRegex.find(it)?.value }
            else -> null
        } ?: return null
        val uri = try { Uri.parse(raw.trim()) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (!host.contains("youtube.com") && !host.contains("youtu.be")) return null
        val path = uri.path.orEmpty()
        if (host.contains("youtu.be")) {
            val id = path.trim('/').substringBefore('/')
            if (id.length == 11) {
                val t = uri.getQueryParameter("t")
                return if (!t.isNullOrBlank()) "https://m.youtube.com/watch?v=$id&t=$t" else "https://m.youtube.com/watch?v=$id"
            }
        }
        if (path.startsWith("/shorts/")) {
            val id = path.removePrefix("/shorts/").substringBefore('/')
            if (id.isNotBlank()) return "https://m.youtube.com/shorts/$id"
        }
        if (path.startsWith("/live/")) {
            val id = path.removePrefix("/live/").substringBefore('/')
            if (id.length == 11) return "https://m.youtube.com/watch?v=$id"
        }
        if (path == "/results") {
            val q = uri.getQueryParameter("search_query")
            if (!q.isNullOrBlank()) return "SEARCH:$q"
        }
        val v = uri.getQueryParameter("v")
        if (!v.isNullOrBlank()) {
            val t = uri.getQueryParameter("t")
            return if (!t.isNullOrBlank()) "https://m.youtube.com/watch?v=$v&t=$t" else "https://m.youtube.com/watch?v=$v"
        }
        return raw.replace("www.youtube.com", "m.youtube.com").replace("music.youtube.com", "m.youtube.com")
    }

    fun openDefaultAppSettings(ctx: Context) {
        val pkgUri = Uri.parse("package:${ctx.packageName}")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri))
                return
            }
        } catch (_: Exception) {}
        try {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
        } catch (_: Exception) {
            Toast.makeText(ctx, "Settings > Apps > PlayTube > Set as default", Toast.LENGTH_LONG).show()
        }
    }
}

class FullscreenGestureController(
    private val activity: AppCompatActivity,
    private val onPinchStart: () -> Unit,
    private val onZoomChanged: (Boolean) -> Unit,
    private val onZoomLevelChanged: ((Int) -> Unit)? = null,
    private val onContinuousZoom: ((Int, Float) -> Unit)? = null
) {
    private val handler = Handler(Looper.getMainLooper())
    private var hudView: TextView? = null
    private var hideTask: Runnable? = null
    private var zoomLevel = 0 // 0=Original, 1=Fit to screen, 2=Smooth Photo-Gallery Zoom (1.05x..3.5x)
    private var zoomScale = 1f
    private var isZoomed = false
    private var pinching = false
    private var sentCancel = false

    fun currentZoomLevel(): Int = zoomLevel
    fun currentZoomScale(): Float = zoomScale

    fun resetZoom() {
        if (zoomLevel != 0 || zoomScale != 1f || isZoomed) {
            zoomLevel = 0
            zoomScale = 1f
            isZoomed = false
            onZoomChanged(false)
            onZoomLevelChanged?.invoke(0)
            onContinuousZoom?.invoke(0, 1f)
        }
    }

    private val scaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var pinchFactor = 1f
        private var enteredFitThisPinch = false

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinching = true
            pinchFactor = 1f
            enteredFitThisPinch = false
            onPinchStart()
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val sf = detector.scaleFactor.coerceIn(0.82f, 1.25f)
            pinchFactor *= sf

            if (zoomLevel == 0) {
                if (pinchFactor > 1.09f) {
                    zoomLevel = 1
                    zoomScale = 1f
                    isZoomed = true
                    enteredFitThisPinch = true
                    pinchFactor = 1f
                    onZoomChanged(true)
                    onZoomLevelChanged?.invoke(1)
                    onContinuousZoom?.invoke(1, 1f)
                    showHud("Fit to screen")
                }
                return true
            }

            if (zoomLevel == 1) {
                if (pinchFactor < 0.90f && !enteredFitThisPinch) {
                    zoomLevel = 0
                    zoomScale = 1f
                    isZoomed = false
                    pinchFactor = 1f
                    onZoomChanged(false)
                    onZoomLevelChanged?.invoke(0)
                    onContinuousZoom?.invoke(0, 1f)
                    showHud("Original")
                } else if (pinchFactor > (if (enteredFitThisPinch) 1.24f else 1.07f)) {
                    zoomLevel = 2
                    zoomScale = (1.15f * sf).coerceIn(1.12f, 3.5f)
                    isZoomed = true
                    onZoomChanged(true)
                    onZoomLevelChanged?.invoke(2)
                    onContinuousZoom?.invoke(2, zoomScale)
                    showHud(String.format(Locale.US, "Zoom %.1fx", zoomScale))
                }
                return true
            }

            // Stage 2: Continuous smooth Photo-Gallery Zoom (1.0x -> 3.5x)
            val nextScale = (zoomScale * sf).coerceIn(0.95f, 3.5f)
            if (nextScale <= 1.02f) {
                zoomLevel = 1
                zoomScale = 1f
                pinchFactor = 1f
                enteredFitThisPinch = true
                onZoomLevelChanged?.invoke(1)
                onContinuousZoom?.invoke(1, 1f)
                showHud("Fit to screen")
            } else {
                zoomScale = nextScale
                onContinuousZoom?.invoke(2, zoomScale)
                showHud(String.format(Locale.US, "Zoom %.1fx", zoomScale))
            }
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            handler.postDelayed({ pinching = false; sentCancel = false }, 180L)
        }
    })

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    fun attachHud(container: FrameLayout) {
        hudView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        hudView = TextView(activity).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            visibility = View.GONE
            elevation = dp(30).toFloat()
            background = AppTheme.glassRect(Color.parseColor("#CC222230"), Color.parseColor("#CC14141E"), Color.parseColor("#44FFFFFF"), dp(20).toFloat(), dp(1))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(24)
            }
        }
        container.addView(hudView)
    }

    fun showHud(msg: String) {
        val h = hudView ?: return
        h.text = msg
        h.alpha = 0f
        h.visibility = View.VISIBLE
        h.bringToFront()
        h.animate().alpha(1f).setDuration(120L).start()
        hideTask?.let { handler.removeCallbacks(it) }
        val r = Runnable { h.animate().alpha(0f).setDuration(160L).withEndAction { h.visibility = View.GONE }.start() }
        hideTask = r
        handler.postDelayed(r, 1100L)
    }

    fun reset() {
        isZoomed = false
        pinching = false
        sentCancel = false
        hudView?.visibility = View.GONE
    }

    fun onTouchEvent(ev: MotionEvent, superDispatch: (MotionEvent) -> Boolean): Boolean {
        if (ev.pointerCount >= 2 || pinching) {
            if (!sentCancel) {
                sentCancel = true
                onPinchStart()
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                superDispatch(cancel)
                cancel.recycle()
            }
            scaleDetector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
                sentCancel = false
            }
            return true
        }
        scaleDetector.onTouchEvent(ev)
        return false
    }
}

object PlayTubeSettingsSheet {
    fun show(
        ctx: Context,
        onThemeChanged: () -> Unit,
        onSettingsChanged: () -> Unit,
        @Suppress("UNUSED_PARAMETER") onOpenVideo: (String) -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(14))
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        fun sectionTitle(txt: String) = TextView(ctx).apply {
            text = txt
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); bottomMargin = dp(8)
            }
        }

        // 1. Appearance: Auto (Phone Quick Panel) / Dark / Light
        root.addView(sectionTitle("Appearance (Auto = Phone Quick Panel)"))
        val themeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun makeThemeBtn(mode: String, label: String): LinearLayout {
            val active = (AppPrefs.getThemeMode(ctx) == mode)
            val fg = if (active) p.chipSelText else p.textPrimary
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(11), dp(8), dp(11))
                background = if (active) {
                    NeumorphStyle.chipSelected(dp(14).toFloat(), p.isDark)
                } else {
                    NeumorphStyle.raised(dp(14).toFloat(), p.isDark)
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                addView(ImageView(ctx).apply {
                    val ic = when (mode) {
                        "dark" -> AppIcons.moon(dp(16), fg)
                        "light" -> AppIcons.sun(dp(16), fg)
                        else -> AppIcons.autoTheme(dp(16), fg)
                    }
                    setImageDrawable(ic)
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(5) }
                })
                addView(TextView(ctx).apply {
                    text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(fg)
                })
                AppTheme.attachBounce(this)
                setOnClickListener {
                    if (AppPrefs.getThemeMode(ctx) != mode) {
                        AppPrefs.setThemeMode(ctx, mode)
                        onThemeChanged()
                        dialog.dismiss()
                    }
                }
            }
        }
        themeRow.addView(makeThemeBtn("system", "Auto"))
        themeRow.addView(makeThemeBtn("dark", "Dark"))
        themeRow.addView(makeThemeBtn("light", "Light"))
        root.addView(themeRow)

        run {
            val studioEntry = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = NeumorphStyle.raised(dp(18).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            }
            val txtCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                addView(TextView(ctx).apply { text = "Liquid Glass & Blur Studio"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary) })
                addView(TextView(ctx).apply {
                    text = "Crystal Glass, Shine, Blur, Blend & Original Auto"
                    textSize = 11.5f; setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
                })
            }
            val modeBadge = TextView(ctx).apply {
                text = if (AppPrefs.isAutoLiquidGlass(ctx)) "Original Auto ›" else "Custom ›"
                textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(NeumorphStyle.accentColor(p.isDark))
                setPadding(dp(10), dp(5), dp(10), dp(5)); background = NeumorphStyle.chipSelected(dp(99).toFloat(), p.isDark)
            }
            studioEntry.addView(txtCol); studioEntry.addView(modeBadge)
            AppTheme.attachBounce(studioEntry, 0.96f)
            studioEntry.setOnClickListener {
                LiquidGlassStudioSheet.show(ctx, onGlassChanged = {
                    modeBadge.text = if (AppPrefs.isAutoLiquidGlass(ctx)) "Original Auto ›" else "Custom ›"
                    NeumorphStyle.refreshActivePopupBlur(ctx, dialog.window)
                    root.invalidate(); onThemeChanged()
                })
            }
            root.addView(studioEntry)
        }

        // 2. Default YouTube App Card
        val defCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(16).toFloat(), dp(1))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
            addView(TextView(ctx).apply {
                text = "Set PlayTube as Default YouTube App"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            addView(TextView(ctx).apply {
                text = "Tap -> Supported web addresses -> Turn ON youtube.com links"
                textSize = 12f
                setTextColor(p.textSecondary)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
            })
            AppTheme.attachBounce(this, 0.96f)
            setOnClickListener {
                dialog.dismiss()
                YoutubeLinkHelper.openDefaultAppSettings(ctx)
            }
        }
        root.addView(defCard)

        // 3. Default Video Quality
        root.addView(sectionTitle("Default Video Quality"))
        val qualOpts = listOf("tiny" to "144p", "small" to "240p", "medium" to "360p", "large" to "480p", "hd720" to "720p", "auto" to "Auto")
        val qualRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val qualBtns = mutableListOf<Pair<String, TextView>>()
        fun styleQual() {
            val cur = AppPrefs.getQuality(ctx)
            qualBtns.forEach { (k, tv) ->
                val sel = k == cur
                tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
                tv.background = if (sel) NeumorphStyle.chipSelected(dp(11).toFloat(), p.isDark)
                else NeumorphStyle.raised(dp(11).toFloat(), p.isDark)
            }
        }
        qualOpts.forEach { (code, label) ->
            val tv = TextView(ctx).apply {
                text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setPadding(dp(6), dp(8), dp(6), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) }
                AppTheme.attachBounce(this)
                setOnClickListener { AppPrefs.setQuality(ctx, code); styleQual(); onSettingsChanged() }
            }
            qualBtns.add(code to tv); qualRow.addView(tv)
        }
        styleQual()
        root.addView(qualRow)

        // 4. Sleep Timer
        root.addView(sectionTitle("Background Auto-Stop Timer"))
        val sleepOpts = listOf(30 to "30m", 60 to "1h", 120 to "2h", 300 to "5h", 0 to "Off")
        val sleepRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val sleepBtns = mutableListOf<Pair<Int, TextView>>()
        fun styleSleep() {
            val cur = AppPrefs.getSleepMinutes(ctx)
            sleepBtns.forEach { (m, tv) ->
                val sel = m == cur
                tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
                tv.background = if (sel) NeumorphStyle.chipSelected(dp(11).toFloat(), p.isDark)
                else NeumorphStyle.raised(dp(11).toFloat(), p.isDark)
            }
        }
        sleepOpts.forEach { (mins, label) ->
            val tv = TextView(ctx).apply {
                text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setPadding(dp(6), dp(8), dp(6), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) }
                AppTheme.attachBounce(this)
                setOnClickListener { AppPrefs.setSleepMinutes(ctx, mins); styleSleep(); onSettingsChanged() }
            }
            sleepBtns.add(mins to tv); sleepRow.addView(tv)
        }
        styleSleep()
        root.addView(sleepRow)

        // 5. Touch Ripple Sound ON/OFF
        run {
            val tp = AppTheme.of(ctx)
            fun tdp(v: Int) = AppTheme.dp(ctx, v)
            val sndHdr = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = tdp(12); bottomMargin = tdp(6) }
            }
            sndHdr.addView(android.widget.ImageView(ctx).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setImageDrawable(AudioOutputSheet.icon(tdp(15), tp.textSecondary))
                layoutParams = android.widget.LinearLayout.LayoutParams(tdp(17), tdp(17)).apply { marginEnd = tdp(6) }
            })
            sndHdr.addView(android.widget.TextView(ctx).apply {
                text = "Touch Ripple Sound"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(tp.textSecondary)
            })
            root.addView(sndHdr)

            val sndRow = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
            }
            val btnOn = IconPillButton(ctx, "Sound ON") {}
            val btnOff = IconPillButton(ctx, "Sound OFF") {}
            btnOn.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = tdp(8) }
            btnOff.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            btnOn.gravity = android.view.Gravity.CENTER
            btnOff.gravity = android.view.Gravity.CENTER

            fun refreshSoundBtns() {
                val on = AppPrefs.isTouchSoundEnabled(ctx)
                val onBg = if (on) NeumorphStyle.chipSelected(tdp(14).toFloat(), tp.isDark)
                    else NeumorphStyle.raised(tdp(14).toFloat(), tp.isDark)
                val offBg = if (!on) NeumorphStyle.chipSelected(tdp(14).toFloat(), tp.isDark)
                    else NeumorphStyle.raised(tdp(14).toFloat(), tp.isDark)
                val onFg = if (on) tp.chipSelText else tp.textPrimary
                val offFg = if (!on) tp.chipSelText else tp.textPrimary
                btnOn.update(AudioOutputSheet.icon(tdp(14), onFg), "Sound ON", onFg, onBg)
                btnOff.update(UiIcons.muteSpeaker(tdp(14), offFg), "Sound OFF", offFg, offBg)
            }
            btnOn.setOnClickListener {
                AppPrefs.setTouchSoundEnabled(ctx, true); TouchSoundEngine.play(ctx, TouchSoundEngine.SoundType.TOGGLE_ON, force = true)
                refreshSoundBtns()
            }
            btnOff.setOnClickListener {
                AppPrefs.setTouchSoundEnabled(ctx, false)
                refreshSoundBtns()
            }
            refreshSoundBtns()
            sndRow.addView(btnOn)
            sndRow.addView(btnOff)
            root.addView(sndRow)

            // 6. Smart Feed Reset Option
            val feedHdr = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = tdp(12); bottomMargin = tdp(6) }
            }
            feedHdr.addView(android.widget.ImageView(ctx).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setImageDrawable(ExtraIcons.refresh(tdp(15), tp.textSecondary))
                layoutParams = android.widget.LinearLayout.LayoutParams(tdp(17), tdp(17)).apply { marginEnd = tdp(6) }
            })
            feedHdr.addView(android.widget.TextView(ctx).apply {
                text = "Home Feed Preferences"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(tp.textSecondary)
            })
            root.addView(feedHdr)

            val btnResetFeed = IconPillButton(ctx, "Reset Home Feed") {
                FeedPersonalizer.reset(ctx)
                android.widget.Toast.makeText(ctx, "Feed reset! Refreshing fresh videos...", android.widget.Toast.LENGTH_SHORT).show()
                onSettingsChanged()
            }.apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                )
                update(
                    ExtraIcons.refresh(tdp(14), tp.textPrimary),
                    "Reset Home Feed",
                    tp.textPrimary,
                    NeumorphStyle.raised(tdp(14).toFloat(), tp.isDark)
                )
            }
            root.addView(btnResetFeed)
        }

        // 6. Search History Save ON/OFF + Clear + Unblock Feed
        run {
            val sp = AppTheme.of(ctx)
            fun sdp(v: Int) = AppTheme.dp(ctx, v)
            val accent = NeumorphStyle.accentColor(sp.isDark)

            val histHdr = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = sdp(12); bottomMargin = sdp(6) }
            }
            histHdr.addView(android.widget.ImageView(ctx).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.history(sdp(15), sp.textSecondary))
                layoutParams = android.widget.LinearLayout.LayoutParams(sdp(17), sdp(17)).apply { marginEnd = sdp(6) }
            })
            histHdr.addView(android.widget.TextView(ctx).apply {
                text = "Save Search History"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(sp.textSecondary)
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val btnClearHist = android.widget.TextView(ctx).apply {
                text = "Clear"
                textSize = 11f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(android.graphics.Color.parseColor("#EF4444"))
                setPadding(sdp(10), sdp(4), sdp(10), sdp(4))
                background = NeumorphStyle.raised(sdp(10).toFloat(), sp.isDark)
                AppTheme.attachBounce(this)
                setOnClickListener {
                    SearchHistoryStore.clear(ctx)
                    Toast.makeText(ctx, "Search history cleared", Toast.LENGTH_SHORT).show()
                }
            }
            histHdr.addView(btnClearHist)
            root.addView(histHdr)

            val histRow = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
            }
            val btnHistOn = IconPillButton(ctx, "Save ON") {}
            val btnHistOff = IconPillButton(ctx, "Save OFF") {}
            btnHistOn.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = sdp(8) }
            btnHistOff.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            btnHistOn.gravity = android.view.Gravity.CENTER
            btnHistOff.gravity = android.view.Gravity.CENTER

            fun refreshHistBtns() {
                val on = AppPrefs.isSaveSearchHistoryEnabled(ctx)
                btnHistOn.update(
                    AppIcons.history(sdp(14), if (on) accent else sp.textPrimary),
                    "Save ON",
                    if (on) accent else sp.textPrimary,
                    if (on) NeumorphStyle.chipSelected(sdp(14).toFloat(), sp.isDark) else NeumorphStyle.raised(sdp(14).toFloat(), sp.isDark)
                )
                btnHistOff.update(
                    AppIcons.close(sdp(13), if (!on) accent else sp.textPrimary),
                    "Save OFF",
                    if (!on) accent else sp.textPrimary,
                    if (!on) NeumorphStyle.chipSelected(sdp(14).toFloat(), sp.isDark) else NeumorphStyle.raised(sdp(14).toFloat(), sp.isDark)
                )
            }
            btnHistOn.setOnClickListener {
                AppPrefs.setSaveSearchHistoryEnabled(ctx, true)
                refreshHistBtns()
            }
            btnHistOff.setOnClickListener {
                AppPrefs.setSaveSearchHistoryEnabled(ctx, false)
                SearchHistoryStore.clear(ctx)
                refreshHistBtns()
            }
            refreshHistBtns()
            histRow.addView(btnHistOn); histRow.addView(btnHistOff)
            root.addView(histRow)

            // Blocked Videos / Similar Topics Reset Pill
            val blkCount = BlockedContentStore.blockedCount(ctx)
            if (blkCount > 0) {
                val btnUnblock = IconPillButton(ctx, "Unblock All ($blkCount)") {}
                btnUnblock.layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = sdp(10) }
                btnUnblock.gravity = android.view.Gravity.CENTER
                btnUnblock.update(
                    AppIcons.close(sdp(13), android.graphics.Color.parseColor("#EF4444")),
                    "Unblock Hidden Videos & Topics ($blkCount)",
                    sp.textPrimary,
                    NeumorphStyle.raised(sdp(14).toFloat(), sp.isDark)
                )
                btnUnblock.setOnClickListener {
                    BlockedContentStore.clearAllBlocks(ctx)
                    btnUnblock.visibility = android.view.View.GONE
                    Toast.makeText(ctx, "All blocked videos & topics cleared", Toast.LENGTH_SHORT).show()
                    onSettingsChanged()
                }
                root.addView(btnUnblock)
            }
        }

        // 7. Background Battery Optimization & App Permissions
        run {
            val bp = AppTheme.of(ctx)
            fun bdp(v: Int) = AppTheme.dp(ctx, v)
            val accent = NeumorphStyle.accentColor(bp.isDark)

            val bgHdr = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = bdp(12); bottomMargin = bdp(6) }
            }
            bgHdr.addView(android.widget.TextView(ctx).apply {
                text = "Background & Permissions"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(bp.textSecondary)
            })
            root.addView(bgHdr)

            val bgRow = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
            }
            val batOk = AppPermissionsManager.isBatteryUnrestricted(ctx)
            val permOk = AppPermissionsManager.allCorePermissionsGranted(ctx)

            val btnBat = IconPillButton(ctx, if (batOk) "Battery: Unrestricted" else "Allow Background") {
                AppPermissionsManager.requestBatteryUnrestrictedDirect(ctx)
                dialog.dismiss()
            }.apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = bdp(8) }
                update(
                    UiIcons.shieldCheck(bdp(15), if (batOk) android.graphics.Color.parseColor("#10B981") else accent),
                    if (batOk) "Battery OK" else "Allow Background",
                    if (batOk) android.graphics.Color.parseColor("#10B981") else accent,
                    if (batOk) NeumorphStyle.chipSelected(bdp(16).toFloat(), bp.isDark) else NeumorphStyle.raised(bdp(16).toFloat(), bp.isDark)
                )
            }

            val btnPerms = IconPillButton(ctx, if (permOk) "Permissions OK" else "Allow Permissions") {
                val act = ctx as? android.app.Activity
                if (act != null && AppPermissionsManager.requestMissingRuntimePermissions(act)) {
                    dialog.dismiss()
                } else {
                    AppPermissionsManager.openAppPermissionSettings(ctx)
                    dialog.dismiss()
                }
            }.apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                val okGreen = if (bp.isDark) android.graphics.Color.parseColor("#30D158") else android.graphics.Color.parseColor("#15803D")
                update(
                    AppIcons.settings(bdp(15), if (permOk) okGreen else bp.textPrimary),
                    if (permOk) "Permissions OK" else "Permissions",
                    if (permOk) okGreen else bp.textPrimary,
                    if (permOk) NeumorphStyle.chipSelected(bdp(16).toFloat(), bp.isDark) else NeumorphStyle.raised(bdp(16).toFloat(), bp.isDark)
                )
            }
            bgRow.addView(btnBat); bgRow.addView(btnPerms)
            root.addView(bgRow)
        }

        val maxSheetH = UiIcons.compactDialogMaxHeight(ctx)
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxSheetH, MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(26).toFloat(), dp(1), p.isDark)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat()) }
            }
            clipToOutline = true
            addView(root)
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            UiIcons.applyDialogPosition(ctx, this)
        }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
    }
}

object LiquidGlassStudioSheet {
    fun show(ctx: Context, onGlassChanged: () -> Unit) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setPadding(dp(15), dp(10), dp(15), dp(16))
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        hdr.addView(TextView(ctx).apply { text = "Liquid Glass Studio"; textSize = 15.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        hdr.addView(TextView(ctx).apply {
            text = "Done"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(NeumorphStyle.accentColor(p.isDark))
            setPadding(dp(13), dp(6), dp(13), dp(6)); background = NeumorphStyle.chipSelected(dp(99).toFloat(), p.isDark)
            AppTheme.attachBounce(this); setOnClickListener { dialog.dismiss() }
        })
        root.addView(hdr)

        var anyChanged = false
        val sliderRefs = mutableListOf<Pair<PremiumThickSlider, TextView>>()
        lateinit var autoSwitch: SquashToggleSwitch
        lateinit var autoSubTv: TextView

        fun invalidateAll(v: View) { v.invalidate(); if (v is ViewGroup) for (i in 0 until v.childCount) invalidateAll(v.getChildAt(i)) }
        fun applyLive(reblur: Boolean, redrawGlass: Boolean) {
            anyChanged = true
            if (reblur) NeumorphStyle.refreshActivePopupBlur(ctx, dialog.window)
            if (redrawGlass) dialog.window?.decorView?.let { invalidateAll(it) }
        }

        val autoCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(11), dp(12), dp(11)); background = NeumorphStyle.raised(dp(18).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val autoTxt = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
            addView(TextView(ctx).apply { text = "Original Liquid Glass (Default)"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary) })
            autoSubTv = TextView(ctx).apply {
                text = if (AppPrefs.isAutoLiquidGlass(ctx)) "Default ON — Original Crystal Lens, Shine & Optics" else "Custom mode — Turn ON for Default Original Liquid Glass"
                textSize = 10.5f; setTextColor(p.textSecondary)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
            }
            addView(autoSubTv)
        }
        autoSwitch = SquashToggleSwitch(ctx).apply {
            setChecked(AppPrefs.isAutoLiquidGlass(ctx), animate = false)
            onToggled = { on ->
                AppPrefs.setAutoLiquidGlass(ctx, on)
                if (on) {
                    val defs = listOf(AppPrefs.DEF_CRYSTAL_GLASS, AppPrefs.DEF_GLASS_SHINE, AppPrefs.DEF_INNER_BLUR, AppPrefs.DEF_OUTER_BLUR, AppPrefs.DEF_GLASS_BLEND, AppPrefs.DEF_OUTER_BLEND)
                    sliderRefs.forEachIndexed { idx, (sl, lbl) -> val v = defs[idx]; sl.progress = v; lbl.text = "$v%" }
                    autoSubTv.text = "Default ON — Original Crystal Lens, Shine & Optics"
                    applyLive(reblur = true, redrawGlass = true)
                } else { autoSubTv.text = "Custom mode — Adjust any slider below" }
            }
        }
        autoCard.addView(autoTxt); autoCard.addView(autoSwitch); root.addView(autoCard)

        val slidersCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setPadding(dp(13), dp(10), dp(13), dp(8)); background = NeumorphStyle.raised(dp(20).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun addControlSlider(label: String, initVal: Int, reblur: Boolean, redrawGlass: Boolean, onChange: (Int) -> Unit) {
            val r = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) } }
            val topR = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val valTv = TextView(ctx).apply { text = "$initVal%"; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(NeumorphStyle.accentColor(p.isDark)) }
            topR.addView(TextView(ctx).apply { text = label; textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            topR.addView(valTv)
            val sl = PremiumThickSlider(ctx).apply {
                maxValue = 100; progress = initVal; isDarkTheme = p.isDark; valueFormatter = { v -> "$v%" }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30))
                onValueChanged = { v, fromUser ->
                    if (fromUser) {
                        valTv.text = "$v%"
                        if (autoSwitch.checked) { autoSwitch.setChecked(false, animate = true); autoSubTv.text = "Custom mode — Turn ON for Default Original Liquid Glass" }
                        onChange(v); applyLive(reblur, redrawGlass)
                    }
                }
            }
            sliderRefs.add(sl to valTv); r.addView(topR); r.addView(sl); slidersCard.addView(r)
        }
        addControlSlider("Crystal Liquid Glass (Lens & Edge)", AppPrefs.getCrystalGlassPct(ctx), reblur = true, redrawGlass = true) { AppPrefs.setCrystalGlassPct(ctx, it) }
        addControlSlider("Glass Shine & Rim (Glow)", AppPrefs.getGlassShinePct(ctx), reblur = false, redrawGlass = true) { AppPrefs.setGlassShinePct(ctx, it) }
        addControlSlider("Inner Blur (Popup / Tab)", AppPrefs.getInnerBlurPct(ctx), reblur = true, redrawGlass = false) { AppPrefs.setInnerBlurPct(ctx, it) }
        addControlSlider("Outer Blur (Surrounding)", AppPrefs.getOuterBlurPct(ctx), reblur = true, redrawGlass = false) { AppPrefs.setOuterBlurPct(ctx, it) }
        addControlSlider("Glass Blend (Clear / Frost)", AppPrefs.getGlassBlendPct(ctx), reblur = false, redrawGlass = true) { AppPrefs.setGlassBlendPct(ctx, it) }
        addControlSlider("Outer Blend (Backdrop Dim)", AppPrefs.getOuterBlendPct(ctx), reblur = true, redrawGlass = false) { AppPrefs.setOuterBlendPct(ctx, it) }
        root.addView(slidersCard)

        val maxH = UiIcons.compactDialogMaxHeight(ctx)
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) { super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)) }
        }.apply {
            isVerticalScrollBarEnabled = false
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(26).toFloat(), dp(1), p.isDark)
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat()) } }
            clipToOutline = true; addView(root)
        }
        dialog.setOnDismissListener { if (anyChanged) onGlassChanged() }
        dialog.setContentView(scroll)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.showSafe()
    }
}

object VideoOptionsSheet {
    fun show(
        ctx: Context,
        item: VideoItem,
        onPlayNext: () -> Unit,
        onAddQueue: () -> Unit,
        onShare: () -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(20))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(28).toFloat(), dp(1), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        root.addView(TextView(ctx).apply {
            text = item.title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        })

        fun optBtn(title: String, sub: String, onClick: () -> Unit) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply { text = title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary) })
            addView(TextView(ctx).apply { text = sub; textSize = 12f; setTextColor(p.textSecondary) })
            AppTheme.attachBounce(this, 0.97f)
            setOnClickListener { dialog.dismiss(); onClick() }
        }

        root.addView(optBtn("Play Next", "Play immediately after current video", onPlayNext))
        root.addView(optBtn("Add to Queue", "Play automatically in order", onAddQueue))
        root.addView(optBtn("Share Video", "Send YouTube link", onShare))

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            UiIcons.applyDialogPosition(ctx, this)
        }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
    }
}

object QueueSheet {
    fun show(
        ctx: Context,
        queue: MutableList<VideoItem>,
        onPlayItem: (Int) -> Unit,
        onRemoveItem: (Int) -> Unit,
        onClearAll: () -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(22))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(28).toFloat(), dp(1), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val titleTv = TextView(ctx).apply {
            text = "Up Next Queue (${queue.size})"; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleTv)
        if (queue.isNotEmpty()) {
            header.addView(TextView(ctx).apply {
                text = "Clear"; textSize = 13f; setTypeface(null, Typeface.BOLD)
                setTextColor(if (p.isDark) Color.parseColor("#FF7A7A") else Color.parseColor("#CC1F2F"))
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply { cornerRadius = dp(99).toFloat(); setColor(if (p.isDark) Color.parseColor("#2E1A20") else Color.parseColor("#1CE62235")) }
                AppTheme.attachBounce(this)
                setOnClickListener { onClearAll(); dialog.dismiss() }
            })
        }
        root.addView(header)

        if (queue.isEmpty()) {
            root.addView(TextView(ctx).apply {
                text = "Queue is empty. Tap 3 dots (⋮) on any video to add it here."
                textSize = 14f; setTextColor(p.textSecondary); setPadding(dp(4), dp(16), dp(4), dp(16))
            })
        } else {
            root.addView(TextView(ctx).apply {
                text = "ગીતને દબાવીને ઉપર-નીચે સ્વાઈપ કરીને ક્રમ બદલો"
                textSize = 11.5f; setTextColor(p.textMuted)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
            })

            lateinit var touchHelper: ItemTouchHelper
            class QVH(
                val row: LinearLayout,
                val dragHandle: TextView,
                val thumb: ImageView,
                val title: TextView,
                val sub: TextView,
                val btnRemove: ImageView
            ) : RecyclerView.ViewHolder(row)

            val adapter = object : RecyclerView.Adapter<QVH>() {
                override fun getItemCount(): Int = queue.size

                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QVH {
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(10), dp(12), dp(8), dp(12))
                        background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(16).toFloat(), dp(1))
                        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(9)
                        }
                    }
                    val dragHandle = TextView(ctx).apply {
                        text = "≡"; textSize = 22f; setTextColor(p.textMuted); gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(dp(30), dp(44)).apply { marginEnd = dp(8) }
                    }
                    val thumb = ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(p.avatarBg)
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: Outline) {
                                outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                            }
                        }
                        clipToOutline = true
                        layoutParams = LinearLayout.LayoutParams(dp(86), dp(50)).apply { marginEnd = dp(12) }
                    }
                    val textCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                    }
                    val title = TextView(ctx).apply {
                        textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                        maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    }
                    val sub = TextView(ctx).apply {
                        textSize = 12f; setTextColor(p.textSecondary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
                    }
                    textCol.addView(title); textCol.addView(sub)

                    val btnRemove = ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER
                        setImageDrawable(AppIcons.close(dp(18), p.textSecondary))
                        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                        AppTheme.attachBounce(this)
                    }

                    row.addView(dragHandle); row.addView(thumb); row.addView(textCol); row.addView(btnRemove)
                    return QVH(row, dragHandle, thumb, title, sub, btnRemove)
                }

                override fun onBindViewHolder(holder: QVH, position: Int) {
                    val v = queue[position]
                    holder.title.text = v.title
                    holder.sub.text = "#${position + 1} • ${v.channel.ifBlank { "YouTube" }}"
                    ThumbLoader.load("https://i.ytimg.com/vi/${v.id}/mqdefault.jpg", holder.thumb)

                    holder.dragHandle.setOnTouchListener { _, ev ->
                        if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchHelper.startDrag(holder)
                        false
                    }
                    val playClick = View.OnClickListener {
                        val idx = holder.bindingAdapterPosition
                        if (idx in queue.indices) {
                            dialog.dismiss()
                            onPlayItem(idx)
                        }
                    }
                    holder.thumb.setOnClickListener(playClick)
                    holder.title.setOnClickListener(playClick)
                    holder.sub.setOnClickListener(playClick)

                    holder.btnRemove.setOnClickListener {
                        val idx = holder.bindingAdapterPosition
                        if (idx in queue.indices) {
                            onRemoveItem(idx)
                            notifyItemRemoved(idx)
                            notifyItemRangeChanged(idx, queue.size - idx)
                            titleTv.text = "Up Next Queue (${queue.size})"
                            if (queue.isEmpty()) dialog.dismiss()
                        }
                    }
                }
            }

            val recycler = RecyclerView(ctx).apply {
                layoutManager = LinearLayoutManager(ctx)
                this.adapter = adapter
                isNestedScrollingEnabled = true
                val maxH = (ctx.resources.displayMetrics.heightPixels * 0.56f).toInt()
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH)
            }

            touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
                override fun isLongPressDragEnabled(): Boolean = true
                override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                    val from = vh.bindingAdapterPosition
                    val to = target.bindingAdapterPosition
                    if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION) {
                        Collections.swap(queue, from, to)
                        adapter.notifyItemMoved(from, to)
                        return true
                    }
                    return false
                }
                override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
                override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                    super.onSelectedChanged(vh, actionState)
                    if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                        vh?.itemView?.animate()?.scaleX(1.03f)?.scaleY(1.03f)?.alpha(0.92f)?.setDuration(120L)?.withLayer()?.start()
                    }
                }
                override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                    super.clearView(rv, vh)
                    vh.itemView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120L).withLayer().start()
                    adapter.notifyDataSetChanged()
                }
            })
            touchHelper.attachToRecyclerView(recycler)
            root.addView(recycler)
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            UiIcons.applyDialogPosition(ctx, this)
        }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
    }
}
