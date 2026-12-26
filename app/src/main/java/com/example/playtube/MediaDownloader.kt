package com.example.playtube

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
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class DownloadOption(
    val label: String,
    val subLabel: String,
    val isAudio: Boolean,
    val videoUrl: String,
    val audioUrl: String?,
    val mimeType: String,
    val ext: String,
    val approxBytes: Long,
    val height: Int,
    val bitrate: Int,
    val userAgent: String,
    val cookie: String = "",
    val referer: String = ""
)

object YoutubeStreamExtractor {
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val WEB_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private data class ClientProfile(
        val name: String,
        val clientId: String,
        val version: String,
        val userAgent: String,
        val bodyExtra: Map<String, Any>,
        val thirdPartyEmbed: Boolean = false
    )

    private val clients = listOf(
        ClientProfile(
            name = "ANDROID_VR",
            clientId = "28",
            version = "1.65.10",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            bodyExtra = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32
            )
        ),
        ClientProfile(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientId = "85",
            version = "2.0",
            userAgent = WEB_UA,
            bodyExtra = emptyMap(),
            thirdPartyEmbed = true
        ),
        ClientProfile(
            name = "IOS",
            clientId = "5",
            version = "20.10.4",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            bodyExtra = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "18.3.2.22D82"
            )
        ),
        ClientProfile(
            name = "ANDROID_TESTSUITE",
            clientId = "30",
            version = "1.9",
            userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 14) gzip",
            bodyExtra = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
            )
        ),
        ClientProfile(
            name = "WEB_EMBEDDED_PLAYER",
            clientId = "56",
            version = "1.20250101.01.00",
            userAgent = WEB_UA,
            bodyExtra = emptyMap(),
            thirdPartyEmbed = true
        )
    )

    fun fetchOptions(
        videoId: String,
        fallbackStreamingJson: String?,
        capturedWebUrls: List<String> = emptyList(),
        onResult: (List<DownloadOption>) -> Unit
    ) {
        executor.execute {
            val webCookie = try { CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty() } catch (_: Throwable) { "" }
            var verifiedList: List<DownloadOption> = emptyList()
            var unverifiedFallback: List<DownloadOption> = emptyList()

            // 1. Try Innertube clients and VERIFY actual HTTP 200/206 reachability before accepting!
            for (prof in clients) {
                val sd = requestInnertubeStreamingData(videoId, prof)
                if (sd != null) {
                    val opts = parseStreamingData(sd, prof.userAgent, "", "")
                    if (opts.isNotEmpty()) {
                        if (unverifiedFallback.isEmpty()) unverifiedFallback = opts
                        val probeTarget = opts.firstOrNull { it.isAudio } ?: opts.first()
                        if (verifyStreamReadable(probeTarget.videoUrl, probeTarget.userAgent, "", "")) {
                            verifiedList = opts
                            break
                        }
                    }
                }
            }

            // 2. Fallback: Live WebView streamingData with exact WebView cookies & referer
            if (verifiedList.isEmpty() && !fallbackStreamingJson.isNullOrBlank() && fallbackStreamingJson != "null") {
                try {
                    val cleaned = fallbackStreamingJson.trim().let {
                        if (it.startsWith("\"") && it.endsWith("\"")) JSONObject("{\"v\":$it}").optString("v") else it
                    }
                    if (cleaned.startsWith("{")) {
                        val sd = JSONObject(cleaned)
                        val opts = parseStreamingData(sd, WEB_UA, webCookie, "https://m.youtube.com/")
                        if (opts.isNotEmpty()) {
                            val probe = opts.firstOrNull { it.isAudio } ?: opts.first()
                            if (verifyStreamReadable(probe.videoUrl, WEB_UA, webCookie, "https://m.youtube.com/")) {
                                verifiedList = opts
                            } else if (unverifiedFallback.isEmpty()) {
                                unverifiedFallback = opts
                            }
                        }
                    }
                } catch (_: Exception) {}
            }

            // 3. Fallback: Live captured googlevideo.com URLs directly from the playing WebView!
            if (verifiedList.isEmpty() && capturedWebUrls.isNotEmpty()) {
                val capOpts = buildOptionsFromCapturedUrls(capturedWebUrls, WEB_UA, webCookie)
                if (capOpts.isNotEmpty()) {
                    verifiedList = capOpts
                }
            }

            val finalOpts = if (verifiedList.isNotEmpty()) verifiedList else unverifiedFallback
            mainHandler.post { onResult(finalOpts) }
        }
    }

    private fun verifyStreamReadable(streamUrl: String, ua: String, cookie: String, referer: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5500
                readTimeout = 5500
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Range", "bytes=0-1023")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
            }
            conn = c
            val code = c.responseCode
            if (code == 200 || code == 206) {
                val buf = ByteArray(16)
                val read = c.inputStream.use { it.read(buf) }
                read > 0
            } else false
        } catch (_: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun cleanCapturedUrl(raw: String): String {
        return try {
            val uri = Uri.parse(raw)
            val b = uri.buildUpon().clearQuery()
            for (name in uri.queryParameterNames) {
                if (name == "range" || name == "rn" || name == "rbuf" || name == "ump" || name == "srfvp") continue
                uri.getQueryParameter(name)?.let { b.appendQueryParameter(name, it) }
            }
            b.build().toString()
        } catch (_: Exception) { raw }
    }

    private fun buildOptionsFromCapturedUrls(rawUrls: List<String>, ua: String, cookie: String): List<DownloadOption> {
        val audioByItag = LinkedHashMap<Int, DownloadOption>()
        val videoByItag = LinkedHashMap<Int, DownloadOption>()
        for (raw in rawUrls) {
            if (!raw.contains("videoplayback")) continue
            val clean = cleanCapturedUrl(raw)
            val uri = try { Uri.parse(clean) } catch (_: Exception) { continue }
            val mime = uri.getQueryParameter("mime").orEmpty().lowercase(Locale.US)
            val itag = uri.getQueryParameter("itag")?.toIntOrNull() ?: 0
            val clen = uri.getQueryParameter("clen")?.toLongOrNull() ?: 0L
            if (mime.startsWith("audio/")) {
                val isMp4 = mime.contains("mp4")
                val ext = if (isMp4) "m4a" else "webm"
                val br = when (itag) {
                    251, 141 -> 160000
                    140 -> 128000
                    250 -> 70000
                    else -> 128000
                }
                if (!audioByItag.containsKey(itag) && verifyStreamReadable(clean, ua, cookie, "https://m.youtube.com/")) {
                    audioByItag[itag] = DownloadOption(
                        label = if (isMp4) "High Audio M4A (${br / 1000} kbps)" else "High Audio Opus (${br / 1000} kbps)",
                        subLabel = "Direct player stream • Music folder",
                        isAudio = true,
                        videoUrl = clean,
                        audioUrl = null,
                        mimeType = if (isMp4) "audio/mp4" else "audio/webm",
                        ext = ext,
                        approxBytes = clen,
                        height = 0,
                        bitrate = br,
                        userAgent = ua,
                        cookie = cookie,
                        referer = "https://m.youtube.com/"
                    )
                }
            } else if (mime.contains("video/mp4")) {
                val h = when (itag) {
                    137, 299 -> 1080
                    136, 298, 22 -> 720
                    135 -> 480
                    18, 134 -> 360
                    else -> 480
                }
                val isMuxed = (itag == 18 || itag == 22)
                if (!videoByItag.containsKey(itag) && verifyStreamReadable(clean, ua, cookie, "https://m.youtube.com/")) {
                    videoByItag[itag] = DownloadOption(
                        label = "${h}p MP4",
                        subLabel = "Direct player stream • Movies folder",
                        isAudio = false,
                        videoUrl = clean,
                        audioUrl = if (isMuxed) null else "",
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = clen,
                        height = h,
                        bitrate = h * 1000,
                        userAgent = ua,
                        cookie = cookie,
                        referer = "https://m.youtube.com/"
                    )
                }
            }
        }
        val bestM4a = audioByItag.values.firstOrNull { it.ext == "m4a" }
        val videos = videoByItag.values.mapNotNull { v ->
            if (v.audioUrl == null) v
            else if (bestM4a != null) v.copy(audioUrl = bestM4a.videoUrl, approxBytes = if (v.approxBytes > 0) v.approxBytes + bestM4a.approxBytes else 0L)
            else null
        }.sortedByDescending { it.height }
        val audios = audioByItag.values.sortedByDescending { it.bitrate }
        return audios + videos
    }

    private fun requestInnertubeStreamingData(videoId: String, prof: ClientProfile): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            val c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8500
                readTimeout = 8500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", prof.userAgent)
                setRequestProperty("X-YouTube-Client-Name", prof.clientId)
                setRequestProperty("X-YouTube-Client-Version", prof.version)
            }
            conn = c
            val clientObj = JSONObject().apply {
                put("clientName", prof.name)
                put("clientVersion", prof.version)
                put("hl", "en")
                put("gl", "IN")
                prof.bodyExtra.forEach { (k, v) -> put(k, v) }
            }
            val ctxObj = JSONObject().put("client", clientObj)
            if (prof.thirdPartyEmbed) {
                ctxObj.put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
            }
            val body = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put("context", ctxObj)
            }
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode in 200..299) {
                val text = c.inputStream.bufferedReader().use { it.readText() }
                JSONObject(text).optJSONObject("streamingData")
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseStreamingData(sd: JSONObject, ua: String, cookie: String, referer: String): List<DownloadOption> {
        val progressive = sd.optJSONArray("formats") ?: JSONArray()
        val adaptive = sd.optJSONArray("adaptiveFormats") ?: JSONArray()

        val allAudio = mutableListOf<DownloadOption>()
        val videoStreams = LinkedHashMap<Int, DownloadOption>()
        val muxedFallback = LinkedHashMap<Int, DownloadOption>()

        // 1. Collect ALL available Audio qualities (M4A/AAC + WebM/Opus), sorted highest bitrate first!
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val u = f.optString("url")
            if (u.isBlank()) continue
            val rawMime = f.optString("mimeType").lowercase(Locale.US)
            if (!rawMime.startsWith("audio/")) continue
            val isM4a = rawMime.contains("mp4")
            val isWebm = rawMime.contains("webm")
            if (!isM4a && !isWebm) continue
            val br = f.optInt("averageBitrate", f.optInt("bitrate", 128000))
            val kbps = (br / 1000).coerceAtLeast(32)
            val len = f.optString("contentLength").toLongOrNull() ?: 0L
            val mime = if (isM4a) "audio/mp4" else "audio/webm"
            val ext = if (isM4a) "m4a" else "webm"
            val codecLbl = if (isM4a) "M4A AAC" else "Opus Audio"
            allAudio.add(
                DownloadOption(
                    label = "$codecLbl • ${kbps} kbps",
                    subLabel = if (isM4a) "Universal Music • Music/PlayTube" else "Highest clarity • Music/PlayTube",
                    isAudio = true,
                    videoUrl = u,
                    audioUrl = null,
                    mimeType = mime,
                    ext = ext,
                    approxBytes = len,
                    height = 0,
                    bitrate = br,
                    userAgent = ua,
                    cookie = cookie,
                    referer = referer
                )
            )
        }

        // Deduplicate close bitrates per format, keeping the absolute HIGHEST audio qualities on top
        val sortedAudio = mutableListOf<DownloadOption>()
        val seenAudioKey = HashSet<String>()
        allAudio.sortedByDescending { it.bitrate }.forEach { a ->
            val bucket = "${a.ext}_${(a.bitrate / 20000)}"
            if (seenAudioKey.add(bucket)) {
                val badge = if (sortedAudio.isEmpty()) "Best Quality • " else ""
                sortedAudio.add(a.copy(label = "${badge}${a.label}"))
            }
        }
        val bestM4a = allAudio.filter { it.ext == "m4a" }.maxByOrNull { it.bitrate }

        // 2. Progressive (already muxed) MP4
        for (i in 0 until progressive.length()) {
            val f = progressive.optJSONObject(i) ?: continue
            val u = f.optString("url")
            if (u.isBlank()) continue
            val rawMime = f.optString("mimeType").lowercase(Locale.US)
            if (!rawMime.contains("video/mp4")) continue
            val h = f.optInt("height", 360)
            val br = f.optInt("bitrate", 0)
            val len = f.optString("contentLength").toLongOrNull() ?: 0L
            val lbl = f.optString("qualityLabel").ifBlank { "${h}p" }
            val existing = muxedFallback[h]
            if (existing == null || br > existing.bitrate) {
                muxedFallback[h] = DownloadOption(
                    label = "$lbl MP4",
                    subLabel = "Direct MP4 • Movies/PlayTube",
                    isAudio = false,
                    videoUrl = u,
                    audioUrl = null,
                    mimeType = "video/mp4",
                    ext = "mp4",
                    approxBytes = len,
                    height = h,
                    bitrate = br,
                    userAgent = ua,
                    cookie = cookie,
                    referer = referer
                )
            }
        }

        // 3. Adaptive HD MP4 (H.264/avc1 + Best M4A AAC -> native MediaMuxer)
        if (bestM4a != null) {
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val u = f.optString("url")
                if (u.isBlank()) continue
                val rawMime = f.optString("mimeType").lowercase(Locale.US)
                if (!rawMime.contains("video/mp4")) continue
                val isAvc = rawMime.contains("avc1")
                val h = f.optInt("height", 0)
                if (h < 240 || h > 2160) continue
                val br = f.optInt("bitrate", 0)
                val vLen = f.optString("contentLength").toLongOrNull() ?: 0L
                val totalLen = if (vLen > 0L) vLen + bestM4a.approxBytes else 0L
                val fps = f.optInt("fps", 30)
                val qLbl = when {
                    h >= 2160 -> "4K (2160p)"
                    h >= 1440 -> "2K (1440p)"
                    h >= 1080 -> if (fps >= 50) "1080p60 HD" else "1080p Full HD"
                    h >= 720 -> if (fps >= 50) "720p60 HD" else "720p HD"
                    else -> "${h}p"
                }
                val prev = videoStreams[h]
                val prevIsAvc = prev?.subLabel?.contains("H.264") == true
                if (prev == null || (isAvc && !prevIsAvc) || (isAvc == prevIsAvc && br > prev.bitrate)) {
                    videoStreams[h] = DownloadOption(
                        label = "$qLbl MP4",
                        subLabel = if (isAvc) "H.264 + AAC • Movies/PlayTube" else "MP4 + AAC • Movies/PlayTube",
                        isAudio = false,
                        videoUrl = u,
                        audioUrl = bestM4a.videoUrl,
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = totalLen,
                        height = h,
                        bitrate = br,
                        userAgent = ua,
                        cookie = cookie,
                        referer = referer
                    )
                }
            }
        }

        val mergedVideos = LinkedHashMap<Int, DownloadOption>()
        muxedFallback.forEach { (h, opt) -> mergedVideos[h] = opt }
        videoStreams.forEach { (h, opt) ->
            if (h >= 480 || !mergedVideos.containsKey(h)) mergedVideos[h] = opt
        }

        return sortedAudio.take(5) + mergedVideos.values.sortedByDescending { it.height }
    }
}

object MediaDownloadManager {
    private const val CHANNEL_ID = "playtube_downloads_channel"
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val notifCounter = AtomicInteger(3100)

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

    fun startDownload(
        ctx: Context,
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String,
        opt: DownloadOption,
        onFinished: (success: Boolean, isAudio: Boolean) -> Unit = { _, _ -> }
    ) {
        val appCtx = ctx.applicationContext
        ensureChannel(appCtx)
        val nm = appCtx.getSystemService(NotificationManager::class.java)
        val notifId = notifCounter.incrementAndGet()
        val safeTitle = sanitizeFileName(title)
        val cleanArtist = artist.trim().ifBlank { "PlayTube" }
        val fileName = "${safeTitle}_${if (opt.isAudio) "audio" else "${opt.height}p"}.${opt.ext}"

        fun updateNotif(text: String, progress: Int, done: Boolean, failed: Boolean = false) {
            val icon = when {
                failed -> android.R.drawable.stat_notify_error
                done -> android.R.drawable.stat_sys_download_done
                else -> android.R.drawable.stat_sys_download
            }
            val b = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(safeTitle)
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(!done && !failed)
                .setAutoCancel(done || failed)
            if (!done && !failed) b.setProgress(100, progress.coerceIn(0, 100), progress < 0)
            try { nm.notify(notifId, b.build()) } catch (_: Exception) {}
        }

        mainHandler.post {
            Toast.makeText(appCtx, "Downloading ${opt.label}...", Toast.LENGTH_SHORT).show()
        }
        updateNotif("Starting ${opt.label}...", -1, done = false)

        executor.execute {
            val tmpDir = File(appCtx.cacheDir, "dl_tmp").apply { mkdirs() }
            val tmpMain = File(tmpDir, "m_${notifId}.${opt.ext}")
            val tmpAudio = File(tmpDir, "a_${notifId}.m4a")
            val tmpMuxed = File(tmpDir, "x_${notifId}.mp4")

            var ok = false
            var errMsg = "Stream error"
            try {
                val finalFile: File
                if (!opt.isAudio && !opt.audioUrl.isNullOrBlank()) {
                    val vErr = downloadStreamToFile(opt.videoUrl, opt.userAgent, opt.cookie, opt.referer, tmpMain) { p ->
                        val total = (p * 0.72f).toInt()
                        updateNotif("Downloading Video ($total%)", total, done = false)
                    }
                    if (vErr != null) { errMsg = "Video $vErr"; throw IllegalStateException(errMsg) }

                    val aErr = downloadStreamToFile(opt.audioUrl, opt.userAgent, opt.cookie, opt.referer, tmpAudio) { p ->
                        val total = 72 + (p * 0.16f).toInt()
                        updateNotif("Downloading Audio ($total%)", total, done = false)
                    }
                    if (aErr != null) { errMsg = "Audio $aErr"; throw IllegalStateException(errMsg) }

                    updateNotif("Merging HD Video & Audio...", 92, done = false)
                    val muxOk = muxMp4(tmpMain, tmpAudio, tmpMuxed)
                    if (!muxOk || !tmpMuxed.exists() || tmpMuxed.length() < 1024L) {
                        errMsg = "Merge failed (try 720p/360p)"
                        throw IllegalStateException(errMsg)
                    }
                    finalFile = tmpMuxed
                } else {
                    val dErr = downloadStreamToFile(opt.videoUrl, opt.userAgent, opt.cookie, opt.referer, tmpMain) { p ->
                        updateNotif("Downloading ${opt.label} ($p%)", p, done = false)
                    }
                    if (dErr != null) { errMsg = dErr; throw IllegalStateException(errMsg) }
                    finalFile = tmpMain
                }

                updateNotif("Saving to Storage...", 98, done = false)
                ok = saveToDeviceStorage(appCtx, finalFile, fileName, safeTitle, cleanArtist, opt.mimeType, opt.isAudio)
                if (!ok) errMsg = "Storage save failed"
                else if (opt.isAudio) {
                    // Save cropped YouTube cover poster so the song shows its photo in Music Panel!
                    saveCoverArtForSong(appCtx, safeTitle, videoId, thumbUrl)
                }
            } catch (_: Throwable) {
                ok = false
            } finally {
                try { tmpMain.delete() } catch (_: Exception) {}
                try { tmpAudio.delete() } catch (_: Exception) {}
                try { tmpMuxed.delete() } catch (_: Exception) {}
            }

            if (ok) {
                val locText = if (opt.isAudio) "Saved to Music/PlayTube" else "Saved to Movies/PlayTube"
                updateNotif(locText, 100, done = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "$locText (${opt.label})", Toast.LENGTH_LONG).show()
                    onFinished(true, opt.isAudio)
                }
            } else {
                updateNotif("Failed ($errMsg). Try another quality.", 0, done = false, failed = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed ($errMsg)", Toast.LENGTH_LONG).show()
                    onFinished(false, opt.isAudio)
                }
            }
        }
    }

    private fun saveCoverArtForSong(ctx: Context, safeTitle: String, videoId: String, thumbUrl: String) {
        val urls = listOfNotNull(
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg" else null,
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/sddefault.jpg" else null,
            thumbUrl.takeIf { it.startsWith("http") },
            if (videoId.length == 11) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else null
        )
        for (u in urls) {
            var conn: HttpURLConnection? = null
            try {
                val c = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                conn = c
                if (c.responseCode in 200..299) {
                    val raw = c.inputStream.use { BitmapFactory.decodeStream(it) }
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

    // Returns null on success, or short error description on failure
    private fun downloadStreamToFile(
        streamUrl: String,
        ua: String,
        cookie: String,
        referer: String,
        dest: File,
        onProgress: (Int) -> Unit
    ): String? {
        val chunkSize = 1536L * 1024L
        var lastPct = -1
        fun report(done: Long, total: Long) {
            if (total > 0L) {
                val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                if (pct != lastPct && (pct - lastPct >= 3 || pct == 100)) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }

        fun openConn(rangeHeader: String?): HttpURLConnection {
            return (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 18000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "*/*")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
                if (rangeHeader != null) setRequestProperty("Range", rangeHeader)
            }
        }

        // First request: try ranged chunk 0..(1.5MB-1)
        var firstConn: HttpURLConnection? = null
        var lastCode = 0
        try {
            val c = openConn("bytes=0-${chunkSize - 1L}")
            firstConn = c
            lastCode = c.responseCode
            if (lastCode == 200) {
                // Server ignored Range and returned the full stream directly!
                val total = c.contentLengthLong
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                FileOutputStream(dest).use { out ->
                    c.inputStream.use { inp ->
                        while (true) {
                            val r = inp.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            downloaded += r
                            report(downloaded, total)
                        }
                    }
                }
                return if (dest.exists() && dest.length() > 1024L) null else "Empty file"
            } else if (lastCode == 206) {
                val cr = c.getHeaderField("Content-Range")
                val totalSize = cr?.substringAfter("/", "")?.trim()?.toLongOrNull() ?: -1L
                var downloaded = 0L
                val buf = ByteArray(32 * 1024)
                FileOutputStream(dest).use { out ->
                    c.inputStream.use { inp ->
                        while (true) {
                            val r = inp.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            downloaded += r
                            report(downloaded, totalSize)
                        }
                    }
                    c.disconnect()
                    firstConn = null

                    if (totalSize > 0L) {
                        while (downloaded < totalSize) {
                            val end = (downloaded + chunkSize - 1L).coerceAtMost(totalSize - 1L)
                            var chunkOk = false
                            for (attempt in 0..2) {
                                var subConn: HttpURLConnection? = null
                                try {
                                    val sc = openConn("bytes=$downloaded-$end")
                                    subConn = sc
                                    lastCode = sc.responseCode
                                    if (lastCode in 200..299) {
                                        sc.inputStream.use { inp ->
                                            while (true) {
                                                val r = inp.read(buf)
                                                if (r <= 0) break
                                                out.write(buf, 0, r)
                                                downloaded += r
                                                report(downloaded, totalSize)
                                            }
                                        }
                                        chunkOk = true
                                        break
                                    }
                                } catch (_: Throwable) {
                                } finally {
                                    subConn?.disconnect()
                                }
                            }
                            if (!chunkOk) return "HTTP $lastCode"
                        }
                    }
                }
                return if (dest.exists() && dest.length() > 1024L) null else "Incomplete file"
            }
        } catch (_: Throwable) {
        } finally {
            firstConn?.disconnect()
        }

        // Fallback: Direct GET with NO Range header at all
        var directConn: HttpURLConnection? = null
        return try {
            val c = openConn(null)
            directConn = c
            lastCode = c.responseCode
            if (lastCode !in 200..299) return "HTTP $lastCode"
            val total = c.contentLengthLong
            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            FileOutputStream(dest).use { out ->
                c.inputStream.use { inp ->
                    while (true) {
                        val r = inp.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        downloaded += r
                        report(downloaded, total)
                    }
                }
            }
            if (dest.exists() && dest.length() > 1024L) null else "Empty stream"
        } catch (t: Throwable) {
            t.javaClass.simpleName
        } finally {
            directConn?.disconnect()
        }
    }

    private fun muxMp4(videoFile: File, audioFile: File, outFile: File): Boolean {
        var muxer: MediaMuxer? = null
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        return try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)
            var vTrack = -1
            for (i in 0 until vExt.trackCount) {
                if (vExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    vTrack = i; break
                }
            }
            var aTrack = -1
            for (i in 0 until aExt.trackCount) {
                if (aExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    aTrack = i; break
                }
            }
            if (vTrack < 0 || aTrack < 0) return false
            vExt.selectTrack(vTrack)
            aExt.selectTrack(aTrack)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outV = muxer.addTrack(vExt.getTrackFormat(vTrack))
            val outA = muxer.addTrack(aExt.getTrackFormat(aTrack))
            muxer.start()

            val buf = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            fun copyTrack(ext: MediaExtractor, targetTrack: Int) {
                while (true) {
                    val sz = ext.readSampleData(buf, 0)
                    if (sz < 0) break
                    info.offset = 0
                    info.size = sz
                    info.presentationTimeUs = ext.sampleTime.coerceAtLeast(0L)
                    var flags = 0
                    val sf = ext.sampleFlags
                    if ((sf and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    if ((sf and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    info.flags = flags
                    muxer.writeSampleData(targetTrack, buf, info)
                    ext.advance()
                }
            }
            copyTrack(vExt, outV)
            copyTrack(aExt, outA)
            muxer.stop()
            true
        } catch (_: Throwable) {
            false
        } finally {
            try { muxer?.release() } catch (_: Throwable) {}
            try { vExt.release() } catch (_: Throwable) {}
            try { aExt.release() } catch (_: Throwable) {}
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
        isAudio: Boolean
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val relPath = if (isAudio) "${Environment.DIRECTORY_MUSIC}/PlayTube"
            else "${Environment.DIRECTORY_MOVIES}/PlayTube"

            // Try Audio/Video MediaStore first
            try {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    if (isAudio) {
                        put(MediaStore.Audio.Media.TITLE, title)
                        put(MediaStore.Audio.Media.ARTIST, artist)
                        put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    } else {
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

            // Fallback: MediaStore.Downloads if OEM rejected specific audio/webm MIME in Audio table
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
            return
        }
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(20).toFloat(), dp(1), p.isDark)
        }

        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.download(dp(17), p.textPrimary))
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
            })
            addView(TextView(ctx).apply {
                text = "Download Quality"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
        }
        root.addView(hdr)

        val preview = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(6), dp(8), dp(6))
            background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(13).toFloat(), dp(1), p.isDark)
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
        ThumbLoader.load(thumbUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }, thumb)
        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = title.ifBlank { "YouTube Video" }; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(ctx).apply {
                text = artist.ifBlank { "YouTube" }; textSize = 10.5f; setTextColor(p.textSecondary)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
        }
        preview.addView(thumb); preview.addView(infoCol)
        root.addView(preview)

        val loadingBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), dp(18))
            addView(ProgressBar(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
            })
            addView(TextView(ctx).apply {
                text = "Checking highest qualities..."; textSize = 12f; setTextColor(p.textSecondary)
            })
        }
        root.addView(loadingBox)

        val optionsCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val optionsScroll = ScrollView(ctx).apply {
            addView(optionsCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(320))
            )
            visibility = View.GONE
        }
        root.addView(optionsScroll)

        fun sectionHeader(icon: android.graphics.drawable.Drawable, label: String) = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(5) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER; setImageDrawable(icon)
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(5) }
            })
            addView(TextView(ctx).apply {
                text = label; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            })
        }

        fun makeOptionRow(opt: DownloadOption): View {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(8), dp(11), dp(8))
                background = PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    dialog.dismiss()
                    MediaDownloadManager.startDownload(ctx, videoId, title, artist, thumbUrl, opt) { ok, isAud ->
                        if (ok && isAud) onAudioSaved()
                    }
                }
            }
            row.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                val ic = if (opt.isAudio) UiIcons.musicNote(dp(16), p.textPrimary) else UiIcons.video(dp(16), p.textPrimary)
                setImageDrawable(ic)
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(9) }
            })
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                addView(TextView(ctx).apply {
                    text = opt.label; textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    text = opt.subLabel; textSize = 10f; setTextColor(p.textSecondary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
            }
            row.addView(col)
            val szText = MediaDownloadManager.formatSize(opt.approxBytes)
            if (szText.isNotEmpty()) {
                row.addView(TextView(ctx).apply {
                    text = szText; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                })
            }
            row.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.download(dp(15), p.textPrimary))
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            return row
        }

        YoutubeStreamExtractor.fetchOptions(videoId, fallbackStreamingJson, capturedWebUrls) { list ->
            if (!dialog.isShowing) return@fetchOptions
            loadingBox.visibility = View.GONE
            optionsScroll.visibility = View.VISIBLE
            optionsCol.visibility = View.VISIBLE
            optionsCol.removeAllViews()

            if (list.isEmpty()) {
                optionsCol.addView(TextView(ctx).apply {
                    text = "No downloadable streams available right now.\nPlay the video for 2 seconds and try Download again."
                    textSize = 12f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                    setPadding(dp(10), dp(16), dp(10), dp(16))
                })
                return@fetchOptions
            }

            val audioOpts = list.filter { it.isAudio }
            val videoOpts = list.filter { !it.isAudio }

            if (audioOpts.isNotEmpty()) {
                optionsCol.addView(sectionHeader(UiIcons.musicNote(dp(14), p.textSecondary), "Audio (Saves to Music/PlayTube)"))
                audioOpts.forEach { optionsCol.addView(makeOptionRow(it)) }
            }
            if (videoOpts.isNotEmpty()) {
                optionsCol.addView(sectionHeader(UiIcons.video(dp(14), p.textSecondary), "Video (Saves to Movies/PlayTube)"))
                videoOpts.forEach { optionsCol.addView(makeOptionRow(it)) }
            }
        }

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}
