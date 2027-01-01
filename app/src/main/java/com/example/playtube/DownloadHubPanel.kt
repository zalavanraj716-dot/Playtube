package com.example.playtube
import android.view.inputmethod.InputMethodManager
import android.os.SystemClock
import androidx.core.content.FileProvider

import android.app.Dialog
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

// Circular Progress Ring Button under Video Player (live 0%->100% ring)
class CircularDownloadButton(ctx: Context) : FrameLayout(ctx) {
    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val density = ctx.resources.displayMetrics.density
    private val iconView: ImageView
    private val ringView: RingOverlayView

    private var activeDownload = false
    private var progressPct = 0

    init {
        iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        ringView = RingOverlayView(ctx).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        addView(iconView)
        addView(ringView)
        AppTheme.attachBounce(this)
        applyTheme()
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        background = NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(this, 3f, p.isDark)
        iconView.setImageDrawable(UiIcons.download(dp(18), p.textPrimary))
        ringView.isDarkTheme = p.isDark
        ringView.invalidate()
    }

    fun setProgressState(active: Boolean, percent: Int) {
        activeDownload = active
        progressPct = percent.coerceIn(0, 100)
        iconView.visibility = if (active) View.INVISIBLE else View.VISIBLE
        ringView.visibility = if (active) View.VISIBLE else View.GONE
        ringView.progress = progressPct
        ringView.invalidate()
    }

    private inner class RingOverlayView(c: Context) : View(c) {
        var progress = 0
        var isDarkTheme = true
        private val rect = RectF()
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * density
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.0f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = 9.5f * density
        }
        private var sweep: SweepGradient? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                sweep = SweepGradient(
                    w / 2f, h / 2f,
                    intArrayOf(Color.parseColor("#FF4D6D"), Color.parseColor("#8B5CF6"), Color.parseColor("#38BDF8"), Color.parseColor("#FF4D6D")),
                    null
                )
                arcPaint.shader = sweep
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            if (sweep == null) {
                sweep = SweepGradient(
                    w / 2f, h / 2f,
                    intArrayOf(Color.parseColor("#FF4D6D"), Color.parseColor("#8B5CF6"), Color.parseColor("#38BDF8"), Color.parseColor("#FF4D6D")),
                    null
                )
                arcPaint.shader = sweep
            }
            val inset = 5.5f * density
            rect.set(inset, inset, w - inset, h - inset)
            trackPaint.color = if (isDarkTheme) Color.parseColor("#30FFFFFF") else Color.parseColor("#241E2B4A")
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)

            if (progress <= 0) {
                val spinAngle = ((android.os.SystemClock.uptimeMillis() % 1100L) / 1100f) * 360f
                canvas.drawArc(rect, spinAngle - 90f, 95f, false, arcPaint)
                if (visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
            } else {
                val sweepAngle = (360f * progress / 100f).coerceAtLeast(12f)
                canvas.drawArc(rect, -90f, sweepAngle, false, arcPaint)
            }

            textPaint.color = if (isDarkTheme) Color.WHITE else Color.parseColor("#12182B")
            val textY = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(if (progress <= 0) "..." else "$progress%", w / 2f, textY, textPaint)
        }
    }
}

// Standalone Circular Progress Badge for Download Tab cards (supports Active / Paused / Failed / Done)
class DownloadCircleBadgeView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    var percent = 0
    var isDarkTheme = true
    var failed = false
    var paused = false
    var done = false

    private val rect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.2f * density }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.4f * density; strokeCap = Paint.Cap.ROUND }
    private val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 10.5f * density }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val ins = 4.5f * density
        rect.set(ins, ins, w - ins, h - ins)

        trackPaint.color = if (isDarkTheme) Color.parseColor("#2EFFFFFF") else Color.parseColor("#221E2B4A")
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        arcPaint.color = when {
            failed -> Color.parseColor("#EF4444")
            paused -> Color.parseColor("#F59E0B")
            done -> Color.parseColor("#10B981")
            else -> Color.parseColor("#0A84FF")
        }
        val angle = if (done) 360f else (360f * percent / 100f).coerceAtLeast(10f)
        canvas.drawArc(rect, -90f, angle, false, arcPaint)

        txtPaint.color = if (isDarkTheme) Color.WHITE else Color.parseColor("#14192B")
        val label = when {
            failed -> "!"
            paused -> "II"
            done -> "✓"
            else -> "$percent%"
        }
        val ty = h / 2f - (txtPaint.descent() + txtPaint.ascent()) / 2f
        canvas.drawText(label, w / 2f, ty, txtPaint)
    }
}

private data class SavedDownloadFile(
    val id: Long,
    val name: String,
    val folderLabel: String,
    val ext: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val uri: Uri,
    val category: String // "video", "audio", "file"
)

// Pro Download Hub + Smart Clipboard Auto-Detect + Resumable Queue + Searchable PlayTube Folder with Hold-to-Delete
class DownloadHubPanelView(
    ctx: Context,
    private val onAudioSaved: () -> Unit,
    private val onPlayYouTubeUrl: (String) -> Unit,
    private val onPlayLocalAudio: (uri: Uri, title: String) -> Unit = { _, _ -> }
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val heroCard: LinearLayout
    private val titleTv: TextView
    private val btnBatch: TextView
    private val freeSpacePill: TextView
    private val storageSummaryTv: TextView
    private val subTv: TextView
    private val urlInput: EditText
    private val clipBanner: LinearLayout
    private val clipBannerTitle: TextView
    private val clipBannerSub: TextView
    private val btnPaste: IconPillButton
    private val btnFetch: IconPillButton
    private val listCol: LinearLayout
    private val filterRow: LinearLayout
    private val folderHeaderTv: TextView
    private val btnFolderSort: TextView
    private val btnRescan: ImageView
    private val folderSearchInput: EditText
    private val savedCol: LinearLayout

    private var activeFilter = "all"
    private var folderSort = "new"
    private var folderQuery = ""
    private var detectedClipUrl = ""
    private var dismissedClipUrl = ""
    private var cachedFiles: List<SavedDownloadFile> = emptyList()
    private var lastDoneCount = 0
    private var lastUiRefreshMs = 0L
    private var lastQueueSig = ""
    private var pendingRefreshRunnable: Runnable? = null

    private fun safeContentUri(uri: Uri): Uri {
        return if (uri.scheme == "file") {
            try {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(uri.path.orEmpty()))
            } catch (_: Throwable) { uri }
        } else uri
    }

    private val busListener: () -> Unit = {
        mainHandler.post {
            if (!isAttachedToWindow) return@post
            val act = DownloadProgressBus.getActiveDownloads()
            val rec = DownloadProgressBus.getRecentDownloads()
            val sig = "${act.size}:${act.joinToString(",") { "${it.jobId}" }}|${rec.count { it.paused || it.failed }}|${rec.count { it.done }}"
            val now = SystemClock.uptimeMillis()
            if (sig != lastQueueSig || now - lastUiRefreshMs >= 420L) {
                lastQueueSig = sig
                lastUiRefreshMs = now
                pendingRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
                refreshDownloads()
            } else if (pendingRefreshRunnable == null) {
                val r = Runnable {
                    pendingRefreshRunnable = null
                    if (isAttachedToWindow) {
                        lastUiRefreshMs = SystemClock.uptimeMillis()
                        refreshDownloads()
                    }
                }
                pendingRefreshRunnable = r
                mainHandler.postDelayed(r, 420L)
            }
            val curDone = rec.count { it.done }
            if (curDone != lastDoneCount) {
                lastDoneCount = curDone
                scanSavedDownloadsAsync()
                mainHandler.postDelayed({ if (isAttachedToWindow) scanSavedDownloadsAsync() }, 1250L)
            }
        }
    }

    init {
        val scroll = ScrollView(ctx).apply {
            RubberBandPhysics.attach(this)
            isVerticalScrollBarEnabled = false
            clipChildren = false; clipToPadding = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            clipChildren = false; clipToPadding = false
            setPadding(dp(12), dp(8), dp(12), dp(148))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Top Unified Matte Link Saver Card
        heroCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        titleTv = TextView(ctx).apply {
            text = "Downloads"
            textSize = 19f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        freeSpacePill = TextView(ctx).apply {
            text = formatFreeSpace()
            textSize = 10.5f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(7), dp(11), dp(7)); minimumHeight = dp(34)
        }
        btnBatch = TextView(ctx).apply {
            text = "+ Batch"
            textSize = 11f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(7), dp(11), dp(7)); minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.softPop(this)
                BatchDownloadSheet.show(context, onQueued = { refreshDownloads() }, onAudioSaved = onAudioSaved)
            }
        }
        topRow.addView(titleTv); topRow.addView(btnBatch); topRow.addView(freeSpacePill)

        subTv = TextView(ctx).apply {
            text = "YouTube, Instagram, APK or any link • Turbo IDM + Auto-resume"
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4); bottomMargin = dp(11)
            }
        }
        urlInput = EditText(ctx).apply {
            hint = "Paste link here..."
            textSize = 13.5f; isSingleLine = true
            setPadding(dp(13), dp(10), dp(13), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                bottomMargin = dp(9)
            }
        }

        // Smart Clipboard Auto-Detect Pill (shows only when a valid link is sitting in clipboard!)
        clipBanner = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(8), dp(10), dp(8))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(9)
            }
            AppTheme.attachBounce(this)
            setOnClickListener {
                if (detectedClipUrl.isNotBlank()) {
                    urlInput.setText(detectedClipUrl)
                    urlInput.setSelection(detectedClipUrl.length)
                    dismissedClipUrl = detectedClipUrl
                    visibility = View.GONE
                    urlInput.clearFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(urlInput.windowToken, 0)
            DownloadSheet.showForUrl(
                        ctx = context,
                        rawUrl = detectedClipUrl,
                        onPlayInApp = { ytUrl -> onPlayYouTubeUrl(ytUrl) },
                        onAudioSaved = onAudioSaved
                    )
                }
            }
        }
        val clipCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        clipBannerTitle = TextView(ctx).apply {
            text = "Link detected in clipboard — Tap to Download"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        clipBannerSub = TextView(ctx).apply {
            text = ""; textSize = 10.5f
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        clipCol.addView(clipBannerTitle); clipCol.addView(clipBannerSub)
        val clipDismiss = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(14), Color.parseColor("#8892A8")))
            background = FluidTransitions.borderlessBg(ctx)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            setOnClickListener {
                dismissedClipUrl = detectedClipUrl
                clipBanner.visibility = View.GONE
            }
        }
        clipBanner.addView(clipCol); clipBanner.addView(clipDismiss)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        btnPaste = IconPillButton(ctx, "Paste") {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                if (clip.isNotBlank()) {
                    urlInput.setText(clip)
                    urlInput.setSelection(clip.length)
                } else {
                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Throwable) {}
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.36f).apply { marginEnd = dp(8) }
        }
        btnFetch = IconPillButton(ctx, "Get Qualities") {
            val raw = urlInput.text?.toString().orEmpty().trim()
            if (raw.isBlank()) {
                Toast.makeText(context, "Paste a link first", Toast.LENGTH_SHORT).show()
                return@IconPillButton
            }
            DownloadSheet.showForUrl(
                ctx = context,
                rawUrl = raw,
                onPlayInApp = { ytUrl -> onPlayYouTubeUrl(ytUrl) },
                onAudioSaved = onAudioSaved
            )
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.64f)
        }
        TouchSoundEngine.tagSound(btnPaste, TouchSoundEngine.SoundType.DOWNLOAD)
        TouchSoundEngine.tagSound(btnFetch, TouchSoundEngine.SoundType.DOWNLOAD)
        TouchSoundEngine.tagSound(btnBatch, TouchSoundEngine.SoundType.DOWNLOAD)
        btnRow.addView(btnPaste); btnRow.addView(btnFetch)
        val urlBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { bottomMargin = dp(9) }
        }
        urlInput.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        urlInput.setPadding(dp(13), dp(10), dp(38), dp(10))
        val btnClearUrl = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(14), Color.parseColor("#8892A8")))
            background = FluidTransitions.borderlessBg(ctx)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(4) }
            setOnClickListener { urlInput.setText("") }
        }
        urlInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnClearUrl.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        urlBox.addView(urlInput); urlBox.addView(btnClearUrl)
        heroCard.addView(topRow); heroCard.addView(subTv); heroCard.addView(urlBox); heroCard.addView(clipBanner); heroCard.addView(btnRow)
        col.addView(heroCard)

        // Active / Paused / Failed Resumable Queue Section
        listCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(listCol)

        // Built-In PlayTube Downloads Folder Section Header + Search + Filter Chips
        val folderHdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(2), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        folderHeaderTv = TextView(ctx).apply {
            text = "PlayTube Folder"
            textSize = 13.5f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRescan = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = FluidTransitions.borderlessBg(ctx)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.spin360(this)
                freeSpacePill.text = formatFreeSpace()
                scanSavedDownloadsAsync()
            }
        }
        btnFolderSort = TextView(ctx).apply {
            text = "Newest"
            textSize = 11f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(7), dp(11), dp(7)); minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                folderSort = when (folderSort) { "new" -> "size"; "size" -> "az"; else -> "new" }
                text = when (folderSort) { "size" -> "Largest"; "az" -> "A-Z"; else -> "Newest" }
                renderSavedFolderSection()
            }
        }
        TouchSoundEngine.tagSound(btnFolderSort, TouchSoundEngine.SoundType.SKIP)
        TouchSoundEngine.tagSound(btnRescan, TouchSoundEngine.SoundType.SKIP)
        folderHdr.addView(folderHeaderTv); folderHdr.addView(btnFolderSort); folderHdr.addView(btnRescan)
        col.addView(folderHdr)
        storageSummaryTv = TextView(ctx).apply {
            text = ""
            textSize = 11f
            setPadding(dp(4), 0, dp(4), dp(7))
            visibility = View.GONE
        }
        col.addView(storageSummaryTv)

        folderSearchInput = EditText(ctx).apply {
            hint = "Search downloaded songs & videos..."
            textSize = 12.5f; isSingleLine = true
            setPadding(dp(13), dp(8), dp(13), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(39)).apply {
                bottomMargin = dp(8)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    folderQuery = s?.toString()?.trim().orEmpty()
                    renderSavedFolderSection()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        col.addView(folderSearchInput)

        val filterScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
        }
        filterRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        filterScroll.addView(filterRow)
        col.addView(filterScroll)

        savedCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(savedCol)

        scroll.addView(col)
        addView(scroll)

        applyTheme()
        refreshDownloads()
        scanSavedDownloadsAsync()
    }

    private fun checkClipboardForLink() {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val raw = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
            val url = YoutubeStreamExtractor.extractFirstUrl(raw)
            val currentInput = urlInput.text?.toString().orEmpty().trim()
            if ((url.startsWith("http://") || url.startsWith("https://")) &&
                url != dismissedClipUrl && url != currentInput) {
                detectedClipUrl = url
                clipBannerSub.text = "${UriHostHelper.hostLabel(url)} • $url"
                if (clipBanner.visibility != View.VISIBLE) {
                    clipBanner.visibility = View.VISIBLE
                    clipBanner.alpha = 0f
                    clipBanner.animate().alpha(1f).setDuration(180L).start()
                }
            } else if (url.isBlank()) {
                clipBanner.visibility = View.GONE
            }
        } catch (_: Throwable) {}
    }

    private fun formatFreeSpace(): String {
        return try {
            val st = StatFs(Environment.getDataDirectory().path)
            val gb = st.availableBytes / (1024.0 * 1024.0 * 1024.0)
            String.format(Locale.US, "Free %.1f GB", gb)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun pauseIcon(sizePx: Int, color: Int): Drawable = object : Drawable() {
        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx
        override fun draw(c: Canvas) {
            val b = bounds; val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
            val ox = b.left + (b.width() - s) / 2f; val oy = b.top + (b.height() - s) / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
            c.drawRoundRect(RectF(ox + s * 0.24f, oy + s * 0.20f, ox + s * 0.42f, oy + s * 0.80f), s * 0.08f, s * 0.08f, p)
            c.drawRoundRect(RectF(ox + s * 0.58f, oy + s * 0.20f, ox + s * 0.76f, oy + s * 0.80f), s * 0.08f, s * 0.08f, p)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun playIcon(sizePx: Int, color: Int): Drawable = object : Drawable() {
        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx
        override fun draw(c: Canvas) {
            val b = bounds; val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
            val ox = b.left + (b.width() - s) / 2f; val oy = b.top + (b.height() - s) / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
            val path = Path().apply {
                moveTo(ox + s * 0.26f, oy + s * 0.18f)
                lineTo(ox + s * 0.82f, oy + s * 0.50f)
                lineTo(ox + s * 0.26f, oy + s * 0.82f)
                close()
            }
            c.drawPath(path, p)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun trashIcon(sizePx: Int, color: Int): Drawable = object : Drawable() {
        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx
        override fun draw(c: Canvas) {
            val b = bounds; val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
            val ox = b.left + (b.width() - s) / 2f; val oy = b.top + (b.height() - s) / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color; style = Paint.Style.STROKE
                strokeWidth = (s * 0.088f).coerceAtLeast(1.8f)
                strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            }
            c.drawLine(ox + s * 0.20f, oy + s * 0.28f, ox + s * 0.80f, oy + s * 0.28f, p)
            c.drawLine(ox + s * 0.38f, oy + s * 0.18f, ox + s * 0.62f, oy + s * 0.18f, p)
            c.drawRoundRect(RectF(ox + s * 0.28f, oy + s * 0.28f, ox + s * 0.72f, oy + s * 0.82f), s * 0.08f, s * 0.08f, p)
            c.drawLine(ox + s * 0.43f, oy + s * 0.42f, ox + s * 0.43f, oy + s * 0.68f, p)
            c.drawLine(ox + s * 0.57f, oy + s * 0.42f, ox + s * 0.57f, oy + s * 0.68f, p)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun confirmDeleteFile(file: SavedDownloadFile) {
        val p = AppTheme.of(context)
        val dlg = Dialog(context)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(context))
        root.addView(TextView(context).apply {
            text = "Delete File?"
            textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        })
        root.addView(TextView(context).apply {
            text = "${file.name}\n${MediaDownloadManager.formatSize(file.sizeBytes)} • ${file.folderLabel}"
            textSize = 12f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5); bottomMargin = dp(14)
            }
        })
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val bCancel = TextView(context).apply {
            text = "Cancel"; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 0.85f).apply { marginEnd = dp(9) }
            AppTheme.attachBounce(this)
            setOnClickListener { dlg.dismiss() }
        }
        val bDel = HoldToConfirmButton(context, "Hold to Delete") {
            dlg.dismiss()
            try {
                val deleted = if (file.uri.scheme == "file") {
                    File(file.uri.path.orEmpty()).delete()
                } else {
                    context.contentResolver.delete(file.uri, null, null) > 0
                }
                if (deleted) {
                    Toast.makeText(context, "Deleted ${file.name}", Toast.LENGTH_SHORT).show()
                    cachedFiles = cachedFiles.filterNot { it.id == file.id && it.name == file.name }
                    renderSavedFolderSection()
                    freeSpacePill.text = formatFreeSpace()
                    scanSavedDownloadsAsync()
                    if (file.category == "audio") onAudioSaved()
                } else {
                    Toast.makeText(context, "Could not delete (system protected file)", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Throwable) {
                Toast.makeText(context, "Android blocked deleting this file outside app", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.35f)
        }
        row.addView(bCancel); row.addView(bDel)
        root.addView(row)
        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dlg.setContentView(root)
        UiIcons.applyDialogPosition(context, dlg.window)
        NeumorphStyle.applyPopupBlur(context, dlg.window, bottomSheet = true)
        dlg.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this && visibility == View.VISIBLE) {
            refreshDownloads()
            scanSavedDownloadsAsync()
            postDelayed({ checkClipboardForLink() }, 180L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        DownloadProgressBus.addListener(busListener)
        refreshDownloads()
        scanSavedDownloadsAsync()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacksAndMessages(null)
        DownloadProgressBus.removeListener(busListener)
        super.onDetachedFromWindow()
    }

    private fun scanSavedDownloadsAsync() {
        val appCtx = context.applicationContext
        scanExecutor.execute {
            val found = mutableListOf<SavedDownloadFile>()
            val seen = HashSet<String>()

            fun queryCollection(uri: Uri, cat: String, defaultFolder: String) {
                try {
                    val cols = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        arrayOf(
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.MIME_TYPE,
                            MediaStore.MediaColumns.SIZE,
                            MediaStore.MediaColumns.DATE_ADDED,
                            MediaStore.MediaColumns.RELATIVE_PATH
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        arrayOf(
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.MIME_TYPE,
                            MediaStore.MediaColumns.SIZE,
                            MediaStore.MediaColumns.DATE_ADDED,
                            MediaStore.MediaColumns.DATA
                        )
                    }
                    val sel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
                    } else {
                        @Suppress("DEPRECATION")
                        "${MediaStore.MediaColumns.DATA} LIKE ?"
                    }
                    appCtx.contentResolver.query(
                        uri, cols, sel, arrayOf("%PlayTube%"),
                        "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                    )?.use { cur ->
                        while (cur.moveToNext()) {
                            val id = cur.getLong(0)
                            val name = cur.getString(1)?.trim().orEmpty()
                            if (name.isBlank()) continue
                            val mime = cur.getString(2).orEmpty()
                            val size = cur.getLong(3)
                            if (size < 256L) continue
                            val date = cur.getLong(4)
                            val rel = cur.getString(5).orEmpty().trimEnd('/')
                            val folder = when {
                                rel.contains("Music/PlayTube", true) -> "Music/PlayTube"
                                rel.contains("Movies/PlayTube", true) -> "Movies/PlayTube"
                                rel.contains("Download", true) -> "Downloads/PlayTube"
                                else -> defaultFolder
                            }
                            val ext = name.substringAfterLast('.', "").lowercase(Locale.US).ifBlank {
                                when (cat) { "audio" -> "m4a"; "video" -> "mp4"; else -> "file" }
                            }
                            val detectedCat = when {
                                mime.startsWith("audio/") || ext in listOf("mp3", "m4a", "aac", "opus", "wav", "flac") -> "audio"
                                mime.startsWith("video/") || ext in listOf("mp4", "mkv", "webm", "mov") -> "video"
                                else -> "file"
                            }
                            val contentUri = ContentUris.withAppendedId(uri, id)
                            val key = "$name|$size"
                            if (seen.add(key)) {
                                found.add(SavedDownloadFile(id, name, folder, ext, mime.ifBlank { "*/*" }, size, date, contentUri, detectedCat))
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }

            queryCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video", "Movies/PlayTube")
            queryCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio", "Music/PlayTube")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                queryCollection(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "file", "Downloads/PlayTube")
            }

            if (found.isEmpty() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                val dirs = listOf(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "PlayTube") to "Movies/PlayTube",
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "PlayTube") to "Music/PlayTube",
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "PlayTube") to "Downloads/PlayTube"
                )
                dirs.forEach { (dir, label) ->
                    dir.listFiles()?.filter { it.isFile && it.length() > 256L }?.forEach { f ->
                        val ext = f.extension.lowercase(Locale.US).ifBlank { "file" }
                        val cat = when (ext) {
                            "mp3", "m4a", "aac", "opus", "wav", "flac" -> "audio"
                            "mp4", "mkv", "webm", "mov" -> "video"
                            else -> "file"
                        }
                        val mime = when (cat) { "audio" -> "audio/*"; "video" -> "video/*"; else -> "*/*" }
                        found.add(SavedDownloadFile(f.hashCode().toLong(), f.name, label, ext, mime, f.length(), f.lastModified() / 1000L, Uri.fromFile(f), cat))
                    }
                }
            }

            found.sortByDescending { it.dateAddedSec }
            mainHandler.post {
                cachedFiles = found.take(150)
                renderSavedFolderSection()
            }
        }
    }

    private fun renderSavedFolderSection() {
        val p = AppTheme.of(context)
        val totalBytes = cachedFiles.sumOf { it.sizeBytes }
        val vidCnt = cachedFiles.count { it.category == "video" }
        val audCnt = cachedFiles.count { it.category == "audio" }
        val fileCnt = cachedFiles.count { it.category == "file" }
        val sizeSummary = if (totalBytes > 0L) " • ${MediaDownloadManager.formatSize(totalBytes)}" else ""
        folderHeaderTv.text = "PlayTube Folder (${cachedFiles.size}$sizeSummary)"
        val vidBytes = cachedFiles.filter { it.category == "video" }.sumOf { it.sizeBytes }
        val audBytes = cachedFiles.filter { it.category == "audio" }.sumOf { it.sizeBytes }
        val othBytes = cachedFiles.filter { it.category == "file" }.sumOf { it.sizeBytes }
        if (cachedFiles.isNotEmpty()) {
            storageSummaryTv.visibility = View.VISIBLE
            storageSummaryTv.text = "Video ${MediaDownloadManager.formatSize(vidBytes)}  •  Audio ${MediaDownloadManager.formatSize(audBytes)}  •  Files ${MediaDownloadManager.formatSize(othBytes)}"
        } else {
            storageSummaryTv.visibility = View.GONE
        }

        filterRow.removeAllViews()
        val chips = listOf(
            "all" to "All (${cachedFiles.size})",
            "video" to "Video ($vidCnt)",
            "audio" to "Audio ($audCnt)",
            "file" to "Files ($fileCnt)"
        )
        chips.forEach { (key, label) ->
            val sel = (key == activeFilter)
            val tv = TextView(context).apply {
                text = label; textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                setTextColor(if (sel) NeumorphStyle.accentColor(p.isDark) else p.textPrimary)
                setPadding(dp(14), dp(9), dp(14), dp(9)); minimumHeight = dp(38)
                background = if (sel) NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
                else NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    activeFilter = key
                    renderSavedFolderSection()
                }
            }
            filterRow.addView(tv)
        }

        savedCol.removeAllViews()
        val byCat = if (activeFilter == "all") cachedFiles else cachedFiles.filter { it.category == activeFilter }
        val rawFiltered = if (folderQuery.isBlank()) byCat else byCat.filter {
            it.name.contains(folderQuery, ignoreCase = true) || it.folderLabel.contains(folderQuery, ignoreCase = true)
        }
        val filtered = when (folderSort) {
            "size" -> rawFiltered.sortedByDescending { it.sizeBytes }
            "az" -> rawFiltered.sortedBy { it.name.lowercase(Locale.US) }
            else -> rawFiltered
        }

        if (filtered.isEmpty()) {
            savedCol.addView(TextView(context).apply {
                text = when {
                    cachedFiles.isEmpty() -> "No downloaded files found yet.\nPaste a link above or Share from Instagram / YouTube to save directly here."
                    folderQuery.isNotBlank() -> "No downloaded files match \"$folderQuery\"."
                    else -> "No items in this category."
                }
                textSize = 12f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                setPadding(dp(16), dp(22), dp(16), dp(22))
            })
            return
        }

        val iconTint = NeumorphStyle.accentColor(p.isDark)
        val iconBg = NeumorphStyle.accentTintBg(p.isDark)

        filtered.forEach { f ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(6), dp(9))
                background = NeumorphStyle.raised(dp(17).toFloat(), p.isDark)
                PremiumGlass.apply3d(this, 3.5f, p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    if (f.category == "audio") {
                        onPlayLocalAudio(f.uri, f.name.substringBeforeLast('.'))
                    } else if (f.ext.equals("apk", ignoreCase = true)) {
                        DeltaApkUpdater.installApkUri(context, f.uri)
                    } else {
                        try {
                            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(safeContentUri(f.uri), f.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(Intent.createChooser(openIntent, "Open ${f.name}"))
                        } catch (_: Throwable) {
                            Toast.makeText(context, "Saved in ${f.folderLabel}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            val badge = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(
                    when (f.category) {
                        "audio" -> UiIcons.musicNote(dp(18), iconTint)
                        "video" -> UiIcons.video(dp(18), iconTint)
                        else -> UiIcons.download(dp(18), iconTint)
                    }
                )
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(iconBg) }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                addView(TextView(context).apply {
                    text = f.name.substringBeforeLast('.')
                    textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(context).apply {
                    text = "${f.ext.uppercase(Locale.US)} • ${MediaDownloadManager.formatSize(f.sizeBytes)} • ${f.folderLabel}"
                    textSize = 11f; setTextColor(p.textSecondary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
                })
            }
            val shareBtn = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.share(dp(17), p.textSecondary))
                background = FluidTransitions.borderlessBg(context)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                AppTheme.attachBounce(this)
                setOnClickListener {
                    try {
                        val si = Intent(Intent.ACTION_SEND).apply {
                            type = f.mimeType
                            putExtra(Intent.EXTRA_STREAM, safeContentUri(f.uri))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(si, "Share ${f.name}"))
                    } catch (_: Throwable) {}
                }
            }
            val delBtn = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(trashIcon(dp(17), Color.parseColor("#EF4444")))
                background = FluidTransitions.borderlessBg(context)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                AppTheme.attachBounce(this)
                setOnClickListener { confirmDeleteFile(f) }
            }
            card.setOnLongClickListener { v ->
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                Toast.makeText(context, "${f.name} • ${MediaDownloadManager.formatSize(f.sizeBytes)} (${f.folderLabel})", Toast.LENGTH_LONG).show()
                true
            }
            TouchSoundEngine.tagSound(shareBtn, TouchSoundEngine.SoundType.SHEET_OPEN)
            TouchSoundEngine.tagSound(delBtn, TouchSoundEngine.SoundType.DELETE)
            card.addView(badge); card.addView(info); card.addView(shareBtn); card.addView(delBtn)
            savedCol.addView(card)
        }
    }

    fun refreshDownloads() {
        val p = AppTheme.of(context)
        listCol.removeAllViews()
        freeSpacePill.text = formatFreeSpace()

        val active = DownloadProgressBus.getActiveDownloads()
        val recent = DownloadProgressBus.getRecentDownloads()
        val pausedOrFailed = recent.filter { it.paused || it.failed }

        fun addSectionTitle(text: String) {
            listCol.addView(TextView(context).apply {
                this.text = text
                textSize = 12f; setTypeface(null, Typeface.BOLD)
                setTextColor(p.textSecondary)
                setPadding(dp(4), dp(4), dp(4), dp(6))
            })
        }

        fun addStateCard(st: DownloadProgressState) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(10), dp(10), dp(10))
                background = NeumorphStyle.raised(dp(17).toFloat(), p.isDark)
                PremiumGlass.apply3d(this, 4f, p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            val badge = DownloadCircleBadgeView(context).apply {
                percent = st.percent
                isDarkTheme = p.isDark
                failed = st.failed
                paused = st.paused
                done = st.done
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) }
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(context).apply {
                text = st.title; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            val detail = when {
                st.active && st.totalMb > 0.0 -> {
                    val spd = if (st.speedText.isNotBlank()) " • ${st.speedText}" else ""
                    "${MediaDownloadManager.formatMb(st.downloadedMb)} / ${MediaDownloadManager.formatMb(st.totalMb)} (${MediaDownloadManager.formatMb(st.remainingMb)} left)$spd"
                }
                else -> st.statusText
            }
            info.addView(TextView(context).apply {
                text = "${st.qualityLabel}\n$detail"
                textSize = 11f; setTextColor(p.textSecondary)
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
            })
            card.addView(badge); card.addView(info)

            if (st.active) {
                val pauseBtn = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(pauseIcon(dp(15), Color.parseColor("#F59E0B")))
                    background = NeumorphStyle.oval(p.isDark)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MediaDownloadManager.pauseDownload(st.jobId)
                        Toast.makeText(context, "Pausing download (resumable)...", Toast.LENGTH_SHORT).show()
                    }
                }
                val cancelBtn = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(14), Color.parseColor("#EF4444")))
                    background = NeumorphStyle.oval(p.isDark)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MediaDownloadManager.cancelDownload(st.jobId)
                        Toast.makeText(context, "Cancelling download...", Toast.LENGTH_SHORT).show()
                    }
                }
                TouchSoundEngine.tagSound(pauseBtn, TouchSoundEngine.SoundType.TOGGLE_OFF)
                TouchSoundEngine.tagSound(cancelBtn, TouchSoundEngine.SoundType.DELETE)
                card.addView(pauseBtn); card.addView(cancelBtn)
            } else if ((st.paused || st.failed) && st.jobSpec != null) {
                val resumeBtn = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(playIcon(dp(15), Color.parseColor("#10B981")))
                    background = NeumorphStyle.oval(p.isDark)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MediaDownloadManager.resumeOrRetryDownload(context, st)
                    }
                }
                val delBtn = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(14), p.textSecondary))
                    background = FluidTransitions.borderlessBg(context)
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MediaDownloadManager.discardPausedJob(context, st)
                    }
                }
                TouchSoundEngine.tagSound(resumeBtn, TouchSoundEngine.SoundType.DOWNLOAD)
                TouchSoundEngine.tagSound(delBtn, TouchSoundEngine.SoundType.DELETE)
                card.addView(resumeBtn); card.addView(delBtn)
            }
            listCol.addView(card)
        }

        if (active.isNotEmpty()) {
            addSectionTitle("Downloading Now (${active.size})")
            active.forEach { addStateCard(it) }
        }
        if (pausedOrFailed.isNotEmpty()) {
            val hdrRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(6))
            }
            hdrRow.addView(TextView(context).apply {
                text = "Paused / Interrupted (${pausedOrFailed.size})"
                textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val resumable = pausedOrFailed.filter { it.jobSpec != null }
            if (resumable.size >= 2) {
                hdrRow.addView(TextView(context).apply {
                    text = "Resume All"
                    textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#10B981"))
                    setPadding(dp(11), dp(7), dp(11), dp(7)); minimumHeight = dp(34)
                    background = NeumorphStyle.raised(dp(11).toFloat(), p.isDark)
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        resumable.forEach { st -> MediaDownloadManager.resumeOrRetryDownload(context, st) }
                    }
                })
            }
            listCol.addView(hdrRow)
            pausedOrFailed.forEach { addStateCard(it) }
        }
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        setBackgroundColor(p.bg)
        heroCard.background = NeumorphStyle.raised(dp(22).toFloat(), p.isDark)
        PremiumGlass.apply3d(heroCard, 5f, p.isDark)
        titleTv.setTextColor(p.textPrimary)
        btnBatch.setTextColor(NeumorphStyle.accentColor(p.isDark))
        btnBatch.background = NeumorphStyle.chipSelected(dp(11).toFloat(), p.isDark)
        storageSummaryTv.setTextColor(p.textSecondary)
        freeSpacePill.setTextColor(NeumorphStyle.accentColor(p.isDark))
        freeSpacePill.background = NeumorphStyle.inset(dp(11).toFloat(), p.isDark)
        subTv.setTextColor(p.textSecondary)
        folderHeaderTv.setTextColor(p.textSecondary)
        btnFolderSort.setTextColor(NeumorphStyle.accentColor(p.isDark))
        btnFolderSort.background = NeumorphStyle.raised(dp(11).toFloat(), p.isDark)
        btnRescan.setImageDrawable(ExtraIcons.refresh(dp(18), p.textPrimary))
        urlInput.setTextColor(p.textPrimary)
        urlInput.setHintTextColor(p.textMuted)
        urlInput.background = NeumorphStyle.inset(dp(15).toFloat(), p.isDark)
        folderSearchInput.setTextColor(p.textPrimary)
        folderSearchInput.setHintTextColor(p.textMuted)
        folderSearchInput.background = NeumorphStyle.inset(dp(14).toFloat(), p.isDark)
        clipBanner.background = NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
        clipBannerTitle.setTextColor(NeumorphStyle.accentColor(p.isDark))
        clipBannerSub.setTextColor(p.textSecondary)
        btnPaste.update(
            ExtraIcons.copy(dp(14), p.textPrimary),
            "Paste",
            p.textPrimary,
            NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
        )
        btnFetch.update(
            UiIcons.download(dp(14), Color.WHITE),
            "Get Qualities",
            Color.WHITE,
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0A84FF"), Color.parseColor("#5E5CE6"))
            ).apply { cornerRadius = dp(14).toFloat() }
        )
        refreshDownloads()
        renderSavedFolderSection()
    }
}
