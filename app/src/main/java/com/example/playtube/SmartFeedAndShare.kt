package com.example.playtube

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

object ExtraIcons {
    private fun vector(sizePx: Int, drawBlock: (Canvas, Float, Float, Float) -> Unit): Drawable =
        object : Drawable() {
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(canvas: Canvas) {
                val b = bounds
                val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
                val ox = b.left + (b.width() - s) / 2f
                val oy = b.top + (b.height() - s) / 2f
                drawBlock(canvas, ox, oy, s)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(cf: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }

    private fun strokePaint(color: Int, size: Float, ratio: Float = 0.095f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = (size * ratio).coerceAtLeast(1.8f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Clean Circular Play Icon matching the new Launcher Icon
    fun appLogo(sizePx: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val cx = ox + s * 0.50f
        val cy = oy + s * 0.50f
        val r = s * 0.45f
        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                ox + s * 0.10f, oy + s * 0.10f, ox + s * 0.90f, oy + s * 0.90f,
                intArrayOf(Color.parseColor("#FF587C"), Color.parseColor("#FF2952"), Color.parseColor("#6E54FF")),
                null, Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(cx, cy, r, circlePaint)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (s * 0.045f).coerceAtLeast(1.2f)
            color = Color.parseColor("#88FFFFFF")
        }
        c.drawCircle(cx, cy, r - rimPaint.strokeWidth * 0.5f, rimPaint)
        val playPath = Path().apply {
            moveTo(ox + s * 0.40f, oy + s * 0.31f)
            lineTo(ox + s * 0.72f, oy + s * 0.50f)
            lineTo(ox + s * 0.40f, oy + s * 0.69f)
            close()
        }
        val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        c.drawPath(playPath, playPaint)
    }

    fun copy(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.09f)
        c.drawRoundRect(RectF(ox + s * 0.34f, oy + s * 0.30f, ox + s * 0.82f, oy + s * 0.84f), s * 0.10f, s * 0.10f, sp)
        val back = Path().apply {
            moveTo(ox + s * 0.66f, oy + s * 0.30f)
            lineTo(ox + s * 0.66f, oy + s * 0.22f)
            quadTo(ox + s * 0.66f, oy + s * 0.16f, ox + s * 0.58f, oy + s * 0.16f)
            lineTo(ox + s * 0.24f, oy + s * 0.16f)
            quadTo(ox + s * 0.18f, oy + s * 0.16f, ox + s * 0.18f, oy + s * 0.24f)
            lineTo(ox + s * 0.18f, oy + s * 0.64f)
            quadTo(ox + s * 0.18f, oy + s * 0.70f, ox + s * 0.24f, oy + s * 0.70f)
            lineTo(ox + s * 0.34f, oy + s * 0.70f)
        }
        c.drawPath(back, sp)
    }

    fun refresh(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        val oval = RectF(ox + s * 0.18f, oy + s * 0.18f, ox + s * 0.82f, oy + s * 0.82f)
        c.drawArc(oval, -55f, 290f, false, sp)
        c.drawLine(ox + s * 0.68f, oy + s * 0.14f, ox + s * 0.80f, oy + s * 0.28f, sp)
        c.drawLine(ox + s * 0.62f, oy + s * 0.32f, ox + s * 0.80f, oy + s * 0.28f, sp)
    }

    fun link(sizePx: Int, color: Int): Drawable = vector(sizePx) { c, ox, oy, s ->
        val sp = strokePaint(color, s, 0.095f)
        c.drawRoundRect(RectF(ox + s * 0.14f, oy + s * 0.36f, ox + s * 0.52f, oy + s * 0.64f), s * 0.14f, s * 0.14f, sp)
        c.drawRoundRect(RectF(ox + s * 0.48f, oy + s * 0.36f, ox + s * 0.86f, oy + s * 0.64f), s * 0.14f, s * 0.14f, sp)
        c.drawLine(ox + s * 0.38f, oy + s * 0.50f, ox + s * 0.62f, oy + s * 0.50f, sp)
    }
}

// Local On-Device Taste & Personalized Home Feed Engine (with 1-Tap Reset in Settings)
object FeedPersonalizer {
    private const val PREF = "playtube_taste_prefs"
    private const val KEY_SCORES = "interest_scores_v1"
    private const val KEY_REFRESH_SEED = "refresh_seed_v1"
    @Volatile private var pendingResetRefresh = false

    private val stopWords = setOf(
        "the", "and", "for", "with", "from", "this", "that", "your", "you", "our", "are",
        "official", "video", "videos", "song", "songs", "full", "new", "latest", "best",
        "hd", "4k", "8k", "audio", "lyric", "lyrics", "lyrical", "status", "shorts", "short",
        "youtube", "music", "live", "part", "episode", "ep", "mix", "remix", "lofi", "slowed",
        "reverb", "viral", "trending", "hits", "hit", "superhit", "nonstop", "dj", "feat", "ft"
    )
    private val cleanRegex = Regex("[^\\p{L}\\p{N}\\s]+")
    private val spaceRegex = Regex("\\s+")

    fun recordWatch(ctx: Context, title: String, channel: String) {
        val rawTitle = title.trim()
        val rawChannel = channel.trim()
        if (rawTitle.isBlank() && rawChannel.isBlank()) return
        if (rawTitle.equals("Loading...", true) || rawTitle.equals("PlayTube", true)) return

        val prefs = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val obj = try { JSONObject(prefs.getString(KEY_SCORES, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

        fun addWeight(key: String, delta: Int) {
            val k = key.trim()
            if (k.length < 3 || k.length > 42) return
            val cur = obj.optInt(k, 0)
            obj.put(k, (cur + delta).coerceAtMost(500))
        }

        // 1. Channel name carries strong signal
        if (rawChannel.length >= 3 && !rawChannel.equals("YouTube", true)) {
            val cleanCh = rawChannel.split("•", "·", "|").firstOrNull()?.trim().orEmpty()
            if (cleanCh.length >= 3 && !cleanCh.contains("views", true)) {
                addWeight(cleanCh, 4)
            }
        }

        // 2. Meaningful words & two-word phrases (supports Gujarati, Hindi & English!)
        val cleaned = cleanRegex.replace(rawTitle, " ").trim()
        val words = spaceRegex.split(cleaned).filter { w ->
            w.length >= 3 && !w.all { it.isDigit() } && w.lowercase(Locale.US) !in stopWords
        }
        if (words.size >= 2) {
            addWeight("${words[0]} ${words[1]}", 3)
        }
        words.take(4).forEach { w -> addWeight(w, 1) }

        // Keep top 40 highest-scoring tastes so preferences stay tiny & fast
        val entries = mutableListOf<Pair<String, Int>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            entries.add(k to obj.optInt(k, 0))
        }
        entries.sortByDescending { it.second }
        val trimmed = JSONObject()
        entries.take(40).forEach { (k, v) -> trimmed.put(k, v) }
        prefs.edit().putString(KEY_SCORES, trimmed.toString()).apply()
    }

    fun getTopQueries(ctx: Context, count: Int = 3): List<String> {
        val prefs = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val obj = try { JSONObject(prefs.getString(KEY_SCORES, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val list = mutableListOf<Pair<String, Int>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optInt(k, 0)
            if (v >= 3) list.add(k to v)
        }
        list.sortByDescending { it.second }
        val chosen = mutableListOf<String>()
        for ((k, _) in list) {
            val low = k.lowercase(Locale.US)
            if (chosen.none { it.lowercase(Locale.US).contains(low) || low.contains(it.lowercase(Locale.US)) }) {
                chosen.add(k)
                if (chosen.size >= count) break
            }
        }
        return chosen
    }

    private val fallbackDiscoveryTopics = listOf(
        "Trending India music video",
        "New Gujarati songs 2026",
        "Latest Bollywood hit songs",
        "Gujarati comedy video",
        "Lofi chill songs Hindi",
        "Live concert India",
        "Viral shorts music mashup",
        "New romantic songs 2026",
        "Devotional bhajan Gujarati",
        "Top Indian podcasts and clips"
    )

    fun getNextInfiniteQuery(ctx: Context, activeChip: String, step: Int): String {
        val tastes = getTopQueries(ctx, 5)
        if (activeChip != "All") {
            val suffixes = listOf("latest", "new", "popular", "mix", "2026", "hits", "live")
            return "$activeChip ${suffixes[step % suffixes.size]}"
        }
        val pool = mutableListOf<String>()
        tastes.forEach { t ->
            pool.add(t)
            pool.add("$t new")
        }
        pool.addAll(fallbackDiscoveryTopics)
        return pool[step % pool.size]
    }

    fun hasPersonalization(ctx: Context): Boolean = getTopQueries(ctx, 1).isNotEmpty()

    fun reset(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
        pendingResetRefresh = true
    }

    fun consumeResetFlag(): Boolean {
        val was = pendingResetRefresh
        pendingResetRefresh = false
        return was
    }

    fun fetchPersonalizedHome(
        ctx: Context,
        forceRefresh: Boolean,
        onDone: (items: List<VideoItem>, continuation: String?, endpoint: String) -> Unit
    ) {
        val prefs = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val seed = if (forceRefresh) {
            val next = prefs.getInt(KEY_REFRESH_SEED, 0) + 1
            prefs.edit().putInt(KEY_REFRESH_SEED, next).apply()
            next
        } else {
            prefs.getInt(KEY_REFRESH_SEED, 0)
        }

        val topQueries = getTopQueries(ctx, 3)
        if (topQueries.isEmpty()) {
            NativeYouTubeApi.fetchHome(ctx) { page ->
                val list = if (forceRefresh && page.items.size > 4) {
                    val shift = (seed * 3) % page.items.size
                    val rotated = page.items.drop(shift) + page.items.take(shift)
                    rotated.chunked(6).flatMap { it.shuffled() }
                } else page.items
                onDone(list, page.continuation, page.endpoint)
            }
            return
        }

        // Rotate among top 3 learned interests on pull-to-refresh so every refresh feels genuinely fresh!
        val activeQueries = if (topQueries.size > 2) {
            val idx1 = seed % topQueries.size
            val idx2 = (seed + 1) % topQueries.size
            listOf(topQueries[idx1], topQueries[idx2])
        } else topQueries

        val totalTasks = activeQueries.size + 1
        val remaining = AtomicInteger(totalTasks)
        val handler = Handler(Looper.getMainLooper())
        val prefResults = arrayOfNulls<List<VideoItem>>(activeQueries.size)
        var primaryCont: String? = null
        var primaryEndpoint = "search"
        var homeItems: List<VideoItem> = emptyList()
        var homeCont: String? = null
        var homeEndpoint = "browse"

        fun finishIfReady() {
            if (remaining.decrementAndGet() != 0) return
            handler.post {
                val prefPool = mutableListOf<VideoItem>()
                val qLists = activeQueries.indices.map { i ->
                    val raw = prefResults[i].orEmpty()
                    if (forceRefresh && raw.size > 3) raw.shuffled() else raw
                }
                val maxLen = qLists.maxOfOrNull { it.size } ?: 0
                for (i in 0 until maxLen) {
                    for (ql in qLists) {
                        if (i < ql.size) prefPool.add(ql[i])
                    }
                }
                val discoveryPool = if (forceRefresh && homeItems.size > 3) homeItems.shuffled() else homeItems

                // Blend ~75% personalized (3 watched-taste videos) : ~25% general discovery (1 general video)
                val merged = mutableListOf<VideoItem>()
                val seen = HashSet<String>()
                var pIdx = 0
                var dIdx = 0
                while (pIdx < prefPool.size || dIdx < discoveryPool.size) {
                    var addedPref = 0
                    while (pIdx < prefPool.size && addedPref < 3) {
                        val it = prefPool[pIdx++]
                        if (seen.add(it.id)) {
                            merged.add(it)
                            addedPref++
                        }
                    }
                    var addedDisc = 0
                    while (dIdx < discoveryPool.size && addedDisc < 1) {
                        val it = discoveryPool[dIdx++]
                        if (seen.add(it.id)) {
                            merged.add(it)
                            addedDisc++
                        }
                    }
                    if (pIdx >= prefPool.size && addedDisc == 0) break
                }
                val cont = primaryCont ?: homeCont
                val ep = if (primaryCont != null) primaryEndpoint else homeEndpoint
                onDone(merged, cont, ep)
            }
        }

        activeQueries.forEachIndexed { idx, q ->
            NativeYouTubeApi.search(q) { page ->
                prefResults[idx] = page.items
                if (idx == 0 && !page.continuation.isNullOrBlank()) {
                    primaryCont = page.continuation
                    primaryEndpoint = page.endpoint
                }
                finishIfReady()
            }
        }
        NativeYouTubeApi.fetchHome(ctx) { page ->
            homeItems = page.items
            homeCont = page.continuation
            homeEndpoint = page.endpoint
            finishIfReady()
        }
    }
}

// Instagram-Style Bottom Share Sheet with Real Installed App Icons + Quick Copy Actions
object InstagramShareSheet {
    private val priorityPackages = listOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.instagram.android",
        "org.telegram.messenger", "com.google.android.apps.messaging",
        "com.samsung.android.messaging", "com.snapchat.android",
        "com.facebook.orca", "com.facebook.katana", "com.google.android.gm",
        "com.twitter.android", "com.linkedin.android"
    )

    @Suppress("DEPRECATION")
    fun show(
        ctx: Context,
        videoId: String,
        title: String,
        channel: String,
        thumbUrl: String = "",
        onDismiss: () -> Unit = {}
    ) {
        if (videoId.length != 11) return
        val shareUrl = "https://youtu.be/$videoId"
        val shareText = if (title.isNotBlank() && title != "Loading...") "$title\n$shareUrl" else shareUrl
        val resolvedThumb = thumbUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val isLand = UiIcons.isLandscape(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(18))
            background = PremiumGlass.rect(
                p.barTop, p.sheetBg, p.barStroke,
                if (isLand) dp(22).toFloat() else dp(26).toFloat(),
                dp(1), p.isDark
            )
        }

        // Top Grab Handle
        root.addView(View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(if (p.isDark) Color.parseColor("#44FFFFFF") else Color.parseColor("#33000000"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
        })

        // Video Preview Card (just like Instagram post preview at top of Share Sheet)
        val previewCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(10), dp(8))
            background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(16).toFloat(), dp(1), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#181A26"))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(10).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(42)).apply { marginEnd = dp(10) }
        }
        ThumbLoader.load(resolvedThumb, thumb)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(ctx).apply {
            text = title.ifBlank { "YouTube Video" }
            textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        infoCol.addView(TextView(ctx).apply {
            text = if (channel.isNotBlank()) "$channel  •  youtu.be/$videoId" else shareUrl
            textSize = 11f; setTextColor(p.textSecondary)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        previewCard.addView(thumb); previewCard.addView(infoCol)
        root.addView(previewCard)

        // Installed Share Apps Horizontal Strip (WhatsApp, Instagram, Telegram, SMS, Gmail, etc.)
        val pm = ctx.packageManager
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
            if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
        }
        val rawApps: List<ResolveInfo> = try { pm.queryIntentActivities(baseIntent, 0) } catch (_: Exception) { emptyList() }
        val seenPkgs = HashSet<String>()
        val sortedApps = rawApps
            .filter { it.activityInfo != null && it.activityInfo.packageName != ctx.packageName && seenPkgs.add(it.activityInfo.packageName) }
            .sortedBy { ri ->
                val idx = priorityPackages.indexOf(ri.activityInfo.packageName)
                if (idx >= 0) idx else 1000
            }
            .take(14)

        if (sortedApps.isNotEmpty()) {
            val appsScroll = HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(14)
                }
            }
            val appsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            sortedApps.forEach { ri ->
                val appCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        dialog.dismiss()
                        try {
                            val target = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                                if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
                                setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            ctx.startActivity(target)
                        } catch (_: Exception) {
                            try { ctx.startActivity(Intent.createChooser(baseIntent, "Share Video")) } catch (_: Exception) {}
                        }
                    }
                }
                val iconImg = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(try { ri.loadIcon(pm) } catch (_: Exception) { AppIcons.share(dp(24), p.textPrimary) })
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) }
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { bottomMargin = dp(5) }
                }
                val appName = TextView(ctx).apply {
                    text = try { ri.loadLabel(pm).toString() } catch (_: Exception) { "App" }
                    textSize = 10.5f; setTextColor(p.textPrimary); gravity = Gravity.CENTER
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                }
                appCol.addView(iconImg); appCol.addView(appName)
                appsRow.addView(appCol)
            }
            appsScroll.addView(appsRow)
            root.addView(appsScroll)
        }

        // Quick Action Pill Row: Copy Link | Copy Info | More Apps
        val actionsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun makeQuickAction(icon: Drawable, label: String, onClick: () -> Unit): IconPillButton {
            return IconPillButton(ctx, label, onClick).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                update(
                    icon, label, p.textPrimary,
                    PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
                )
            }
        }

        fun copyText(lbl: String, value: String) {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(lbl, value))
                Toast.makeText(ctx, "$lbl copied", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }

        val btnCopyLink = makeQuickAction(ExtraIcons.link(dp(15), p.textPrimary), "Copy Link") {
            copyText("Link", shareUrl)
            dialog.dismiss()
        }
        val btnCopyAll = makeQuickAction(ExtraIcons.copy(dp(15), p.textPrimary), "Copy Info") {
            copyText("Video info", shareText)
            dialog.dismiss()
        }
        val btnMore = makeQuickAction(AppIcons.share(dp(15), p.textPrimary), "More") {
            dialog.dismiss()
            try { ctx.startActivity(Intent.createChooser(baseIntent, "Share Video")) } catch (_: Exception) {}
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        actionsRow.addView(btnCopyLink); actionsRow.addView(btnCopyAll); actionsRow.addView(btnMore)
        root.addView(actionsRow)

        root.translationY = dp(64).toFloat()
        root.alpha = 0f
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (isLand) {
                UiIcons.applyDialogPosition(ctx, this)
            } else {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setGravity(Gravity.BOTTOM)
            }
        }
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(210L).setInterpolator(DecelerateInterpolator(1.9f)).start()
    }
}


object SmartVideoOptionsSheet {
    fun show(
        ctx: Context,
        item: VideoItem,
        isFav: Boolean,
        onPlayNext: () -> Unit,
        onAddQueue: () -> Unit,
        onToggleFavorite: () -> Unit,
        onDownload: () -> Unit,
        onShare: () -> Unit,
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }

        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(6), dp(8), dp(6))
            background = NeumorphStyle.inset(dp(14).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#181A26"))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(8).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(36)).apply { marginEnd = dp(8) }
        }
        ThumbLoader.load(item.thumbUrl.ifBlank { "https://i.ytimg.com/vi/${item.id}/hqdefault.jpg" }, thumb)
        val info = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = item.title; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(ctx).apply {
                text = item.channel; textSize = 10.5f; setTextColor(p.textSecondary)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
        }
        hdr.addView(thumb); hdr.addView(info)
        root.addView(hdr)

        fun addOption(icon: Drawable, label: String, onClick: () -> Unit) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = NeumorphStyle.raised(dp(14).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener { dialog.dismiss(); onClick() }
            }
            row.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(icon)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
            })
            row.addView(TextView(ctx).apply {
                text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
            root.addView(row)
        }

        addOption(
            UiIcons.heart(dp(16), if (isFav) Color.parseColor("#FF3B5C") else p.textPrimary, isFav),
            if (isFav) "Remove Like (Saved)" else "Like / Save to Favorites",
            onToggleFavorite
        )
        val inWl = WatchLaterStore.contains(ctx, item.id)
        addOption(
            AppIcons.history(dp(16), if (inWl) NeumorphStyle.accentColor(p.isDark) else p.textPrimary),
            if (inWl) "Remove from Watch Later" else "Save to Watch Later"
        ) {
            val saved = WatchLaterStore.toggle(ctx, item)
            Toast.makeText(ctx, if (saved) "Saved to Watch Later" else "Removed from Watch Later", Toast.LENGTH_SHORT).show()
        }
        addOption(UiIcons.download(dp(16), p.textPrimary), "Download (Audio / Video)", onDownload)
        addOption(UiIcons.skipNext(dp(16), p.textPrimary), "Play Next", onPlayNext)
        addOption(UiIcons.queueList(dp(16), p.textPrimary), "Add to Queue", onAddQueue)
        addOption(AppIcons.share(dp(16), p.textPrimary), "Share", onShare)
        addOption(AppIcons.close(dp(16), Color.parseColor("#EF4444")), "Hide this video") {
            BlockedContentStore.blockVideo(ctx, item)
            Toast.makeText(ctx, "Video hidden", Toast.LENGTH_SHORT).show()
        }
        addOption(AppIcons.close(dp(16), Color.parseColor("#F59E0B")), "Block similar videos") {
            val topics = BlockedContentStore.blockSimilar(ctx, item)
            val tag = topics.firstOrNull()?.let { " ($it)" } ?: ""
            Toast.makeText(ctx, "Blocked similar videos$tag", Toast.LENGTH_SHORT).show()
        }
        if (item.channel.isNotBlank()) {
            addOption(AppIcons.close(dp(16), Color.parseColor("#EF4444")), "Block channel: ${item.channel.take(22)}") {
                BlockedContentStore.blockChannel(ctx, item.channel)
                Toast.makeText(ctx, "Blocked ${item.channel}", Toast.LENGTH_SHORT).show()
            }
        }

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.setOnDismissListener { onDismiss() }
        dialog.showSafe()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}


// Full 4-Corner Rounded Frosted Glass Queue Popup (ZERO bottom clipping!)
object PremiumQueueSheet {
    fun show(
        ctx: Context,
        queue: List<VideoItem>,
        onPlayItem: (Int) -> Unit,
        onRemoveItem: (Int) -> Unit,
        onClearAll: () -> Unit,
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(16))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        }

        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        hdr.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.queueList(dp(17), p.textPrimary))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
        })
        val titleTv = TextView(ctx).apply {
            text = "Up Next Queue (${queue.size})"
            textSize = 14.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hdr.addView(titleTv)

        val btnClear = TextView(ctx).apply {
            text = "Clear"; textSize = 11.5f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FF4D6D"))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(12).toFloat(), dp(1), p.isDark)
            visibility = if (queue.isNotEmpty()) View.VISIBLE else View.GONE
            AppTheme.attachBounce(this)
            setOnClickListener {
                onClearAll()
                dialog.dismiss()
            }
        }
        hdr.addView(btnClear)
        root.addView(hdr)

        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun rebuild() {
            titleTv.text = "Up Next Queue (${queue.size})"
            btnClear.visibility = if (queue.isNotEmpty()) View.VISIBLE else View.GONE
            listCol.removeAllViews()
            if (queue.isEmpty()) {
                listCol.addView(TextView(ctx).apply {
                    text = "Queue is empty.\nTap 3 dots on any video to add it here."
                    textSize = 12.5f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                    setPadding(dp(12), dp(20), dp(12), dp(20))
                })
                return
            }
            queue.forEachIndexed { idx, item ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(7), dp(6), dp(7), dp(6))
                    background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(13).toFloat(), dp(1), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    AppTheme.attachBounce(this)
                    setOnClickListener { dialog.dismiss(); onPlayItem(idx) }
                }
                val thumb = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.parseColor("#181A26"))
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(8).toFloat()) }
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(64), dp(36)).apply { marginEnd = dp(8) }
                }
                ThumbLoader.load(item.thumbUrl.ifBlank { "https://i.ytimg.com/vi/${item.id}/hqdefault.jpg" }, thumb)
                val info = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                    addView(TextView(ctx).apply {
                        text = item.title; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(ctx).apply {
                        text = item.channel; textSize = 10.5f; setTextColor(p.textSecondary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                val rmBtn = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(14), p.textSecondary))
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        onRemoveItem(idx)
                        rebuild()
                    }
                }
                row.addView(thumb); row.addView(info); row.addView(rmBtn)
                listCol.addView(row)
            }
        }
        rebuild()

        val scroll = android.widget.ScrollView(ctx).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (queue.size > 4) UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(320))
                else ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(scroll)

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}
