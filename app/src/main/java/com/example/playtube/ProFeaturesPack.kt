package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// 1. Continue Watching Progress Store (Home Feed red progress bar + auto-resume!)
object WatchProgressStore {
    private const val PREF = "playtube_watch_progress_v1"
    private const val KEY_MAP = "progress_json"
    @Volatile private var memCache: LinkedHashMap<String, Pair<Long, Long>>? = null

    @Synchronized
    private fun loadMap(ctx: Context): LinkedHashMap<String, Pair<Long, Long>> {
        memCache?.let { return it }
        val map = LinkedHashMap<String, Pair<Long, Long>>()
        try {
            val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_MAP, "{}") ?: "{}"
            val obj = JSONObject(raw)
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                val arr = obj.optJSONArray(k) ?: continue
                if (arr.length() >= 2) {
                    map[k] = arr.optLong(0, 0L) to arr.optLong(1, 0L)
                }
            }
        } catch (_: Throwable) {}
        memCache = map
        return map
    }

    @Synchronized
    private fun persist(ctx: Context, map: LinkedHashMap<String, Pair<Long, Long>>) {
        try {
            val obj = JSONObject()
            val entries = map.entries.toList().takeLast(60)
            entries.forEach { (k, v) ->
                obj.put(k, JSONArray().put(v.first).put(v.second))
            }
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_MAP, obj.toString()).apply()
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun save(ctx: Context, videoId: String, posMs: Long, durMs: Long) {
        if (videoId.length != 11 || durMs < 15_000L) return
        val map = loadMap(ctx)
        val frac = posMs.toFloat() / durMs.toFloat()
        if (posMs < 5_000L || frac >= 0.94f) {
            if (map.remove(videoId) != null) persist(ctx, map)
            return
        }
        map.remove(videoId)
        map[videoId] = posMs to durMs
        while (map.size > 60) {
            val firstKey = map.keys.firstOrNull() ?: break
            map.remove(firstKey)
        }
        persist(ctx, map)
    }

    fun getFraction(ctx: Context, videoId: String): Float {
        if (videoId.length != 11) return 0f
        val pair = loadMap(ctx)[videoId] ?: return 0f
        if (pair.second <= 0L) return 0f
        return (pair.first.toFloat() / pair.second.toFloat()).coerceIn(0f, 1f)
    }

    fun getResumeMs(ctx: Context, videoId: String): Long {
        if (videoId.length != 11) return 0L
        val pair = loadMap(ctx)[videoId] ?: return 0L
        if (pair.second < 15_000L) return 0L
        val frac = pair.first.toFloat() / pair.second.toFloat()
        return if (pair.first >= 8_000L && frac < 0.93f) pair.first else 0L
    }
}

// 2. Watch Later Store & Pro Matte Sheet
data class WatchLaterEntry(
    val id: String,
    val title: String,
    val channel: String,
    val thumbUrl: String,
    val duration: String,
    val addedAtMs: Long
)

object WatchLaterStore {
    private const val PREF = "playtube_watch_later_v1"
    private const val KEY = "items_json"

    fun getAll(ctx: Context): MutableList<WatchLaterEntry> {
        val out = mutableListOf<WatchLaterEntry>()
        try {
            val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.length != 11) continue
                out.add(
                    WatchLaterEntry(
                        id = id,
                        title = o.optString("title").ifBlank { "YouTube Video" },
                        channel = o.optString("channel").ifBlank { "YouTube" },
                        thumbUrl = o.optString("thumb").ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
                        duration = o.optString("dur"),
                        addedAtMs = o.optLong("ts", 0L)
                    )
                )
            }
        } catch (_: Throwable) {}
        return out
    }

    private fun saveAll(ctx: Context, list: List<WatchLaterEntry>) {
        val arr = JSONArray()
        list.take(100).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("channel", e.channel)
                    .put("thumb", e.thumbUrl)
                    .put("dur", e.duration)
                    .put("ts", e.addedAtMs)
            )
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun contains(ctx: Context, videoId: String): Boolean =
        videoId.length == 11 && getAll(ctx).any { it.id == videoId }

    fun toggle(ctx: Context, item: VideoItem): Boolean {
        if (item.id.length != 11) return false
        val list = getAll(ctx)
        val existed = list.removeAll { it.id == item.id }
        if (!existed) {
            list.add(
                0,
                WatchLaterEntry(
                    id = item.id,
                    title = item.title,
                    channel = item.channel,
                    thumbUrl = item.thumbUrl.ifBlank { "https://i.ytimg.com/vi/${item.id}/hqdefault.jpg" },
                    duration = item.duration,
                    addedAtMs = System.currentTimeMillis()
                )
            )
        }
        saveAll(ctx, list)
        return !existed
    }

    fun remove(ctx: Context, videoId: String) {
        val list = getAll(ctx)
        if (list.removeAll { it.id == videoId }) saveAll(ctx, list)
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}

object WatchLaterSheet {
    fun show(ctx: Context, onPlayVideoId: (String) -> Unit) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(15))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val titleTv = TextView(ctx).apply {
            text = "Watch Later"
            textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClear = TextView(ctx).apply {
            text = "Clear"
            textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#EF4444"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = NeumorphStyle.raised(dp(10).toFloat(), p.isDark)
            AppTheme.attachBounce(this)
        }
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
            addView(titleTv); addView(btnClear)
        }
        root.addView(hdr)

        fun render() {
            listCol.removeAllViews()
            val items = WatchLaterStore.getAll(ctx)
            titleTv.text = "Watch Later (${items.size})"
            btnClear.visibility = if (items.isNotEmpty()) View.VISIBLE else View.GONE
            if (items.isEmpty()) {
                listCol.addView(TextView(ctx).apply {
                    text = "No videos saved yet.\nTap ⋮ or Long-Press any video on Home Feed -> Save to Watch Later."
                    textSize = 12.5f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                    setPadding(dp(14), dp(26), dp(14), dp(26))
                })
                return
            }
            items.forEach { e ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(6), dp(8))
                    background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        dialog.dismiss()
                        onPlayVideoId(e.id)
                    }
                }
                val thumb = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(p.thumbBg)
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(9).toFloat()) }
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(76), dp(44)).apply { marginEnd = dp(9) }
                }
                ThumbLoader.load(e.thumbUrl, thumb)
                val info = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                    addView(TextView(ctx).apply {
                        text = e.title; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                        maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(ctx).apply {
                        val d = if (e.duration.isNotBlank()) " • ${e.duration}" else ""
                        text = "${e.channel}$d"; textSize = 10.5f; setTextColor(p.textSecondary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                val rm = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(15), accent))
                    background = FluidTransitions.borderlessBg(ctx)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                    setOnClickListener {
                        WatchLaterStore.remove(ctx, e.id)
                        render()
                    }
                }
                row.addView(thumb); row.addView(info); row.addView(rm)
                listCol.addView(row)
            }
        }
        btnClear.setOnClickListener {
            WatchLaterStore.clear(ctx)
            render()
        }
        render()

        val scroll = ScrollView(ctx).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(360))
            )
        }
        root.addView(scroll)
        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}

// 3. Music Library Stats (Play Counts + Recently Played timestamps + Speed Persistence)
object MusicStatsStore {
    private const val PREF = "playtube_music_stats_v1"
    private const val KEY_COUNTS = "play_counts_json"
    private const val KEY_RECENT = "recent_played_json"
    private const val KEY_SPEED = "local_speed_f"
    private const val KEY_PITCH = "local_pitch_f"

    fun recordPlay(ctx: Context, songId: Long) {
        try {
            val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val cObj = JSONObject(sp.getString(KEY_COUNTS, "{}") ?: "{}")
            val k = songId.toString()
            cObj.put(k, cObj.optInt(k, 0) + 1)

            val rObj = JSONObject(sp.getString(KEY_RECENT, "{}") ?: "{}")
            rObj.put(k, System.currentTimeMillis())

            sp.edit()
                .putString(KEY_COUNTS, cObj.toString())
                .putString(KEY_RECENT, rObj.toString())
                .apply()
        } catch (_: Throwable) {}
    }

    fun getPlayCount(ctx: Context, songId: Long): Int {
        return try {
            val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_COUNTS, "{}") ?: "{}"
            JSONObject(raw).optInt(songId.toString(), 0)
        } catch (_: Throwable) { 0 }
    }

    fun getLastPlayedMs(ctx: Context, songId: Long): Long {
        return try {
            val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_RECENT, "{}") ?: "{}"
            JSONObject(raw).optLong(songId.toString(), 0L)
        } catch (_: Throwable) { 0L }
    }

    fun getSavedSpeed(ctx: Context): Float =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)

    fun getSavedPitch(ctx: Context): Float =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(KEY_PITCH, 1.0f).coerceIn(0.6f, 1.5f)

    fun saveSpeedPitch(ctx: Context, speed: Float, pitch: Float) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SPEED, speed.coerceIn(0.5f, 2.0f))
            .putFloat(KEY_PITCH, pitch.coerceIn(0.6f, 1.5f))
            .apply()
    }
}

// 4. Local Music Playback Speed & Slowed+Vibe Sheet
object MusicSpeedSheet {
    private data class SpeedPreset(val title: String, val sub: String, val speed: Float, val pitch: Float)

    private val presets = listOf(
        SpeedPreset("0.75x  Slow", "Deep chill slow tempo", 0.75f, 0.94f),
        SpeedPreset("0.85x  Slowed + Vibe", "Aesthetic slowed + warm low pitch", 0.85f, 0.90f),
        SpeedPreset("1.0x  Normal", "Original studio speed & pitch", 1.0f, 1.0f),
        SpeedPreset("1.15x  Fast", "Slightly upbeat rhythm", 1.15f, 1.0f),
        SpeedPreset("1.25x  Upbeat", "Energetic workout pace", 1.25f, 1.0f),
        SpeedPreset("1.35x  Nightcore", "Fast tempo + bright pitch", 1.35f, 1.14f)
    )

    fun formatTag(speed: Float): String {
        val s = String.format(Locale.US, "%.2fx", speed).replace(".00x", ".0x").replace("0x", "x")
        return if (s == "1x") "1.0x" else s
    }

    fun show(ctx: Context, onChanged: (Float) -> Unit = {}) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        root.addView(TextView(ctx).apply {
            text = "Music Speed & Slowed Vibe"
            textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
        })
        root.addView(TextView(ctx).apply {
            text = "Applies smoothly to all Local Music tracks"
            textSize = 11.5f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(11) }
        })

        val curSpd = LocalAudioPlayer.getPlaybackSpeed()
        val curPitch = LocalAudioPlayer.getPlaybackPitch()

        presets.forEach { pr ->
            val sel = kotlin.math.abs(curSpd - pr.speed) < 0.03f && kotlin.math.abs(curPitch - pr.pitch) < 0.05f
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = if (sel) NeumorphStyle.chipSelected(dp(15).toFloat(), p.isDark) else NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    MusicStatsStore.saveSpeedPitch(ctx, pr.speed, pr.pitch)
                    LocalAudioPlayer.setPlaybackSpeed(pr.speed, pr.pitch)
                    onChanged(pr.speed)
                    dialog.dismiss()
                }
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(ctx).apply {
                    text = pr.title; textSize = 13f; setTypeface(null, Typeface.BOLD)
                    setTextColor(if (sel) accent else p.textPrimary)
                })
                addView(TextView(ctx).apply {
                    text = pr.sub; textSize = 11f; setTextColor(p.textSecondary)
                })
            }
            val badge = TextView(ctx).apply {
                text = if (sel) "Active" else formatTag(pr.speed)
                textSize = 11f; setTypeface(null, Typeface.BOLD)
                setTextColor(if (sel) accent else p.textSecondary)
            }
            row.addView(col); row.addView(badge)
            root.addView(row)
        }

        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}

// 5. Batch Multi-Link Downloader Sheet (Queue multiple YouTube/Instagram/Direct links in 1 tap!)
object BatchDownloadSheet {
    fun show(ctx: Context, onQueued: () -> Unit = {}, onAudioSaved: () -> Unit = {}) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        root.addView(TextView(ctx).apply {
            text = "Batch Multi-Link Download"
            textSize = 16.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        })
        root.addView(TextView(ctx).apply {
            text = "Paste multiple YouTube, Instagram or direct links (one per line)"
            textSize = 11.5f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3); bottomMargin = dp(10)
            }
        })

        val input = EditText(ctx).apply {
            hint = "https://youtu.be/...\nhttps://www.instagram.com/reel/...\nhttps://example.com/file.mp4"
            textSize = 12.5f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted)
            gravity = Gravity.TOP or Gravity.START
            minLines = 5
            maxLines = 8
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.inset(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(136)).apply { bottomMargin = dp(11) }
        }
        root.addView(input)

        fun queueAll(mode: String) {
            val urls = input.text?.toString().orEmpty()
                .lines()
                .map { YoutubeStreamExtractor.extractFirstUrl(it) }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
                .distinct()
                .take(15)
            if (urls.isEmpty()) {
                Toast.makeText(ctx, "Paste at least 1 valid link", Toast.LENGTH_SHORT).show()
                return
            }
            val opt = when (mode) {
                "m4a" -> DownloadOption("Audio (M4A • HQ)", "Batch Audio", true, "bestaudio[ext=m4a]/bestaudio/best", "m4a", "0", "audio/mp4", "m4a", 0L, 0)
                "mp3" -> DownloadOption("Audio (MP3 • 320k)", "Batch MP3", true, "bestaudio/best", "mp3", "0", "audio/mpeg", "mp3", 0L, 0)
                else -> DownloadOption("Video HD (720p)", "Batch Video", false, "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/best[height<=720]/best", null, null, "video/mp4", "mp4", 0L, 720)
            }
            urls.forEachIndexed { idx, u ->
                val vid = YoutubeStreamExtractor.extractYouTubeId(u)
                val host = UriHostHelper.hostLabel(u)
                val fallbackTitle = if (vid.length == 11) "YouTube_${vid}" else "${host}_Batch_${idx + 1}"
                MediaDownloadManager.startDownload(
                    ctx = ctx,
                    videoId = vid,
                    title = fallbackTitle,
                    artist = host,
                    thumbUrl = if (vid.length == 11) "https://i.ytimg.com/vi/$vid/hqdefault.jpg" else "",
                    opt = opt,
                    mediaUrl = u,
                    onFinished = { ok, isAud -> if (ok && isAud) onAudioSaved() }
                )
            }
            Toast.makeText(ctx, "Queued ${urls.size} downloads!", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            onQueued()
        }

        val btnRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun makeAct(label: String, primary: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(if (primary) Color.WHITE else accent)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = if (primary) {
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#0A84FF"), Color.parseColor("#5E5CE6"))).apply {
                    cornerRadius = dp(14).toFloat()
                }
            } else {
                NeumorphStyle.raised(dp(14).toFloat(), p.isDark)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener { onClick() }
        }
        val bVid = makeAct("Video HD", true) { queueAll("video") }
        val bM4a = makeAct("M4A Audio", false) { queueAll("m4a") }
        val bMp3 = makeAct("MP3 320k", false) { queueAll("mp3") }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        }
        btnRow.addView(bVid); btnRow.addView(bM4a); btnRow.addView(bMp3)
        root.addView(btnRow)

        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}
