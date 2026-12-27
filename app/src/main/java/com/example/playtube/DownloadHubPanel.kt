package com.example.playtube

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

// Circular Progress Ring Widget (used on the Video Download button AND inside Active Download cards!)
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
        background = PremiumGlass.squircle(p.iconTop, p.iconBot, p.iconStroke, dp(13).toFloat(), dp(1), p.isDark)
        iconView.setImageDrawable(UiIcons.download(dp(17), p.textPrimary))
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
            val inset = 5.5f * density
            rect.set(inset, inset, w - inset, h - inset)
            trackPaint.color = if (isDarkTheme) Color.parseColor("#35FFFFFF") else Color.parseColor("#2A1E2B4A")
            canvas.drawArc(rect, 0f, 360f, false, trackPaint)

            if (progress <= 0) {
                val spinAngle = ((android.os.SystemClock.uptimeMillis() % 1100L) / 1100f) * 360f
                canvas.drawArc(rect, spinAngle - 90f, 95f, false, arcPaint)
                if (visibility == VISIBLE) postInvalidateOnAnimation()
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

// Standalone Circular Progress Badge for Download Tab cards
class DownloadCircleBadgeView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    var percent = 0
    var isDarkTheme = true
    var failed = false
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

        trackPaint.color = if (isDarkTheme) Color.parseColor("#30FFFFFF") else Color.parseColor("#241E2B4A")
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        arcPaint.color = when {
            failed -> Color.parseColor("#EF4444")
            done -> Color.parseColor("#10B981")
            else -> Color.parseColor("#6366F1")
        }
        val angle = if (done) 360f else (360f * percent / 100f).coerceAtLeast(8f)
        canvas.drawArc(rect, -90f, angle, false, arcPaint)

        txtPaint.color = if (isDarkTheme) Color.WHITE else Color.parseColor("#14192B")
        val label = when {
            failed -> "!"
            done -> "✓"
            else -> "$percent%"
        }
        val ty = h / 2f - (txtPaint.descent() + txtPaint.ascent()) / 2f
        canvas.drawText(label, w / 2f, ty, txtPaint)
    }
}

// Bottom "Download" Tab: Paste ANY link (Instagram / YouTube / Facebook / X) + Live Circular Progress + MB Remaining!
class DownloadHubPanelView(
    ctx: Context,
    private val onAudioSaved: () -> Unit,
    private val onPlayYouTubeUrl: (String) -> Unit
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val heroCard: LinearLayout
    private val titleTv: TextView
    private val subTv: TextView
    private val urlInput: EditText
    private val btnPaste: IconPillButton
    private val btnFetch: IconPillButton
    private val listCol: LinearLayout
    private val busListener: () -> Unit = { refreshDownloads() }

    init {
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(140))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Frosted Link-Paste Hero Card
        heroCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        titleTv = TextView(ctx).apply {
            text = "Video & Audio Saver"
            textSize = 18.5f; setTypeface(null, Typeface.BOLD)
        }
        subTv = TextView(ctx).apply {
            text = "Paste YouTube, Instagram, APK or any direct link — 8-Thread IDM Turbo Saver!"
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3); bottomMargin = dp(12)
            }
        }
        urlInput = EditText(ctx).apply {
            hint = "Paste video or reel link here..."
            textSize = 13.5f; isSingleLine = true
            setPadding(dp(13), dp(10), dp(13), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                bottomMargin = dp(10)
            }
        }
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
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.38f).apply { marginEnd = dp(8) }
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
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.62f)
        }
        btnRow.addView(btnPaste); btnRow.addView(btnFetch)
        heroCard.addView(titleTv); heroCard.addView(subTv); heroCard.addView(urlInput); heroCard.addView(btnRow)
        col.addView(heroCard)

        listCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(listCol)
        scroll.addView(col)
        addView(scroll)

        applyTheme()
        refreshDownloads()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        DownloadProgressBus.addListener(busListener)
        refreshDownloads()
    }

    override fun onDetachedFromWindow() {
        DownloadProgressBus.removeListener(busListener)
        super.onDetachedFromWindow()
    }

    fun refreshDownloads() {
        val p = AppTheme.of(context)
        listCol.removeAllViews()

        val active = DownloadProgressBus.getActiveDownloads()
        val recent = DownloadProgressBus.getRecentDownloads()

        fun addSectionTitle(text: String) {
            listCol.addView(TextView(context).apply {
                this.text = text
                textSize = 12f; setTypeface(null, Typeface.BOLD)
                setTextColor(p.textSecondary)
                setPadding(dp(6), dp(4), dp(6), dp(6))
            })
        }

        fun addStateCard(st: DownloadProgressState) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(10), dp(11), dp(10))
                background = PremiumGlass.squircle(p.cardTop, p.cardBot, p.cardStroke, dp(17).toFloat(), dp(1), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            val badge = DownloadCircleBadgeView(context).apply {
                percent = st.percent
                isDarkTheme = p.isDark
                failed = st.failed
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
                    "${MediaDownloadManager.formatMb(st.downloadedMb)} / ${MediaDownloadManager.formatMb(st.totalMb)} • ${MediaDownloadManager.formatMb(st.remainingMb)} left$spd"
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
            listCol.addView(card)
        }

        if (active.isNotEmpty()) {
            addSectionTitle("Downloading Now (${active.size})")
            active.forEach { addStateCard(it) }
        }
        if (recent.isNotEmpty()) {
            addSectionTitle("Recent Downloads (${recent.size})")
            recent.forEach { addStateCard(it) }
        }
        if (active.isEmpty() && recent.isEmpty()) {
            listCol.addView(TextView(context).apply {
                text = "Share any Instagram Reel or YouTube video to PlayTube to open the floating quality popup right over that app — or paste any link above."
                textSize = 12.5f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                setPadding(dp(18), dp(26), dp(18), dp(26))
            })
        }
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        setBackgroundColor(p.bg)
        heroCard.background = PremiumGlass.rect(p.barTop, p.barBot, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        titleTv.setTextColor(p.textPrimary)
        subTv.setTextColor(p.textSecondary)
        urlInput.setTextColor(p.textPrimary)
        urlInput.setHintTextColor(p.textMuted)
        urlInput.background = PremiumGlass.squircle(p.inputBg, p.inputBg, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        btnPaste.update(
            ExtraIcons.copy(dp(14), p.textPrimary),
            "Paste",
            p.textPrimary,
            PremiumGlass.squircle(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        )
        btnFetch.update(
            UiIcons.download(dp(14), Color.WHITE),
            "Get Qualities",
            Color.WHITE,
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF3B5C"), Color.parseColor("#6366F1"))
            ).apply { cornerRadius = dp(14).toFloat() }
        )
        refreshDownloads()
    }
}
