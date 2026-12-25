package com.example.playtube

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
    private val onZoomChanged: (Boolean) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var hudView: TextView? = null
    private var hideTask: Runnable? = null
    private var isZoomed = false
    private var pinching = false
    private var sentCancel = false

    private val scaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var factor = 1f
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinching = true
            factor = 1f
            onPinchStart()
            return true
        }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            factor *= detector.scaleFactor
            if (factor > 1.09f && !isZoomed) {
                isZoomed = true
                onZoomChanged(true)
                showHud("Zoomed to fill")
            } else if (factor < 0.91f && isZoomed) {
                isZoomed = false
                onZoomChanged(false)
                showHud("Original")
            }
            return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) {
            handler.postDelayed({ pinching = false; sentCancel = false }, 220L)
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
        onOpenVideo: (String) -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.barTop, p.sheetBg)).apply {
                cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), p.barStroke)
            }
        }

        val handle = View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(p.textMuted)
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        }
        root.addView(handle)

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
                    GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
                } else {
                    AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1))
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
                tv.background = if (sel) GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(p.chipSelBg) }
                else AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(11).toFloat(), dp(1))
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
                tv.background = if (sel) GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(p.chipSelBg) }
                else AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(11).toFloat(), dp(1))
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

        val scroll = ScrollView(ctx).apply {
            addView(root)
            translationY = dp(40).toFloat()
            alpha = 0f
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        scroll.animate().translationY(0f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator()).start()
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
            setPadding(dp(18), dp(14), dp(18), dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.barTop, p.sheetBg)).apply {
                cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), p.barStroke)
            }
        }
        root.addView(View(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(p.textMuted) }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })
        root.addView(TextView(ctx).apply {
            text = item.title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        })

        fun optBtn(title: String, sub: String, onClick: () -> Unit) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(14).toFloat(), dp(1))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply { text = title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary) })
            addView(TextView(ctx).apply { text = sub; textSize = 12f; setTextColor(p.textSecondary) })
            AppTheme.attachBounce(this, 0.97f)
            setOnClickListener { dialog.dismiss(); onClick() }
        }

        root.addView(optBtn("Play Next", "Play immediately after current video", onPlayNext))
        root.addView(optBtn("Add to Queue", "Play automatically in order", onAddQueue))
        root.addView(optBtn("Share Video", "Send YouTube link", onShare))

        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        root.animate().translationY(0f).alpha(1f).setDuration(165L).setInterpolator(DecelerateInterpolator()).start()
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
            setPadding(dp(18), dp(14), dp(18), dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.barTop, p.sheetBg)).apply {
                cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), p.barStroke)
            }
        }
        root.addView(View(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(p.textMuted) }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        header.addView(TextView(ctx).apply {
            text = "Up Next Queue (${queue.size})"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (queue.isNotEmpty()) {
            header.addView(TextView(ctx).apply {
                text = "Clear"; textSize = 12f; setTypeface(null, Typeface.BOLD)
                setTextColor(if (p.isDark) Color.parseColor("#FF7A7A") else Color.parseColor("#CC1F2F"))
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(if (p.isDark) Color.parseColor("#2E1A20") else Color.parseColor("#1CE62235")) }
                setOnClickListener { onClearAll(); dialog.dismiss() }
            })
        }
        root.addView(header)

        if (queue.isEmpty()) {
            root.addView(TextView(ctx).apply {
                text = "Queue is empty. Tap 3 dots (⋮) on any video to add it here."
                textSize = 13f; setTextColor(p.textSecondary); setPadding(dp(4), dp(12), dp(4), dp(12))
            })
        } else {
            queue.forEachIndexed { idx, v ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(8), dp(10))
                    background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(14).toFloat(), dp(1))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) }
                }
                row.addView(TextView(ctx).apply {
                    text = "${idx + 1}."; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                row.addView(TextView(ctx).apply {
                    text = v.title; textSize = 13f; setTextColor(p.textPrimary); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                    setOnClickListener { dialog.dismiss(); onPlayItem(idx) }
                })
                row.addView(ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(15), p.textSecondary))
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                    setOnClickListener { onRemoveItem(idx); dialog.dismiss() }
                })
                root.addView(row)
            }
        }

        val scroll = ScrollView(ctx).apply { addView(root); translationY = dp(32).toFloat(); alpha = 0f }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        scroll.animate().translationY(0f).alpha(1f).setDuration(165L).setInterpolator(DecelerateInterpolator()).start()
    }
}
