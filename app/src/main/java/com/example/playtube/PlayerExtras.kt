package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.roundToInt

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
    private val onZoomChanged: (Boolean) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var hudView: TextView? = null
    private var hideTask: Runnable? = null
    private var isZoomed = false
    private var pinching = false
    private var swipingMode = 0 // 0=none, 1=brightness, 2=volume
    private var startX = 0f
    private var startY = 0f
    private var startVal = 0f
    private var sendingCancel = false

    private val scaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var factor = 1f
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinching = true
            swipingMode = 0
            factor = 1f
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
            handler.postDelayed({ pinching = false }, 180L)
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
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#CC14141A"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = dp(26) }
        }
        container.addView(hudView)
    }

    fun showHud(msg: String) {
        val h = hudView ?: return
        h.text = msg
        h.visibility = View.VISIBLE
        h.bringToFront()
        hideTask?.let { handler.removeCallbacks(it) }
        val r = Runnable { h.visibility = View.GONE }
        hideTask = r
        handler.postDelayed(r, 1100L)
    }

    fun reset() {
        isZoomed = false
        pinching = false
        swipingMode = 0
        hudView?.visibility = View.GONE
    }

    fun onTouchEvent(ev: MotionEvent, superDispatch: (MotionEvent) -> Boolean): Boolean {
        if (sendingCancel) return false
        if (ev.pointerCount >= 2 || pinching) {
            scaleDetector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                pinching = false
            }
            return true
        }
        scaleDetector.onTouchEvent(ev)
        val dm = activity.resources.displayMetrics
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.rawX; startY = ev.rawY; swipingMode = 0
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - startX
                val dy = startY - ev.rawY
                if (swipingMode == 0 && startY > dm.heightPixels * 0.16f && startY < dm.heightPixels * 0.80f) {
                    if (abs(dy) > dp(26) && abs(dy) > abs(dx) * 1.6f) {
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        sendingCancel = true
                        superDispatch(cancel)
                        sendingCancel = false
                        cancel.recycle()
                        if (startX < dm.widthPixels * 0.5f) {
                            swipingMode = 1
                            val cur = activity.window.attributes.screenBrightness
                            startVal = if (cur < 0f) 0.5f else cur
                        } else {
                            swipingMode = 2
                            val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            startVal = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
                        }
                    }
                }
                if (swipingMode == 1) {
                    val v = (startVal + dy / (dm.heightPixels * 0.65f)).coerceIn(0.05f, 1f)
                    val lp = activity.window.attributes
                    lp.screenBrightness = v
                    activity.window.attributes = lp
                    showHud("Brightness ${(v * 100).roundToInt()}%")
                    return true
                } else if (swipingMode == 2) {
                    val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val v = (startVal + dy / (dm.heightPixels * 0.65f)).coerceIn(0f, 1f)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0)
                    showHud("Volume ${(v * 100).roundToInt()}%")
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasSwiping = swipingMode != 0
                swipingMode = 0
                if (wasSwiping) return true
            }
        }
        return false
    }
}

object PlayTubeSettingsSheet {
    fun show(
        ctx: Context,
        onSettingsChanged: () -> Unit,
        onOpenVideo: (String) -> Unit
    ) {
        fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(22))
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
                setColor(Color.parseColor("#16161C"))
            }
        }

        val handle = View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#44FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
        }
        root.addView(handle)

        fun sectionTitle(txt: String) = TextView(ctx).apply {
            text = txt
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#A5A5B4"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12); bottomMargin = dp(8)
            }
        }

        // 1. Default YouTube App Card
        val defCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#24242E"))
                setStroke(dp(1), Color.parseColor("#28FFFFFF"))
            }
            addView(TextView(ctx).apply {
                text = "Set PlayTube as Default YouTube App"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            addView(TextView(ctx).apply {
                text = "Tap here -> Supported web addresses -> Turn ON all youtube.com links"
                textSize = 12f
                setTextColor(Color.parseColor("#A8A8B6"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3)
                }
            })
            setOnClickListener {
                dialog.dismiss()
                YoutubeLinkHelper.openDefaultAppSettings(ctx)
            }
        }
        root.addView(defCard)

        // 2. Default Video Quality
        root.addView(sectionTitle("Default Video Quality"))
        val qualOpts = listOf("tiny" to "144p", "small" to "240p", "medium" to "360p", "large" to "480p", "hd720" to "720p", "auto" to "Auto")
        val qualRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val qualBtns = mutableListOf<Pair<String, TextView>>()
        fun styleQual() {
            val cur = AppPrefs.getQuality(ctx)
            qualBtns.forEach { (k, tv) ->
                val sel = k == cur
                tv.setTextColor(if (sel) Color.BLACK else Color.WHITE)
                tv.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (sel) Color.WHITE else Color.parseColor("#262630"))
                }
            }
        }
        qualOpts.forEach { (code, label) ->
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) }
                setOnClickListener {
                    AppPrefs.setQuality(ctx, code)
                    styleQual()
                    onSettingsChanged()
                }
            }
            qualBtns.add(code to tv)
            qualRow.addView(tv)
        }
        styleQual()
        root.addView(qualRow)

        // 3. Sleep Timer (Background Auto-Stop)
        root.addView(sectionTitle("Background Auto-Stop Timer"))
        val sleepOpts = listOf(30 to "30m", 60 to "1h", 120 to "2h", 300 to "5h", 0 to "Off")
        val sleepRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val sleepBtns = mutableListOf<Pair<Int, TextView>>()
        fun styleSleep() {
            val cur = AppPrefs.getSleepMinutes(ctx)
            sleepBtns.forEach { (m, tv) ->
                val sel = m == cur
                tv.setTextColor(if (sel) Color.BLACK else Color.WHITE)
                tv.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (sel) Color.WHITE else Color.parseColor("#262630"))
                }
            }
        }
        sleepOpts.forEach { (mins, label) ->
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) }
                setOnClickListener {
                    AppPrefs.setSleepMinutes(ctx, mins)
                    styleSleep()
                    onSettingsChanged()
                }
            }
            sleepBtns.add(mins to tv)
            sleepRow.addView(tv)
        }
        styleSleep()
        root.addView(sleepRow)

        // 4. Recent Watch History
        val hist = AppPrefs.getWatchHistory(ctx)
        if (hist.isNotEmpty()) {
            root.addView(sectionTitle("Recently Watched (${hist.size})"))
            val histBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            hist.take(6).forEach { v ->
                histBox.addView(TextView(ctx).apply {
                    text = "• ${v.title}"
                    textSize = 13f
                    setTextColor(Color.parseColor("#E5E5EE"))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(6), dp(7), dp(6), dp(7))
                    setOnClickListener {
                        dialog.dismiss()
                        onOpenVideo("https://m.youtube.com/watch?v=${v.id}")
                    }
                })
            }
            root.addView(histBox)
        }

        // 5. Clear History Actions
        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            }
        }
        fun actionBtn(label: String, onClick: () -> Unit) = TextView(ctx).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FF7A7A"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2A1A1E"))
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }
        btnRow.addView(actionBtn("Clear Search History") {
            AppPrefs.clearSearchHistory(ctx)
            Toast.makeText(ctx, "Search history cleared", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        })
        btnRow.addView(actionBtn("Clear Watch History") {
            AppPrefs.clearWatchHistory(ctx)
            Toast.makeText(ctx, "Watch history cleared", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        })
        root.addView(btnRow)

        val scroll = ScrollView(ctx).apply { addView(root) }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
    }
}
