package com.example.playtube
import android.app.PendingIntent
import android.content.Intent

import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

data class DownloadOption(
    val label: String,
    val subLabel: String,
    val isAudio: Boolean,
    val formatSelector: String,
    val audioCodec: String?,
    val audioQuality: String?,
    val mimeType: String,
    val ext: String,
    val approxBytes: Long,
    val height: Int
)

data class ResolvedMediaInfo(
    val url: String,
    val title: String,
    val artist: String,
    val thumbUrl: String,
    val options: List<DownloadOption>
)

data class DownloadJobSpec(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbUrl: String,
    val opt: DownloadOption,
    val mediaUrl: String
)

data class DownloadProgressState(
    val jobId: Int,
    val mediaKey: String,
    val title: String,
    val qualityLabel: String,
    val isAudio: Boolean,
    val percent: Int,
    val downloadedMb: Double,
    val totalMb: Double,
    val remainingMb: Double,
    val speedText: String,
    val etaText: String,
    val statusText: String,
    val active: Boolean,
    val done: Boolean,
    val failed: Boolean,
    val fileUri: String = "",
    val mimeType: String = "",
    val paused: Boolean = false,
    val jobSpec: DownloadJobSpec? = null
)

// Live Download Progress & History Bus (drives Circular Watch Button, Notification & Download Tab)
object DownloadProgressBus {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val activeMap = LinkedHashMap<Int, DownloadProgressState>()
    private val recentCompleted = mutableListOf<DownloadProgressState>()

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    fun publish(state: DownloadProgressState) {
        synchronized(this) {
            if (state.active) {
                activeMap[state.jobId] = state
            } else {
                activeMap.remove(state.jobId)
                recentCompleted.removeAll { it.jobId == state.jobId }
                recentCompleted.add(0, state)
                if (recentCompleted.size > 25) recentCompleted.removeAt(recentCompleted.lastIndex)
            }
        }
        mainHandler.post {
            listeners.forEach { try { it() } catch (_: Throwable) {} }
        }
    }

    fun removeJob(jobId: Int) {
        synchronized(this) {
            activeMap.remove(jobId)
            recentCompleted.removeAll { it.jobId == jobId }
        }
        mainHandler.post {
            listeners.forEach { try { it() } catch (_: Throwable) {} }
        }
    }

    fun getActiveDownloads(): List<DownloadProgressState> = synchronized(this) {
        activeMap.values.toList().reversed()
    }

    fun getRecentDownloads(): List<DownloadProgressState> = synchronized(this) {
        recentCompleted.toList()
    }

    fun getStateForKey(key: String): DownloadProgressState? = synchronized(this) {
        if (key.isNotBlank()) {
            activeMap.values.lastOrNull { it.mediaKey == key }?.let { return it }
        }
        activeMap.values.lastOrNull()
    }
}

object YtDlpEngine {
    private const val PREF = "playtube_ytdlp_prefs"
    private const val KEY_LAST_UPD = "last_ytdlp_update_ms"
    private val initLock = Any()
    private val initExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var initialized = false
    @Volatile private var updatedThisSession = false

    fun warmup(ctx: Context) {
        val appCtx = ctx.applicationContext
        initExecutor.execute {
            ensureInitialized(appCtx)
            maybeAutoUpdate(appCtx, force = false)
        }
    }

    fun ensureInitialized(ctx: Context): Boolean {
        if (initialized) return true
        synchronized(initLock) {
            if (initialized) return true
            return try {
                val appCtx = ctx.applicationContext
                YoutubeDL.getInstance().init(appCtx)
                FFmpeg.getInstance().init(appCtx)
                initialized = true
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun maybeAutoUpdate(ctx: Context, force: Boolean): Boolean {
        if (!ensureInitialized(ctx)) return false
        val appCtx = ctx.applicationContext
        val prefs = appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_UPD, 0L)
        val now = System.currentTimeMillis()
        if (!force && (updatedThisSession || (now - lastMs < 12L * 60L * 60L * 1000L))) {
            return false
        }
        return try {
            YoutubeDL.getInstance().updateYoutubeDL(appCtx)
            updatedThisSession = true
            prefs.edit().putLong(KEY_LAST_UPD, System.currentTimeMillis()).apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun updateManualAsync(ctx: Context, onDone: (Boolean) -> Unit) {
        val appCtx = ctx.applicationContext
        initExecutor.execute {
            val ok = maybeAutoUpdate(appCtx, force = true)
            mainHandler.post { onDone(ok) }
        }
    }
}

object YoutubeStreamExtractor {
    private val executor = Executors.newCachedThreadPool()
    private val prefetchExecutor = Executors.newSingleThreadExecutor()
    private val infoCache = LruCache<String, ResolvedMediaInfo>(24)
    private val prefetchInFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    fun getCachedInfo(urlOrId: String): ResolvedMediaInfo? {
        val vid = extractYouTubeId(urlOrId).ifBlank { urlOrId }
        return infoCache.get(vid) ?: infoCache.get(urlOrId)
    }

    // Ultra-lightweight background prefetch: parses WebView streamingData (0 KB!) or ~15KB Innertube JSON
    fun prefetchYouTubeFormats(
        @Suppress("UNUSED_PARAMETER") ctx: Context,
        videoId: String,
        hintTitle: String,
        hintArtist: String,
        hintThumb: String,
        webStreamingJson: String? = null
    ) {
        if (videoId.length != 11) return
        if (infoCache.get(videoId) != null) return
        if (!prefetchInFlight.add(videoId)) return

        prefetchExecutor.execute {
            try {
                val url = "https://www.youtube.com/watch?v=$videoId"
                val thumb = hintThumb.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                var resolved: ResolvedMediaInfo? = null

                // Tier A: Parse live WebView streamingData directly (0 KB extra network!)
                if (!webStreamingJson.isNullOrBlank() && webStreamingJson != "null") {
                    try {
                        val cleaned = webStreamingJson.trim().let {
                            if (it.startsWith("\"") && it.endsWith("\"")) JSONObject("{\"v\":$it}").optString("v") else it
                        }
                        if (cleaned.startsWith("{")) {
                            val opts = parseStreamingDataFast(JSONObject(cleaned))
                            if (opts.isNotEmpty()) {
                                resolved = ResolvedMediaInfo(
                                    url,
                                    hintTitle.ifBlank { "YouTube Video" },
                                    hintArtist.ifBlank { "YouTube" },
                                    thumb,
                                    opts
                                )
                            }
                        }
                    } catch (_: Throwable) {}
                }

                // Tier B: Tiny ~15KB Innertube player JSON (only metadata, zero video bytes!)
                if (resolved == null) {
                    resolved = fetchFastYouTubeMetadata(videoId, hintTitle, hintArtist, thumb)
                }

                if (resolved != null) {
                    infoCache.put(videoId, resolved)
                    infoCache.put(url, resolved)
                }
            } finally {
                prefetchInFlight.remove(videoId)
            }
        }
    }

    private fun fetchFastYouTubeMetadata(
        videoId: String,
        hintTitle: String,
        hintArtist: String,
        hintThumb: String
    ): ResolvedMediaInfo? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L) gzip")
                setRequestProperty("X-YouTube-Client-Name", "28")
                setRequestProperty("X-YouTube-Client-Version", "1.61.48")
            }
            conn = c
            val body = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject()
                            .put("clientName", "ANDROID_VR")
                            .put("clientVersion", "1.61.48")
                            .put("hl", "en")
                            .put("gl", "IN")
                    )
                )
            }
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) return null
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val sd = root.optJSONObject("streamingData") ?: return null
            val vd = root.optJSONObject("videoDetails")
            val title = vd?.optString("title")?.trim().orEmpty().ifBlank { hintTitle.ifBlank { "YouTube Video" } }
            val artist = vd?.optString("author")?.trim().orEmpty().ifBlank { hintArtist.ifBlank { "YouTube" } }
            val durSec = vd?.optString("lengthSeconds")?.toDoubleOrNull() ?: 0.0
            val opts = parseStreamingDataFast(sd, durSec)
            if (opts.isEmpty()) return null
            ResolvedMediaInfo("https://www.youtube.com/watch?v=$videoId", title, artist, hintThumb, opts)
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseStreamingDataFast(sd: JSONObject, durationSec: Double = 0.0): List<DownloadOption> {
        val adaptive = sd.optJSONArray("adaptiveFormats") ?: JSONArray()
        val formats = sd.optJSONArray("formats") ?: JSONArray()

        var bestAudioKbps = 0
        var bestAudioBytes = 0L
        var bestDurSec = durationSec

        data class VMeta(val height: Int, val fps: Int, val bytes: Long)
        val vidMap = LinkedHashMap<Int, VMeta>()

        fun scanArr(arr: JSONArray) {
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType").lowercase(Locale.US)
                val len = f.optString("contentLength").toLongOrNull() ?: 0L
                val approxDurMs = f.optString("approxDurationMs").toLongOrNull() ?: 0L
                if (bestDurSec <= 0.0 && approxDurMs > 0L) bestDurSec = approxDurMs / 1000.0
                val br = f.optInt("averageBitrate", f.optInt("bitrate", 0))
                if (mime.startsWith("audio/")) {
                    val kbps = (br / 1000).coerceAtLeast(32)
                    if (kbps > bestAudioKbps) {
                        bestAudioKbps = kbps
                        if (len > 0L) bestAudioBytes = len
                    }
                } else if (mime.startsWith("video/")) {
                    val h = f.optInt("height", 0)
                    if (h !in 240..2160) continue
                    val fps = f.optInt("fps", 30)
                    val prev = vidMap[h]
                    val estLen = if (len > 0L) len else if (bestDurSec > 0.0 && br > 0) ((br / 8.0) * bestDurSec).toLong() else 0L
                    if (prev == null || estLen > prev.bytes) {
                        vidMap[h] = VMeta(h, fps, estLen)
                    }
                }
            }
        }
        scanArr(adaptive)
        scanArr(formats)
        if (vidMap.isEmpty() && bestAudioKbps == 0) return emptyList()

        val topKbps = bestAudioKbps.coerceAtLeast(128)
        val aBytes = if (bestAudioBytes > 0L) bestAudioBytes else if (bestDurSec > 0.0) ((topKbps * 1000.0 / 8.0) * bestDurSec).toLong() else 0L
        val mp3320 = if (bestDurSec > 0.0) ((320_000.0 / 8.0) * bestDurSec).toLong() else 0L
        val mp3192 = if (bestDurSec > 0.0) ((192_000.0 / 8.0) * bestDurSec).toLong() else 0L

        val audioList = listOf(
            DownloadOption("Best Quality M4A ($topKbps kbps)", "Native AAC Audio • Music/PlayTube", true, "bestaudio[ext=m4a]/bestaudio/best", "m4a", "0", "audio/mp4", "m4a", aBytes, 0),
            DownloadOption("Ultra HQ MP3 (320 kbps)", "FFmpeg MP3 • Music/PlayTube", true, "bestaudio/best", "mp3", "320K", "audio/mpeg", "mp3", mp3320, 0),
            DownloadOption("Standard MP3 (192 kbps)", "Balanced MP3 • Music/PlayTube", true, "bestaudio/best", "mp3", "192K", "audio/mpeg", "mp3", mp3192, 0)
        )

        val videoList = mutableListOf<DownloadOption>()
        val used = HashSet<Int>()
        for (targetH in listOf(2160, 1440, 1080, 720, 480, 360, 240)) {
            val match = vidMap.values.firstOrNull { abs(it.height - targetH) <= 55 && it.height !in used } ?: continue
            used.add(match.height)
            val h = match.height
            val qLbl = when {
                h >= 2100 -> "4K (2160p)"
                h >= 1400 -> "2K (1440p)"
                h >= 1020 -> if (match.fps >= 50) "1080p60 Full HD" else "1080p Full HD"
                h >= 680 -> if (match.fps >= 50) "720p60 HD" else "720p HD"
                else -> "${h}p"
            }
            val tot = if (match.bytes > 0L) match.bytes + aBytes else 0L
            videoList.add(
                DownloadOption(
                    label = "$qLbl MP4",
                    subLabel = "Turbo IDM • Movies/PlayTube",
                    isAudio = false,
                    formatSelector = "bestvideo[height<=$h][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=$h]+bestaudio/best[height<=$h]/best",
                    audioCodec = null,
                    audioQuality = null,
                    mimeType = "video/mp4",
                    ext = "mp4",
                    approxBytes = tot,
                    height = h
                )
            )
        }
        return if (videoList.isNotEmpty()) audioList + videoList else emptyList()
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val urlRegex = Regex("https?://[^\\s\"'<>]+")

    fun extractFirstUrl(raw: String): String {
        val cleaned = raw.trim()
        val m = Regex("https?://[^\\s<>\"'\\]\\)]+", RegexOption.IGNORE_CASE).find(cleaned)
        if (m != null) return m.value.trimEnd('.', ',', ';', '!', '?', ')', ']')
        val bare = Regex("(?:www\\.|instagram\\.com|instagr\\.am|youtu\\.be|youtube\\.com|facebook\\.com|fb\\.watch|x\\.com|twitter\\.com|threads\\.net|pin\\.it|reddit\\.com)[^\\s<>\"'\\]\\)]+", RegexOption.IGNORE_CASE).find(cleaned)
        if (bare != null) return "https://" + bare.value.trimEnd('.', ',', ';', '!', '?', ')', ']')
        return ""
    }

    fun isYouTubeUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return low.contains("youtube.com/") || low.contains("youtu.be/") || low.contains("music.youtube.com/")
    }

    fun extractYouTubeId(url: String): String {
        val m = Regex("(?:v=|youtu\\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})").find(url)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun defaultPresetOptions(): List<DownloadOption> = listOf(
        DownloadOption(
            label = "Best Quality M4A Audio",
            subLabel = "Original AAC • Music/PlayTube",
            isAudio = true,
            formatSelector = "bestaudio[ext=m4a]/bestaudio/best",
            audioCodec = "m4a",
            audioQuality = "0",
            mimeType = "audio/mp4",
            ext = "m4a",
            approxBytes = 0L,
            height = 0
        ),
        DownloadOption(
            label = "High Quality MP3 (320 kbps)",
            subLabel = "FFmpeg HQ MP3 • Music/PlayTube",
            isAudio = true,
            formatSelector = "bestaudio/best",
            audioCodec = "mp3",
            audioQuality = "320K",
            mimeType = "audio/mpeg",
            ext = "mp3",
            approxBytes = 0L,
            height = 0
        ),
        DownloadOption(
            label = "Best Quality Video (MP4)",
            subLabel = "Highest Available • Movies/PlayTube",
            isAudio = false,
            formatSelector = "bestvideo[vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo+bestaudio/best",
            audioCodec = null,
            audioQuality = null,
            mimeType = "video/mp4",
            ext = "mp4",
            approxBytes = 0L,
            height = 1080
        ),
        DownloadOption(
            label = "720p HD MP4",
            subLabel = "H.264 + AAC • Movies/PlayTube",
            isAudio = false,
            formatSelector = "bestvideo[height<=720][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best",
            audioCodec = null,
            audioQuality = null,
            mimeType = "video/mp4",
            ext = "mp4",
            approxBytes = 0L,
            height = 720
        ),
        DownloadOption(
            label = "480p MP4",
            subLabel = "Balanced Size • Movies/PlayTube",
            isAudio = false,
            formatSelector = "bestvideo[height<=480][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best",
            audioCodec = null,
            audioQuality = null,
            mimeType = "video/mp4",
            ext = "mp4",
            approxBytes = 0L,
            height = 480
        )
    )

    fun fetchMediaInfoAndOptions(
        ctx: Context,
        targetUrl: String,
        hintTitle: String = "",
        hintArtist: String = "",
        hintThumb: String = "",
        fallbackStreamingJson: String? = null,
        onResult: (ResolvedMediaInfo) -> Unit
    ) {
        val appCtx = ctx.applicationContext
        val cleanUrl = extractFirstUrl(targetUrl)
        val cached = getCachedInfo(cleanUrl)
        if (cached != null) {
            mainHandler.post { onResult(cached) }
            return
        }
        // Instant 0ms parse from live WebView streamingData if available (zero network delay!)
        if (!fallbackStreamingJson.isNullOrBlank() && fallbackStreamingJson != "null") {
            try {
                val cleaned = fallbackStreamingJson.trim().let {
                    if (it.startsWith("\"") && it.endsWith("\"")) JSONObject("{\"v\":$it}").optString("v") else it
                }
                if (cleaned.startsWith("{")) {
                    val opts = parseStreamingDataFast(JSONObject(cleaned))
                    if (opts.isNotEmpty()) {
                        val yid = extractYouTubeId(cleanUrl)
                        val info = ResolvedMediaInfo(
                            cleanUrl,
                            hintTitle.ifBlank { "YouTube Video" },
                            hintArtist.ifBlank { "YouTube" },
                            hintThumb.ifBlank { if (yid.length == 11) "https://i.ytimg.com/vi/$yid/hqdefault.jpg" else "" },
                            opts
                        )
                        if (yid.length == 11) infoCache.put(yid, info)
                        infoCache.put(cleanUrl, info)
                        mainHandler.post { onResult(info) }
                        return
                    }
                }
            } catch (_: Throwable) {}
        }
        executor.execute {
            // Fast check for direct APK / ZIP / PDF / MP4 / MP3 URLs -> 8-Thread IDM Turbo!
            val directProbe = IdmTurboDownloader.probeDirectFile(cleanUrl)
            if (directProbe != null) {
                val directOpt = DownloadOption(
                    label = "Turbo IDM Download (${directProbe.ext.uppercase(Locale.US)})",
                    subLabel = "8-Thread Direct • ${if (directProbe.isAudio) "Music" else if (directProbe.isVideo) "Movies" else "Downloads"}/PlayTube",
                    isAudio = directProbe.isAudio,
                    formatSelector = "__DIRECT_IDM__",
                    audioCodec = null,
                    audioQuality = null,
                    mimeType = directProbe.mimeType,
                    ext = directProbe.ext,
                    approxBytes = directProbe.contentLength,
                    height = if (directProbe.isVideo) 1080 else 0
                )
                val info = ResolvedMediaInfo(
                    directProbe.url,
                    directProbe.fileName,
                    UriHostHelper.hostLabel(cleanUrl),
                    "",
                    listOf(directOpt)
                )
                infoCache.put(cleanUrl, info)
                mainHandler.post { onResult(info) }
                return@execute
            }

            // Fast Instagram / Social preset so popup opens fast even if Python DNS hits [Errno 7]
            if (cleanUrl.lowercase(Locale.US).contains("instagram.com/")) {
                val igTitle = hintTitle.ifBlank { "Instagram Reel / Video" }
                val igOpts = listOf(
                    DownloadOption("Best Quality Audio (MP3)", "Turbo IDM / FFmpeg • Music/PlayTube", true, "bestaudio/best", "mp3", "320K", "audio/mpeg", "mp3", 0L, 0),
                    DownloadOption("Original HD Video (MP4)", "8-Thread IDM Turbo • Movies/PlayTube", false, "bestvideo+bestaudio/best", null, null, "video/mp4", "mp4", 0L, 1080),
                    DownloadOption("Standard Video (720p MP4)", "Fast Saver • Movies/PlayTube", false, "best[height<=720]/best", null, null, "video/mp4", "mp4", 0L, 720)
                )
                val info = ResolvedMediaInfo(cleanUrl, igTitle, "Instagram", hintThumb, igOpts)
                mainHandler.post { onResult(info) }
                return@execute
            }

            val ytId = extractYouTubeId(cleanUrl)
            if (ytId.length == 11) {
                val fast = fetchFastYouTubeMetadata(ytId, hintTitle, hintArtist, hintThumb.ifBlank { "https://i.ytimg.com/vi/$ytId/hqdefault.jpg" })
                if (fast != null) {
                    infoCache.put(ytId, fast)
                    infoCache.put(cleanUrl, fast)
                    mainHandler.post { onResult(fast) }
                    return@execute
                }
            }
            if (!YtDlpEngine.ensureInitialized(appCtx)) {
                mainHandler.post {
                    onResult(ResolvedMediaInfo(cleanUrl, hintTitle.ifBlank { "Media" }, hintArtist, hintThumb, defaultPresetOptions()))
                }
                return@execute
            }
            YtDlpEngine.maybeAutoUpdate(appCtx, force = false)

            var info = queryInfoWithYtDlp(cleanUrl, hintTitle, hintArtist, hintThumb)
            if (info == null) {
                if (YtDlpEngine.maybeAutoUpdate(appCtx, force = true)) {
                    info = queryInfoWithYtDlp(cleanUrl, hintTitle, hintArtist, hintThumb)
                }
            }
            if (info != null) { infoCache.put(cleanUrl, info); val yid = extractYouTubeId(cleanUrl); if (yid.length == 11) infoCache.put(yid, info) }
            val finalInfo = info ?: ResolvedMediaInfo(
                cleanUrl,
                hintTitle.ifBlank { "Shared Video" },
                hintArtist.ifBlank { UriHostHelper.hostLabel(cleanUrl) },
                hintThumb,
                defaultPresetOptions()
            )
            mainHandler.post { onResult(finalInfo) }
        }
    }

    private fun queryInfoWithYtDlp(
        targetUrl: String,
        hintTitle: String,
        hintArtist: String,
        hintThumb: String
    ): ResolvedMediaInfo? {
        return try {
            if (!isYouTubeUrl(targetUrl)) {
                UniversalMediaResolver.resolve(targetUrl, hintTitle, hintArtist, hintThumb)?.let { return it }
            }
            val req = YoutubeDLRequest(targetUrl).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--geo-bypass")
                addOption("--no-check-certificates")
                addOption("--socket-timeout", "12")
            }
            val res = YoutubeDL.getInstance().execute(req)
            val raw = res.out.trim()
            val start = raw.indexOf('{')
            if (start < 0) return null
            val root = JSONObject(raw.substring(start))
            val title = root.optString("title").trim().ifBlank { hintTitle.ifBlank { "Downloaded Media" } }
            val artist = root.optString("uploader").trim()
                .ifBlank { root.optString("channel").trim() }
                .ifBlank { hintArtist.ifBlank { UriHostHelper.hostLabel(targetUrl) } }
            val thumb = root.optString("thumbnail").trim().ifBlank { hintThumb }
            val opts = parseYtDlpJson(root)
            ResolvedMediaInfo(targetUrl, title, artist, thumb, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseYtDlpJson(root: JSONObject): List<DownloadOption> {
        val formats = root.optJSONArray("formats") ?: JSONArray()
        val durationSec = root.optDouble("duration", 0.0).coerceAtLeast(0.0)

        var bestAudioSize = 0L
        var bestAudioKbps = 0
        var bestOpusKbps = 0
        var bestOpusSize = 0L

        data class VidInfo(val height: Int, val fps: Int, val size: Long, val isAvc: Boolean, val hasAudio: Boolean)
        val videoByHeight = LinkedHashMap<Int, VidInfo>()

        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val vcodec = f.optString("vcodec", "none").lowercase(Locale.US)
            val acodec = f.optString("acodec", "none").lowercase(Locale.US)
            val ext = f.optString("ext", "").lowercase(Locale.US)
            val fSize = f.optLong("filesize", 0L).let { if (it > 0L) it else f.optLong("filesize_approx", 0L) }
            val tbr = f.optDouble("tbr", 0.0)
            val abr = f.optDouble("abr", tbr)
            val estBytes = if (fSize > 0L) fSize
            else if (durationSec > 0.0 && tbr > 0.0) ((tbr * 1000.0 / 8.0) * durationSec).toLong()
            else 0L

            if ((vcodec == "none" || vcodec.isBlank()) && acodec != "none" && acodec.isNotBlank()) {
                val kbps = abr.toInt().coerceAtLeast(32)
                if (ext == "m4a" || acodec.contains("mp4a")) {
                    if (kbps > bestAudioKbps) {
                        bestAudioKbps = kbps
                        bestAudioSize = estBytes
                    }
                } else {
                    if (kbps > bestOpusKbps) {
                        bestOpusKbps = kbps
                        bestOpusSize = estBytes
                    }
                }
            }

            if (vcodec != "none" && vcodec.isNotBlank()) {
                val h = f.optInt("height", 0)
                if (h !in 240..2160) continue
                val fps = f.optInt("fps", 30)
                val isAvc = vcodec.startsWith("avc") || vcodec.contains("h264")
                val hasAud = acodec != "none" && acodec.isNotBlank()
                val prev = videoByHeight[h]
                if (prev == null || (isAvc && !prev.isAvc) || (isAvc == prev.isAvc && estBytes > prev.size)) {
                    videoByHeight[h] = VidInfo(h, fps, estBytes, isAvc, hasAud)
                }
            }
        }

        val audioList = mutableListOf<DownloadOption>()
        val topKbps = maxOf(bestAudioKbps, bestOpusKbps, 128)
        val topAudioBytes = if (bestAudioSize > 0L) bestAudioSize else bestOpusSize
        audioList.add(
            DownloadOption(
                label = "Best Quality M4A (${if (bestAudioKbps > 0) bestAudioKbps else topKbps} kbps)",
                subLabel = "Native AAC Audio • Music/PlayTube",
                isAudio = true,
                formatSelector = "bestaudio[ext=m4a]/bestaudio/best",
                audioCodec = "m4a",
                audioQuality = "0",
                mimeType = "audio/mp4",
                ext = "m4a",
                approxBytes = topAudioBytes,
                height = 0
            )
        )
        val mp3Est320 = if (durationSec > 0.0) ((320_000.0 / 8.0) * durationSec).toLong() else 0L
        audioList.add(
            DownloadOption(
                label = "Ultra HQ MP3 (320 kbps)",
                subLabel = "FFmpeg MP3 • Music/PlayTube",
                isAudio = true,
                formatSelector = "bestaudio/best",
                audioCodec = "mp3",
                audioQuality = "320K",
                mimeType = "audio/mpeg",
                ext = "mp3",
                approxBytes = mp3Est320,
                height = 0
            )
        )
        val mp3Est192 = if (durationSec > 0.0) ((192_000.0 / 8.0) * durationSec).toLong() else 0L
        audioList.add(
            DownloadOption(
                label = "Standard MP3 (192 kbps)",
                subLabel = "Balanced MP3 • Music/PlayTube",
                isAudio = true,
                formatSelector = "bestaudio/best",
                audioCodec = "mp3",
                audioQuality = "192K",
                mimeType = "audio/mpeg",
                ext = "mp3",
                approxBytes = mp3Est192,
                height = 0
            )
        )

        val allowedHeights = listOf(2160, 1440, 1080, 720, 480, 360, 240)
        val videoList = mutableListOf<DownloadOption>()
        val usedHeights = HashSet<Int>()
        for (targetH in allowedHeights) {
            val match = videoByHeight.values.firstOrNull { abs(it.height - targetH) <= 55 && it.height !in usedHeights } ?: continue
            usedHeights.add(match.height)
            val h = match.height
            val qLbl = when {
                h >= 2100 -> "4K (2160p)"
                h >= 1400 -> "2K (1440p)"
                h >= 1020 -> if (match.fps >= 50) "1080p60 Full HD" else "1080p Full HD"
                h >= 680 -> if (match.fps >= 50) "720p60 HD" else "720p HD"
                else -> "${h}p"
            }
            val totalEst = if (match.size > 0L) {
                if (match.hasAudio) match.size else match.size + topAudioBytes
            } else 0L
            videoList.add(
                DownloadOption(
                    label = "$qLbl MP4",
                    subLabel = "Turbo IDM • Movies/PlayTube",
                    isAudio = false,
                    formatSelector = "bestvideo[height<=$h][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=$h]+bestaudio/best[height<=$h]/best",
                    audioCodec = null,
                    audioQuality = null,
                    mimeType = "video/mp4",
                    ext = "mp4",
                    approxBytes = totalEst,
                    height = h
                )
            )
        }
        // For vertical Reels/TikTok/Instagram videos with non-standard heights (e.g. 1280px, 1920px)
        if (videoList.isEmpty() && videoByHeight.isNotEmpty()) {
            videoByHeight.values.sortedByDescending { it.height }.take(4).forEach { match ->
                val h = match.height
                val totalEst = if (match.size > 0L) (if (match.hasAudio) match.size else match.size + topAudioBytes) else 0L
                videoList.add(
                    DownloadOption(
                        label = "${h}p HD MP4",
                        subLabel = "Original Quality • Movies/PlayTube",
                        isAudio = false,
                        formatSelector = "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best",
                        audioCodec = null,
                        audioQuality = null,
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = totalEst,
                        height = h
                    )
                )
            }
        }

        return if (videoList.isNotEmpty()) audioList + videoList else defaultPresetOptions()
    }
}

object UriHostHelper {
    fun hostLabel(url: String): String {
        return try {
            val h = URL(url).host.lowercase(Locale.US).removePrefix("www.").removePrefix("m.")
            when {
                h.contains("instagram") -> "Instagram"
                h.contains("youtube") || h.contains("youtu.be") -> "YouTube"
                h.contains("facebook") || h.contains("fb.") -> "Facebook"
                h.contains("twitter") || h == "x.com" -> "X"
                h.contains("reddit") -> "Reddit"
                else -> h.substringBefore('.').replaceFirstChar { it.uppercase() }.ifBlank { "Web" }
            }
        } catch (_: Exception) {
            "Web"
        }
    }
}

object NetworkCheckHelper {
    fun isOnline(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnected == true
            }
        } catch (_: Throwable) {
            true
        }
    }

    fun waitForInternet(
        ctx: Context,
        cancelFlag: java.util.concurrent.atomic.AtomicBoolean,
        pauseFlag: java.util.concurrent.atomic.AtomicBoolean,
        maxWaitMs: Long = 45_000L,
        onWaitTick: (secLeft: Int) -> Unit
    ): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < maxWaitMs) {
            if (cancelFlag.get() || pauseFlag.get()) return false
            if (isOnline(ctx)) return true
            val rem = ((maxWaitMs - (System.currentTimeMillis() - start)) / 1000L).toInt().coerceAtLeast(1)
            onWaitTick(rem)
            try { Thread.sleep(1500L) } catch (_: Throwable) { return false }
        }
        return isOnline(ctx)
    }
}

object MediaDownloadManager {
    private const val CHANNEL_ID = "playtube_downloads_channel"
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val notifCounter = AtomicInteger(3100)
    private val cancelFlags = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.atomic.AtomicBoolean>()
    private val pauseFlags = java.util.concurrent.ConcurrentHashMap<Int, java.util.concurrent.atomic.AtomicBoolean>()

    fun stableResumeKey(url: String, opt: DownloadOption): String {
        val raw = "$url|${opt.formatSelector}|${opt.ext}|${opt.audioCodec.orEmpty()}"
        return Integer.toHexString(raw.hashCode())
    }

    fun pauseDownload(jobId: Int) {
        pauseFlags[jobId]?.set(true)
        try { YoutubeDL.getInstance().destroyProcessById("pt_dl_$jobId") } catch (_: Throwable) {}
    
        DownloadProgressBus.getActiveDownloads().firstOrNull { it.jobId == jobId }?.let { cur ->
            DownloadProgressBus.publish(cur.copy(active = false, paused = true, speedText = "", statusText = "Paused — tap ▶ to resume"))
        }
    }

    fun resumeOrRetryDownload(ctx: Context, st: DownloadProgressState) {
        val spec = st.jobSpec ?: return
        DownloadProgressBus.removeJob(st.jobId)
        startDownload(
            ctx = ctx,
            videoId = spec.videoId,
            title = spec.title,
            artist = spec.artist,
            thumbUrl = spec.thumbUrl,
            opt = spec.opt,
            mediaUrl = spec.mediaUrl
        )
    }

    fun discardPausedJob(ctx: Context, st: DownloadProgressState) {
        DownloadProgressBus.removeJob(st.jobId)
        try {
            val nm = ctx.applicationContext.getSystemService(NotificationManager::class.java)
            nm.cancel(st.jobId)
        } catch (_: Throwable) {}
        st.jobSpec?.let { spec ->
            val resolvedUrl = spec.mediaUrl.ifBlank {
                if (spec.videoId.length == 11) "https://www.youtube.com/watch?v=${spec.videoId}" else spec.videoId
            }
            try {
                File(ctx.applicationContext.cacheDir, "pt_resume/${stableResumeKey(resolvedUrl, spec.opt)}").deleteRecursively()
            } catch (_: Throwable) {}
        }
    }

    private fun verifyPlayableFile(file: File, isGenericFile: Boolean): Boolean {
        if (!file.exists()) return false
        val len = file.length()
        if (isGenericFile) return len >= 256L
        if (len < 4096L) return false
        return try {
            val head = ByteArray(32)
            val read = FileInputStream(file).use { it.read(head) }
            if (read < 12) return false
            val ascii = String(head, 0, read, Charsets.ISO_8859_1)
            val trimmed = ascii.trimStart()
            if (trimmed.startsWith("<!DOCTYPE", true) || trimmed.startsWith("<html", true)) return false
            when (file.extension.lowercase(Locale.US)) {
                "mp4", "m4a", "mov" -> ascii.contains("ftyp")
                "webm", "mkv" -> (head[0].toInt() and 0xFF) == 0x1A && (head[1].toInt() and 0xFF) == 0x45
                "mp3" -> ascii.startsWith("ID3") ||
                    ((head[0].toInt() and 0xFF) == 0xFF && ((head[1].toInt() and 0xE0) == 0xE0))
                else -> true
            }
        } catch (_: Throwable) {
            true
        }
    }

    fun cancelDownload(jobId: Int) {
        cancelFlags[jobId]?.set(true)
        try { YoutubeDL.getInstance().destroyProcessById("pt_dl_$jobId") } catch (_: Throwable) {}
    
        DownloadProgressBus.removeJob(jobId)
    }
    private val sizeRegex = Regex("of\\s+~?\\s*([0-9.]+)\\s*(GiB|MiB|KiB|GB|MB|KB|B)", RegexOption.IGNORE_CASE)
    private val speedRegex = Regex("at\\s+([0-9.]+\\s*(?:GiB|MiB|KiB|GB|MB|KB|B)/s)", RegexOption.IGNORE_CASE)

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "PlayTube Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\n\\r]+"), " ").replace(Regex("\\s+"), " ").trim()
        return cleaned.take(60).ifBlank { "PlayTube_${System.currentTimeMillis()}" }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
        else String.format(Locale.US, "%d KB", (bytes / 1024L).coerceAtLeast(1L))
    }

    fun formatMb(mb: Double): String {
        if (mb <= 0.0) return "0.0 MB"
        return if (mb >= 1024.0) String.format(Locale.US, "%.2f GB", mb / 1024.0)
        else String.format(Locale.US, "%.1f MB", mb)
    }

    private fun parseSizeMb(line: String): Double {
        val m = sizeRegex.find(line) ?: return 0.0
        val value = m.groupValues[1].toDoubleOrNull() ?: return 0.0
        val unit = m.groupValues[2].lowercase(Locale.US)
        return when {
            unit.startsWith("g") -> value * 1024.0
            unit.startsWith("m") -> value
            unit.startsWith("k") -> value / 1024.0
            else -> value / (1024.0 * 1024.0)
        }
    }

    private fun parseSpeedText(line: String): String {
        val raw = speedRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
        return raw.replace("MiB", "MB", true).replace("KiB", "KB", true).replace("GiB", "GB", true)
    }

    private fun formatEta(sec: Long): String {
        if (sec <= 0L) return ""
        val m = sec / 60L
        val s = sec % 60L
        return if (m > 0L) "${m}m ${s}s" else "${s}s"
    }

    fun startDownload(
        ctx: Context,
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String,
        opt: DownloadOption,
        mediaUrl: String = "",
        capturedWebUrls: List<String> = emptyList(),
        onFinished: (success: Boolean, isAudio: Boolean) -> Unit = { _, _ -> }
    ) {
        val appCtx = ctx.applicationContext
        ensureChannel(appCtx)
        val nm = appCtx.getSystemService(NotificationManager::class.java)
        val notifId = notifCounter.incrementAndGet()
        val safeTitle = sanitizeFileName(title)
        val cleanArtist = artist.trim().ifBlank { "PlayTube" }
        val resolvedUrl = mediaUrl.ifBlank {
            if (videoId.length == 11) "https://www.youtube.com/watch?v=$videoId" else videoId
        }
        val mediaKey = videoId.ifBlank { resolvedUrl }
        val jobSpec = DownloadJobSpec(videoId, title, artist, thumbUrl, opt, resolvedUrl)
        val resumeKey = stableResumeKey(resolvedUrl, opt)

        fun pushState(
            pct: Int,
            dlMb: Double,
            totMb: Double,
            speed: String,
            eta: String,
            shortText: String,
            bigText: String,
            done: Boolean,
            failed: Boolean,
            savedUri: String = "",
            savedMime: String = opt.mimeType,
            paused: Boolean = false
        ) {
            val remMb = (totMb - dlMb).coerceAtLeast(0.0)
            val icon = when {
                failed -> android.R.drawable.stat_notify_error
                paused -> android.R.drawable.ic_media_pause
                done -> android.R.drawable.stat_sys_download_done
                else -> android.R.drawable.stat_sys_download
            }
            val b = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(safeTitle)
                .setContentText(shortText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setOnlyAlertOnce(true)
                .setOngoing(!done && !failed && !paused)
                .setAutoCancel(done || failed || paused)
            if (speed.isNotBlank() && !done && !failed && !paused) b.setSubText(speed)
            if (!done && !failed && !paused) {
                b.setProgress(100, pct.coerceIn(0, 100), pct < 0)
                val pausePi = PendingIntent.getBroadcast(
                    appCtx, notifId * 10 + 1,
                    Intent(appCtx, DownloadActionReceiver::class.java).apply {
                        action = DownloadActionReceiver.ACTION_PAUSE
                        putExtra(DownloadActionReceiver.EXTRA_JOB_ID, notifId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val cancelPi = PendingIntent.getBroadcast(
                    appCtx, notifId * 10 + 2,
                    Intent(appCtx, DownloadActionReceiver::class.java).apply {
                        action = DownloadActionReceiver.ACTION_CANCEL
                        putExtra(DownloadActionReceiver.EXTRA_JOB_ID, notifId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                b.addAction(android.R.drawable.ic_media_pause, "Pause", pausePi)
                b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPi)
            } else if (paused || failed) {
                val resumePi = PendingIntent.getBroadcast(
                    appCtx, notifId * 10 + 3,
                    Intent(appCtx, DownloadActionReceiver::class.java).apply {
                        action = DownloadActionReceiver.ACTION_RESUME
                        putExtra(DownloadActionReceiver.EXTRA_JOB_ID, notifId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val cancelPi = PendingIntent.getBroadcast(
                    appCtx, notifId * 10 + 2,
                    Intent(appCtx, DownloadActionReceiver::class.java).apply {
                        action = DownloadActionReceiver.ACTION_CANCEL
                        putExtra(DownloadActionReceiver.EXTRA_JOB_ID, notifId)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                b.addAction(android.R.drawable.ic_media_play, if (failed) "Retry" else "Resume", resumePi)
                b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPi)
            }
            try { nm.notify(notifId, b.build()) } catch (_: Exception) {}

            DownloadProgressBus.publish(
                DownloadProgressState(
                    jobId = notifId,
                    mediaKey = mediaKey,
                    title = safeTitle,
                    qualityLabel = opt.label,
                    isAudio = opt.isAudio,
                    percent = pct.coerceIn(0, 100),
                    downloadedMb = dlMb,
                    totalMb = totMb,
                    remainingMb = remMb,
                    speedText = speed,
                    etaText = eta,
                    statusText = shortText,
                    active = !done && !failed && !paused,
                    done = done,
                    failed = failed,
                    fileUri = savedUri,
                    mimeType = savedMime,
                    paused = paused,
                    jobSpec = jobSpec
                )
            )
        }

        mainHandler.post {
            Toast.makeText(appCtx, "Downloading ${opt.label}...", Toast.LENGTH_SHORT).show()
        }
        val initTotalMb = if (opt.approxBytes > 0L) opt.approxBytes / (1024.0 * 1024.0) else 0.0
        pushState(
            pct = 0,
            dlMb = 0.0,
            totMb = initTotalMb,
            speed = "",
            eta = "",
            shortText = "Starting ${opt.label}...",
            bigText = "Preparing ${opt.label}...",
            done = false,
            failed = false
        )

        executor.execute {
            val jobDir = File(appCtx.cacheDir, "pt_resume/$resumeKey").apply { mkdirs() }
            val myCancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
            cancelFlags[notifId] = myCancelFlag
            val myPauseFlag = java.util.concurrent.atomic.AtomicBoolean(false)
            pauseFlags[notifId] = myPauseFlag
            var lastKnownPct = 0
            var ok = false
            var errMsg = "Download error"
            var finalTotalMb = initTotalMb

            try {
                if (!YtDlpEngine.ensureInitialized(appCtx)) {
                    errMsg = "Engine init failed"
                    throw IllegalStateException(errMsg)
                }

                fun formatSpeedBps(bps: Long): String {
                    if (bps <= 0L) return ""
                    val mb = bps / (1024.0 * 1024.0)
                    return if (mb >= 1.0) String.format(Locale.US, "%.1f MB/s", mb)
                    else String.format(Locale.US, "%d KB/s", (bps / 1024L).coerceAtLeast(1L))
                }

                fun runDirectIdmDownload(directUrl: String, targetExt: String): File? {
                    val destFile = File(jobDir, "media.$targetExt")
                    try { destFile.delete() } catch (_: Exception) {}
                    val err = IdmTurboDownloader.downloadTurbo(directUrl, destFile, threads = 8, cancelFlag = myCancelFlag, pauseFlag = myPauseFlag) { p, dlB, totB, spdBps, etaSec ->
                        lastKnownPct = p
                        val dlMb = dlB / (1024.0 * 1024.0)
                        val totMb = totB / (1024.0 * 1024.0)
                        if (totMb > 0.0) finalTotalMb = totMb
                        val remMb = (totMb - dlMb).coerceAtLeast(0.0)
                        val spdStr = formatSpeedBps(spdBps)
                        val etaStr = formatEta(etaSec)
                        val spdPart = if (spdStr.isNotBlank()) " • $spdStr" else ""
                        val etaPart = if (etaStr.isNotBlank()) " • $etaStr left" else ""
                        val shortLine = if (totMb > 0.0) "$p% • ${formatMb(dlMb)} / ${formatMb(totMb)} (${formatMb(remMb)} left)" else "$p% downloaded$spdPart"
                        val fullLine = if (totMb > 0.0) "IDM 8-Thread: ${formatMb(dlMb)} / ${formatMb(totMb)}\nRemaining: ${formatMb(remMb)}$spdPart$etaPart" else "IDM 8-Thread downloading...$spdPart"
                        pushState(p, dlMb, totMb, spdStr, etaStr, shortLine, fullLine, done = false, failed = false)
                    }
                    return if (err == null && destFile.exists() && destFile.length() > 256L) destFile else {
                        errMsg = err ?: "IDM download error"
                        null
                    }
                }

                fun runYtDlpDownload(useFastMobileClient: Boolean = true): File? {
                    // Keep .part files inside jobDir for byte-accurate resume!
                    val req = YoutubeDLRequest(resolvedUrl).apply {
                        addOption("--no-playlist")
                        addOption("--no-mtime")
                        addOption("--continue")
                        addOption("--no-warnings")
                        addOption("--geo-bypass")
                        addOption("--no-check-certificates")
                        addOption("--add-metadata")
                        addOption("--concurrent-fragments", "12")
                        addOption("--http-chunk-size", "10485760")
                        addOption("--retries", "10")
                        addOption("--fragment-retries", "10")
                        addOption("--retry-sleep", "3")
                        addOption("--socket-timeout", "12")
                        if (useFastMobileClient && YoutubeStreamExtractor.isYouTubeUrl(resolvedUrl)) {
                            addOption("--extractor-args", "youtube:player_client=android_vr,ios,tv_embedded,web_embedded")
                        }
                        addOption("-f", if (UniversalMediaResolver.isDirectOption(opt.formatSelector)) (if (opt.isAudio) "bestaudio/best" else "best[ext=mp4]/best") else opt.formatSelector)
                        if (opt.isAudio) {
                            addOption("-x")
                            addOption("--audio-format", opt.audioCodec ?: "m4a")
                            addOption("--audio-quality", opt.audioQuality ?: "0")
                            if (useFastMobileClient) {
                                addOption("--embed-thumbnail")
                                addOption("--convert-thumbnails", "jpg")
                                addOption("--embed-metadata")
                            }
                            addOption("--postprocessor-args", "ffmpeg:-threads 4")
                        } else {
                            addOption("--merge-output-format", "mp4")
                            addOption("--postprocessor-args", "ffmpeg:-threads 4")
                        }
                        addOption("-o", File(jobDir, "media.%(ext)s").absolutePath)
                    }

                    var lastEmitMs = 0L
                    var lastPct = -1
                    var knownTotalMb = initTotalMb
                    var knownSpeed = ""
                    val pid = "pt_dl_$notifId"

                    YoutubeDL.getInstance().execute(req, pid) { progress, etaSec, line ->
                        val parsedMb = parseSizeMb(line)
                        if (parsedMb > 0.0) {
                            knownTotalMb = parsedMb
                            finalTotalMb = parsedMb
                        }
                        val sp = parseSpeedText(line)
                        if (sp.isNotBlank()) knownSpeed = sp

                        val p = progress.toInt().coerceIn(0, 99)
                        val now = System.currentTimeMillis()
                        if ((p != lastPct && now - lastEmitMs >= 260L) || p >= 98) {
                            lastPct = p
                            lastKnownPct = p
                            lastEmitMs = now
                            val dlMb = if (knownTotalMb > 0.0) (knownTotalMb * p) / 100.0 else 0.0
                            val remMb = (knownTotalMb - dlMb).coerceAtLeast(0.0)
                            val etaStr = formatEta(etaSec)

                            val shortLine: String
                            val fullLine: String
                            if (p >= 98) {
                                shortLine = "99% • Merging with FFmpeg..."
                                fullLine = "Merging ${opt.label} with FFmpeg..."
                            } else if (knownTotalMb > 0.0) {
                                val spdPart = if (knownSpeed.isNotBlank()) " • $knownSpeed" else ""
                                val etaPart = if (etaStr.isNotBlank()) " • $etaStr left" else ""
                                shortLine = "$p% • ${formatMb(dlMb)} / ${formatMb(knownTotalMb)} (${formatMb(remMb)} left)"
                                fullLine = "Downloaded: ${formatMb(dlMb)} / ${formatMb(knownTotalMb)}\n${p}% complete • ${formatMb(remMb)} left$spdPart$etaPart"
                            } else {
                                val etaPart = if (etaStr.isNotBlank()) " • $etaStr left" else ""
                                shortLine = "$p% downloaded • ${100 - p}% left$etaPart"
                                fullLine = "Downloading ${opt.label}: $p% done (${100 - p}% remaining)$etaPart"
                            }
                            pushState(p, dlMb, knownTotalMb, knownSpeed, etaStr, shortLine, fullLine, done = false, failed = false)
                        }
                    }

                    return jobDir.listFiles()
                        ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                        ?.maxByOrNull { it.length() }
                }

                var outFile: File? = null
                val isDirectFile = (opt.formatSelector == "__DIRECT_IDM__")
                val isInstagramOrSocial = !YoutubeStreamExtractor.isYouTubeUrl(resolvedUrl)

                if (isDirectFile) {
                    outFile = runDirectIdmDownload(resolvedUrl, opt.ext)
                } else if (isInstagramOrSocial) {
                    // Priority 1 for Instagram/FB/TikTok/X: Native Android JVM Resolver + 8-Thread IDM (ZERO [Errno 7]!)
                    pushState(0, 0.0, finalTotalMb, "", "", "Connecting IDM Turbo...", "Resolving media with native Android DNS...", done = false, failed = false)
                    val resolvedPair = IdmTurboDownloader.resolveSocialDirectUrl(resolvedUrl, opt.isAudio, opt.height)
                    if (resolvedPair != null) {
                        outFile = runDirectIdmDownload(resolvedPair.first, opt.ext)
                    }
                    // Priority 2 fallback: yt-dlp with --force-ipv4
                    if (outFile == null && !myCancelFlag.get()) {
                        outFile = try { runYtDlpDownload(useFastMobileClient = false) } catch (e: Throwable) {
                            errMsg = e.message?.lines()?.lastOrNull { it.isNotBlank() }?.take(70) ?: "Instagram link blocked"
                            null
                        }
                    }
                } else {
                    // PRIORITY 1: 100% Native Kotlin Innertube + 8-Thread IDM + Android MediaMuxer (2-6 sec, zero Python!)
                    val fastVidId = videoId.ifBlank { YoutubeStreamExtractor.extractYouTubeId(resolvedUrl) }
                    if (fastVidId.length == 11) {
                        pushState(0, 0.0, finalTotalMb, "", "", "Turbo IDM connecting...", "Connecting 8-Thread Native Turbo Engine...", done = false, failed = false)
                        outFile = FastNativeDownloader.downloadYouTubeFast(
                            ctx = appCtx,
                            videoId = fastVidId,
                            title = safeTitle,
                            artist = cleanArtist,
                            thumbUrl = thumbUrl,
                            opt = opt,
                            jobDir = jobDir,
                            cancelFlag = myCancelFlag,
                            pauseFlag = myPauseFlag,
                            capturedWebUrls = capturedWebUrls
                        ) { p, dlB, totB, spdBps, etaSec, stage ->
                            lastKnownPct = p
                            val dlMb = dlB / (1024.0 * 1024.0)
                            val totMb = totB / (1024.0 * 1024.0)
                            if (totMb > 0.0) finalTotalMb = totMb
                            val remMb = (totMb - dlMb).coerceAtLeast(0.0)
                            val spdStr = formatSpeedBps(spdBps)
                            val etaStr = formatEta(etaSec)
                            val spdPart = if (spdStr.isNotBlank()) " • $spdStr" else ""
                            val etaPart = if (etaStr.isNotBlank()) " • $etaStr left" else ""
                            val shortLine = if (p >= 95) "$p% • $stage"
                            else if (totMb > 0.0) "$p% • ${formatMb(dlMb)} / ${formatMb(totMb)} (${formatMb(remMb)} left)"
                            else "$p% • $stage$spdPart"
                            val fullLine = if (p >= 95) "$stage"
                            else if (totMb > 0.0) "$stage: ${formatMb(dlMb)} / ${formatMb(totMb)}\nRemaining: ${formatMb(remMb)}$spdPart$etaPart"
                            else "$stage...$spdPart"
                            pushState(p, dlMb, totMb, spdStr, etaStr, shortLine, fullLine, done = false, failed = false)
                        }
                    }

                    // PRIORITY 2 fallback (only if native Innertube couldn't extract special video)
                    if (outFile == null && !myCancelFlag.get() && !myPauseFlag.get()) {
                        outFile = try {
                            runYtDlpDownload(useFastMobileClient = true)
                        } catch (firstErr: Throwable) {
                        if (myCancelFlag.get()) { errMsg = "Cancelled"; throw IllegalStateException(errMsg) }
                        errMsg = firstErr.message?.lines()?.lastOrNull { it.isNotBlank() }?.take(70) ?: "yt-dlp error"
                        var backup: File? = null
                        try {
                            pushState(0, 0.0, finalTotalMb, "", "", "Trying IDM Turbo route...", "Switching to IDM 8-thread route...", done = false, failed = false)
                            val cobaltRes = IdmTurboDownloader.resolveSocialDirectUrl(resolvedUrl, opt.isAudio, opt.height)
                            if (cobaltRes != null) backup = runDirectIdmDownload(cobaltRes.first, opt.ext)
                        } catch (_: Throwable) {}
                        if (backup == null && !myCancelFlag.get()) {
                            try {
                                backup = runYtDlpDownload(useFastMobileClient = false)
                            } catch (_: Throwable) {
                                if (myCancelFlag.get()) { errMsg = "Cancelled"; throw IllegalStateException(errMsg) }
                                pushState(0, 0.0, finalTotalMb, "", "", "Updating engine & retrying...", "Updating yt-dlp engine & retrying...", done = false, failed = false)
                                if (YtDlpEngine.maybeAutoUpdate(appCtx, force = true)) {
                                    backup = try { runYtDlpDownload(useFastMobileClient = true) } catch (_: Throwable) { null }
                                }
                            }
                        }
                        backup
                        }
                    }
                }
                if (outFile == null && !myCancelFlag.get() && !myPauseFlag.get() && (UniversalMediaResolver.isDirectOption(opt.formatSelector) || !YoutubeStreamExtractor.isYouTubeUrl(resolvedUrl))) {
                    outFile = UniversalMediaResolver.downloadUniversalFast(
                        ctx = appCtx,
                        sourceUrl = resolvedUrl,
                        title = safeTitle,
                        artist = cleanArtist,
                        thumbUrl = thumbUrl,
                        opt = opt,
                        jobDir = jobDir,
                        cancelFlag = myCancelFlag,
                        pauseFlag = myPauseFlag
                    ) { p, dlB, totB, spdBps, etaSec, stage ->
                            lastKnownPct = p
                            val dlMb = dlB / (1024.0 * 1024.0)
                            val totMb = totB / (1024.0 * 1024.0)
                            if (totMb > 0.0) finalTotalMb = totMb
                            val remMb = (totMb - dlMb).coerceAtLeast(0.0)
                            val spdStr = formatSpeedBps(spdBps)
                            val etaStr = formatEta(etaSec)
                            val spdPart = if (spdStr.isNotBlank()) " • $spdStr" else ""
                            val etaPart = if (etaStr.isNotBlank()) " • $etaStr left" else ""
                            val shortLine = if (p >= 95) "$p% • $stage"
                            else if (totMb > 0.0) "$p% • ${formatMb(dlMb)} / ${formatMb(totMb)} (${formatMb(remMb)} left)"
                            else "$p% • $stage$spdPart"
                            val fullLine = if (p >= 95) "$stage"
                            else if (totMb > 0.0) "$stage: ${formatMb(dlMb)} / ${formatMb(totMb)}\nRemaining: ${formatMb(remMb)}$spdPart$etaPart"
                            else "$stage...$spdPart"
                            pushState(p, dlMb, totMb, spdStr, etaStr, shortLine, fullLine, done = false, failed = false)
                        }
                }

                // If internet dropped mid-download, wait automatically up to 45s & resume cleanly!
                if (outFile == null && !myCancelFlag.get() && !myPauseFlag.get() && !NetworkCheckHelper.isOnline(appCtx)) {
                    val backOnline = NetworkCheckHelper.waitForInternet(appCtx, myCancelFlag, myPauseFlag, 45_000L) { sec ->
                        pushState(lastKnownPct, 0.0, finalTotalMb, "", "", "No internet • Auto-resuming (${sec}s)...", "Connection paused. Waiting for internet to auto-resume...", done = false, failed = false)
                    }
                    if (backOnline && !myCancelFlag.get() && !myPauseFlag.get()) {
                        pushState(lastKnownPct, 0.0, finalTotalMb, "", "", "Internet restored • Resuming...", "Resuming download from saved progress...", done = false, failed = false)
                        outFile = if (isDirectFile) {
                            runDirectIdmDownload(resolvedUrl, opt.ext)
                        } else {
                            try { runYtDlpDownload(useFastMobileClient = YoutubeStreamExtractor.isYouTubeUrl(resolvedUrl)) } catch (_: Throwable) { null }
                        }
                    }
                }

                // Verify playable media integrity before saving to Gallery / Music (prevents broken/unplayable videos!)
                if (outFile != null && !myCancelFlag.get() && !myPauseFlag.get()) {
                    val isGen = (opt.formatSelector == "__DIRECT_IDM__" && !opt.isAudio && !opt.mimeType.startsWith("video/"))
                    if (!verifyPlayableFile(outFile, isGen)) {
                        try { outFile.delete() } catch (_: Throwable) {}
                        errMsg = "Incomplete media file — tap ▶ to retry cleanly"
                        outFile = null
                    }
                }

                if (outFile == null || !outFile.exists() || outFile.length() < 256L) {
                    throw IllegalStateException(errMsg)
                }

                val actualSizeMb = outFile.length() / (1024.0 * 1024.0)
                finalTotalMb = actualSizeMb
                val actualExt = outFile.extension.lowercase(Locale.US).ifBlank { opt.ext }
                val actualMime = when (actualExt) {
                    "mp3" -> "audio/mpeg"
                    "m4a" -> "audio/mp4"
                    "opus", "webm" -> if (opt.isAudio) "audio/webm" else "video/webm"
                    "mkv" -> "video/x-matroska"
                    else -> if (opt.isAudio) "audio/mp4" else "video/mp4"
                }
                val fileName = "${safeTitle}_${if (opt.isAudio) "audio" else "${opt.height}p"}.$actualExt"

                pushState(99, actualSizeMb, actualSizeMb, "", "", "Saving ${formatMb(actualSizeMb)} to storage...", "Saving to device storage...", done = false, failed = false)
                val isGenericFile = (opt.formatSelector == "__DIRECT_IDM__" && !opt.isAudio && !opt.mimeType.startsWith("video/"))
                val finalMime = if (isGenericFile) opt.mimeType else actualMime
                val finalName = if (isGenericFile) (if (safeTitle.endsWith(".$actualExt", true)) safeTitle else "$safeTitle.$actualExt") else fileName
                ok = saveToDeviceStorage(appCtx, outFile, finalName, safeTitle, cleanArtist, finalMime, opt.isAudio, forceDownloads = isGenericFile)
                if (!ok) errMsg = "Storage save failed"
                else if (opt.isAudio) {
                    saveCoverArtForSong(appCtx, safeTitle, videoId, thumbUrl)
                }
            } catch (t: Throwable) {
                if (errMsg == "Download error") {
                    errMsg = t.message?.lines()?.lastOrNull { it.isNotBlank() }?.take(70) ?: "Download failed"
                }
                ok = false
            } finally {
                cancelFlags.remove(notifId)
                pauseFlags.remove(notifId)
                if (ok || myCancelFlag.get()) { try { jobDir.deleteRecursively() } catch (_: Exception) {} }
            }

            if (ok) {
                val locText = when { opt.formatSelector == "__DIRECT_IDM__" && !opt.isAudio && !opt.mimeType.startsWith("video/") -> "Saved to Downloads/PlayTube"; opt.isAudio -> "Saved to Music/PlayTube"; else -> "Saved to Movies/PlayTube" }
                val szStr = if (finalTotalMb > 0.0) " (${formatMb(finalTotalMb)})" else ""
                pushState(100, finalTotalMb, finalTotalMb, "", "", "$locText$szStr", "100% Complete • $locText$szStr", done = true, failed = false)
                mainHandler.post {
                    Toast.makeText(appCtx, "$locText$szStr", Toast.LENGTH_LONG).show()
                    onFinished(true, opt.isAudio)
                }
            } else if (myPauseFlag.get()) {
                pushState(lastKnownPct, 0.0, finalTotalMb, "", "", "Paused at $lastKnownPct% • Tap ▶ to Resume", "Paused at $lastKnownPct% • Open Downloads tab and tap ▶ to resume.", done = false, failed = false, paused = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download paused (tap ▶ in Downloads to resume)", Toast.LENGTH_SHORT).show()
                    onFinished(false, opt.isAudio)
                }
            } else if (myCancelFlag.get()) {
                try { nm.cancel(notifId) } catch (_: Exception) {}
                DownloadProgressBus.removeJob(notifId)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download cancelled", Toast.LENGTH_SHORT).show()
                    onFinished(false, opt.isAudio)
                }
            } else {
                pushState(0, 0.0, finalTotalMb, "", "", "Failed: $errMsg", "Download failed: $errMsg", done = false, failed = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed: $errMsg", Toast.LENGTH_LONG).show()
                    onFinished(false, opt.isAudio)
                }
            }
        }
    }

    private fun saveCoverArtForSong(ctx: Context, safeTitle: String, videoId: String, thumbUrl: String) {
        val urls = listOfNotNull(
            thumbUrl.takeIf { it.startsWith("http") },
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg" else null,
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/sddefault.jpg" else null,
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else null
        ).distinct()
        for (u in urls) {
            var conn: HttpURLConnection? = null
            try {
                val c = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                conn = c
                if (c.responseCode in 200..299) {
                    val raw = c.inputStream.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) }
                    if (raw != null && raw.width >= 200 && raw.height >= 120) {
                        val cropped = LocalArtLoader.cropLetterboxBars(raw)
                        LocalArtLoader.saveDownloadedArt(ctx, safeTitle, cropped)
                        return
                    }
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun copyFileToStream(src: File, out: OutputStream) {
        val buf = ByteArray(32 * 1024)
        FileInputStream(src).use { inp ->
            while (true) {
                val r = inp.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
            }
        }
    }

    private fun saveToDeviceStorage(
        ctx: Context,
        srcFile: File,
        fileName: String,
        title: String,
        artist: String,
        mimeType: String,
        isAudio: Boolean,
        forceDownloads: Boolean = false
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val relPath = if (isAudio) "${Environment.DIRECTORY_MUSIC}/PlayTube"
            else "${Environment.DIRECTORY_MOVIES}/PlayTube"

            try {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    if (isAudio && !forceDownloads) {
                        put(MediaStore.Audio.Media.TITLE, title)
                        put(MediaStore.Audio.Media.ARTIST, artist)
                        put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    } else if (!forceDownloads) {
                        put(MediaStore.Video.Media.TITLE, title)
                    }
                }
                val uri = resolver.insert(collection, cv)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { copyFileToStream(srcFile, it) }
                    cv.clear()
                    cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, cv, null, null)
                    return true
                }
            } catch (_: Throwable) {}

            try {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PlayTube")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { copyFileToStream(srcFile, it) }
                    cv.clear()
                    cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, cv, null, null)
                    return true
                }
            } catch (_: Throwable) {}
            return false
        } else {
            return try {
                @Suppress("DEPRECATION")
                val baseDir = Environment.getExternalStoragePublicDirectory(
                    if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
                )
                val outDir = File(baseDir, "PlayTube").apply { mkdirs() }
                val dest = File(outDir, fileName)
                FileOutputStream(dest).use { copyFileToStream(srcFile, it) }
                MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}

object DownloadSheet {
    private fun formatFreeSpace(): String {
        return try {
            val st = android.os.StatFs(Environment.getDataDirectory().path)
            val gb = st.availableBytes / (1024.0 * 1024.0 * 1024.0)
            String.format(Locale.US, "Free %.1f GB", gb)
        } catch (_: Throwable) {
            ""
        }
    }

    fun show(
        ctx: Context,
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String,
        fallbackStreamingJson: String? = null,
        capturedWebUrls: List<String> = emptyList(),
        onAudioSaved: () -> Unit = {},
        onDismiss: () -> Unit = {}
    ) {
        if (videoId.length != 11) {
            Toast.makeText(ctx, "Open a video first to download", Toast.LENGTH_SHORT).show()
            onDismiss()
            return
        }
        val ytUrl = "https://www.youtube.com/watch?v=$videoId"
        showForUrl(
            ctx = ctx,
            rawUrl = ytUrl,
            hintVideoId = videoId,
            hintTitle = title,
            hintArtist = artist,
            hintThumb = thumbUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            fallbackStreamingJson = fallbackStreamingJson,
            capturedWebUrls = capturedWebUrls,
            onAudioSaved = onAudioSaved,
            onDismiss = onDismiss
        )
    }

    fun showForUrl(
        ctx: Context,
        rawUrl: String,
        hintVideoId: String = "",
        hintTitle: String = "",
        hintArtist: String = "",
        hintThumb: String = "",
        fallbackStreamingJson: String? = null,
        capturedWebUrls: List<String> = emptyList(),
        onPlayInApp: ((String) -> Unit)? = null,
        onAudioSaved: () -> Unit = {},
        onDismiss: () -> Unit = {}
    ): Dialog? {
        val cleanUrl = YoutubeStreamExtractor.extractFirstUrl(rawUrl)
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            Toast.makeText(ctx, "Please paste a valid video or file link", Toast.LENGTH_SHORT).show()
            onDismiss()
            return null
        }
        val detectedVid = hintVideoId.ifBlank { YoutubeStreamExtractor.extractYouTubeId(cleanUrl) }
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)

        var resolvedInfo: ResolvedMediaInfo? = null
        var activeTabMode = "audio"

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(28).toFloat(), p.isDark)
        }

        // Top Drag Handle Pill (Screen 3 Mockup)
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        // Header: Turbo Download + YouTube • 8-Thread IDM + Circular Matte Close (×)
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val hdrCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = "Turbo Download"; textSize = 18f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
            addView(TextView(ctx).apply {
                text = "${UriHostHelper.hostLabel(cleanUrl)} • 8-Thread IDM"
                textSize = 11.5f; setTextColor(p.textSecondary)
            })
        }
        hdr.addView(hdrCol)
        if (onPlayInApp != null && YoutubeStreamExtractor.isYouTubeUrl(cleanUrl)) {
            hdr.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.play(dp(16), p.textPrimary))
                background = NeumorphStyle.oval(p.isDark)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
                AppTheme.attachBounce(this)
                setOnClickListener { dialog.dismiss(); onPlayInApp(cleanUrl) }
            })
        }
        hdr.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(15), p.textPrimary))
            background = NeumorphStyle.oval(p.isDark)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this)
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(hdr)

        // Compact Recessed Matte Rename Bar
        val metaCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(10), dp(7))
            background = NeumorphStyle.inset(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(NeumorphStyle.cardColor(p.isDark))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(9).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(34)).apply { marginEnd = dp(10) }
        }
        val initThumb = hintThumb.ifBlank { if (detectedVid.length == 11) "https://i.ytimg.com/vi/$detectedVid/hqdefault.jpg" else "" }
        if (initThumb.isNotBlank()) ThumbLoader.load(initThumb, thumb)
        else { thumb.scaleType = ImageView.ScaleType.CENTER; thumb.setImageDrawable(UiIcons.video(dp(16), NeumorphStyle.accentColor(p.isDark))) }

        val titleInput = android.widget.EditText(ctx).apply {
            setText(hintTitle.ifBlank { "Loading title..." })
            textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            setHintTextColor(p.textMuted); hint = "File name"
            background = null; isSingleLine = true; setPadding(0, dp(1), 0, dp(1))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        metaCard.addView(thumb); metaCard.addView(titleInput)
        root.addView(metaCard)

        // Screen 3 Segmented Pill Bar: Audio | Video (| File)
        val segTrack = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = NeumorphStyle.inset(dp(20).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply { bottomMargin = dp(12) }
        }
        fun makeSegBtn(label: String): TextView = TextView(ctx).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            AppTheme.attachBounce(this)
        }
        val btnTabAudio = makeSegBtn("Audio")
        val btnTabVideo = makeSegBtn("Video")
        val btnTabFile = makeSegBtn("File").apply { visibility = View.GONE }
        segTrack.addView(btnTabAudio); segTrack.addView(btnTabVideo); segTrack.addView(btnTabFile)
        root.addView(segTrack)

        val loadingBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(22), dp(8), dp(22))
            addView(ProgressBar(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) } })
            addView(TextView(ctx).apply { text = "Fetching Turbo formats..."; textSize = 12.5f; setTextColor(p.textSecondary) })
        }
        root.addView(loadingBox)

        val optionsCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val optionsScroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(optionsCol)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(optionsScroll)

        // Subtle matte divider
        root.addView(View(ctx).apply {
            setBackgroundColor(if (p.isDark) Color.parseColor("#24FFFFFF") else Color.parseColor("#D6DFEC"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(10) }
        })

        // Screen 3 Footer: Left 2-line path + free space, Right soft raised matte "Copy Link" pill!
        val footerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val pathCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val saveDirTv = TextView(ctx).apply {
            text = "Movies/PlayTube"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        }
        val freeTv = TextView(ctx).apply {
            text = formatFreeSpace(); textSize = 11f; setTextColor(p.textSecondary)
        }
        pathCol.addView(saveDirTv); pathCol.addView(freeTv)

        val copyLinkBtn = TextView(ctx).apply {
            text = "Copy Link"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            AppTheme.attachBounce(this)
            setOnClickListener {
                try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("PlayTube Link", cleanUrl))
                    text = "Copied! ✓"
                    setTextColor(NeumorphStyle.accentColor(p.isDark))
                    postDelayed({ text = "Copy Link"; setTextColor(p.textPrimary) }, 1400L)
                } catch (_: Throwable) {}
            }
        }
        footerRow.addView(pathCol); footerRow.addView(copyLinkBtn)
        root.addView(footerRow)

        var downloadLaunched = false
        fun launchDownload(opt: DownloadOption) {
            if (downloadLaunched) return
            val info = resolvedInfo ?: return
            downloadLaunched = true
            val customTitle = titleInput.text?.toString()?.trim().orEmpty().replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { info.title }
            dialog.dismiss()
            MediaDownloadManager.startDownload(
                ctx = ctx,
                videoId = detectedVid,
                title = customTitle,
                artist = info.artist,
                thumbUrl = info.thumbUrl,
                opt = opt,
                mediaUrl = info.url,
                capturedWebUrls = capturedWebUrls
            ) { ok, isAud ->
                if (ok && isAud) onAudioSaved()
            }
        }

        fun renderTabOptions() {
            val info = resolvedInfo ?: return
            val fileOpts = info.options.filter { it.formatSelector == "__DIRECT_IDM__" && !it.isAudio && !it.mimeType.startsWith("video/") }
            val audioOpts = info.options.filter { it.isAudio }
            val videoOpts = info.options.filter { !it.isAudio && it !in fileOpts }

            btnTabFile.visibility = if (fileOpts.isNotEmpty()) View.VISIBLE else View.GONE
            btnTabAudio.visibility = if (audioOpts.isNotEmpty()) View.VISIBLE else View.GONE
            btnTabVideo.visibility = if (videoOpts.isNotEmpty()) View.VISIBLE else View.GONE

            fun styleSeg(tv: TextView, sel: Boolean) {
                tv.setTextColor(if (sel) p.textPrimary else p.textSecondary)
                tv.background = if (sel) NeumorphStyle.raised(dp(16).toFloat(), p.isDark) else null
            }
            styleSeg(btnTabAudio, activeTabMode == "audio")
            styleSeg(btnTabVideo, activeTabMode == "video")
            styleSeg(btnTabFile, activeTabMode == "file")

            val list = when (activeTabMode) {
                "audio" -> audioOpts
                "file" -> fileOpts
                else -> videoOpts
            }
            saveDirTv.text = when (activeTabMode) {
                "audio" -> "Music/PlayTube"
                "file" -> "Downloads/PlayTube"
                else -> "Movies/PlayTube"
            }

            optionsCol.removeAllViews()
            val maxListH = UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(255))
            optionsScroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (list.size > 4) maxListH else ViewGroup.LayoutParams.WRAP_CONTENT
            )

            val iconTint = NeumorphStyle.accentColor(p.isDark)
            val iconBoxBg = NeumorphStyle.accentTintBg(p.isDark)

            list.forEach { opt ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(11), dp(10), dp(14), dp(10))
                    background = NeumorphStyle.raised(dp(17).toFloat(), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
                    AppTheme.attachBounce(this)
                    setOnClickListener { launchDownload(opt) }
                }
                // Screen 3 Mockup Soft Lavender Rounded Icon Box (Music Note / Video / Download)
                val iconBox = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(
                        when {
                            opt.isAudio -> UiIcons.musicNote(dp(18), iconTint)
                            opt.formatSelector == "__DIRECT_IDM__" && !opt.mimeType.startsWith("video/") -> UiIcons.download(dp(18), iconTint)
                            else -> UiIcons.video(dp(18), iconTint)
                        }
                    )
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(iconBoxBg)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(11) }
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                    addView(TextView(ctx).apply {
                        text = opt.label; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(ctx).apply {
                        text = opt.subLabel; textSize = 11f; setTextColor(p.textSecondary)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                row.addView(iconBox); row.addView(col)
                val szText = MediaDownloadManager.formatSize(opt.approxBytes)
                if (szText.isNotEmpty()) {
                    row.addView(TextView(ctx).apply {
                        text = szText; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    })
                }
                optionsCol.addView(row)
            }
        }

        btnTabAudio.setOnClickListener { activeTabMode = "audio"; renderTabOptions() }
        btnTabVideo.setOnClickListener { activeTabMode = "video"; renderTabOptions() }
        btnTabFile.setOnClickListener { activeTabMode = "file"; renderTabOptions() }

        if (detectedVid.length == 11) {
            Thread { try { FastNativeDownloader.resolveYouTube(detectedVid) } catch (_: Throwable) {} }.start()
        }

        YoutubeStreamExtractor.fetchMediaInfoAndOptions(ctx, cleanUrl, hintTitle, hintArtist, initThumb, fallbackStreamingJson) { info ->
            if (!dialog.isShowing) return@fetchMediaInfoAndOptions
            resolvedInfo = info
            titleInput.setText(info.title)
            if (info.thumbUrl.startsWith("http")) {
                thumb.scaleType = ImageView.ScaleType.CENTER_CROP
                ThumbLoader.load(info.thumbUrl, thumb)
            }
            val hasFile = info.options.any { it.formatSelector == "__DIRECT_IDM__" && !it.isAudio && !it.mimeType.startsWith("video/") }
            val hasAudio = info.options.any { it.isAudio }
            val hasVideo = info.options.any { !it.isAudio && !(it.formatSelector == "__DIRECT_IDM__" && !it.mimeType.startsWith("video/")) }
            activeTabMode = when {
                hasFile -> "file"
                hasAudio && !hasVideo -> "audio"
                else -> "audio"
            }
            loadingBox.visibility = View.GONE
            optionsScroll.visibility = View.VISIBLE
            renderTabOptions()
        }

        root.translationY = dp(42).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.setOnDismissListener { onDismiss() }
        dialog.showSafe()
        root.requestFocus()
        root.animate().translationY(0f).alpha(1f).setDuration(235L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        return dialog
    }
}
