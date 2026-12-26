package com.example.playtube

import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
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
    val userAgent: String
)

object YoutubeStreamExtractor {
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class ClientProfile(
        val name: String,
        val version: String,
        val userAgent: String,
        val bodyExtra: Map<String, Any>
    )

    private val clients = listOf(
        ClientProfile(
            name = "ANDROID_VR",
            version = "1.60.19",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            bodyExtra = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32
            )
        ),
        ClientProfile(
            name = "IOS",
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
            name = "ANDROID",
            version = "20.10.38",
            userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
            bodyExtra = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
            )
        ),
        ClientProfile(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            bodyExtra = emptyMap()
        )
    )

    fun fetchOptions(videoId: String, fallbackStreamingJson: String?, onResult: (List<DownloadOption>) -> Unit) {
        executor.execute {
            var found: List<DownloadOption> = emptyList()

            for (prof in clients) {
                val sd = requestInnertubeStreamingData(videoId, prof)
                if (sd != null) {
                    val opts = parseStreamingData(sd, prof.userAgent)
                    if (opts.isNotEmpty()) {
                        found = opts
                        break
                    }
                }
            }

            if (found.isEmpty() && !fallbackStreamingJson.isNullOrBlank() && fallbackStreamingJson != "null") {
                try {
                    val cleaned = fallbackStreamingJson.trim().let {
                        if (it.startsWith("\"") && it.endsWith("\"")) JSONObject("{\"v\":$it}").optString("v") else it
                    }
                    if (cleaned.startsWith("{")) {
                        val sd = JSONObject(cleaned)
                        val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        found = parseStreamingData(sd, ua)
                    }
                } catch (_: Exception) {}
            }

            mainHandler.post { onResult(found) }
        }
    }

    private fun requestInnertubeStreamingData(videoId: String, prof: ClientProfile): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 9000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", prof.userAgent)
                setRequestProperty("Origin", "https://www.youtube.com")
            }
            val clientObj = JSONObject().apply {
                put("clientName", prof.name)
                put("clientVersion", prof.version)
                put("hl", "en")
                put("gl", "IN")
                prof.bodyExtra.forEach { (k, v) -> put(k, v) }
            }
            val body = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put("context", JSONObject().put("client", clientObj))
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                root.optJSONObject("streamingData")
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseStreamingData(sd: JSONObject, ua: String): List<DownloadOption> {
        val progressive = sd.optJSONArray("formats") ?: JSONArray()
        val adaptive = sd.optJSONArray("adaptiveFormats") ?: JSONArray()

        val audioStreams = mutableListOf<DownloadOption>()
        val videoStreams = LinkedHashMap<Int, DownloadOption>()
        val muxedFallback = LinkedHashMap<Int, DownloadOption>()

        // 1. Parse Audio Adaptive Streams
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
            val tag = if (isM4a) "M4A Audio" else "WebM Opus"
            audioStreams.add(
                DownloadOption(
                    label = "$tag (${kbps} kbps)",
                    subLabel = if (isM4a) "Best compatibility • Music folder" else "High efficiency • Music folder",
                    isAudio = true,
                    videoUrl = u,
                    audioUrl = null,
                    mimeType = mime,
                    ext = ext,
                    approxBytes = len,
                    height = 0,
                    bitrate = br,
                    userAgent = ua
                )
            )
        }

        // Prefer highest bitrate M4A for muxing & primary audio download
        val bestM4a = audioStreams.filter { it.ext == "m4a" }.maxByOrNull { it.bitrate }
        val sortedAudio = mutableListOf<DownloadOption>()
        bestM4a?.let { sortedAudio.add(it.copy(label = "High Quality M4A (${it.bitrate / 1000} kbps)")) }
        val medM4a = audioStreams.filter { it.ext == "m4a" && it !== bestM4a }.minByOrNull { it.bitrate }
        if (medM4a != null && bestM4a != null && absDiff(medM4a.bitrate, bestM4a.bitrate) > 25000) {
            sortedAudio.add(medM4a.copy(label = "Standard M4A (${medM4a.bitrate / 1000} kbps)"))
        }
        audioStreams.filter { it.ext == "webm" }.maxByOrNull { it.bitrate }?.let {
            sortedAudio.add(it.copy(label = "Ultra Opus Audio (${it.bitrate / 1000} kbps)"))
        }

        // 2. Parse Progressive (already muxed) Video Formats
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
                    subLabel = "Fast direct • Movies folder",
                    isAudio = false,
                    videoUrl = u,
                    audioUrl = null,
                    mimeType = "video/mp4",
                    ext = "mp4",
                    approxBytes = len,
                    height = h,
                    bitrate = br,
                    userAgent = ua
                )
            }
        }

        // 3. Parse High-Quality Adaptive MP4 Video (H.264/avc1 paired with best M4A for native MediaMuxer!)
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
                // Strongly prefer H.264 (avc1) for universal Android Gallery & MediaMuxer compatibility
                val prevIsAvc = prev?.subLabel?.contains("H.264") == true
                if (prev == null || (isAvc && !prevIsAvc) || (isAvc == prevIsAvc && br > prev.bitrate)) {
                    videoStreams[h] = DownloadOption(
                        label = "$qLbl MP4",
                        subLabel = if (isAvc) "H.264 + AAC Audio • Movies folder" else "MP4 + AAC Audio • Movies folder",
                        isAudio = false,
                        videoUrl = u,
                        audioUrl = bestM4a.videoUrl,
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = totalLen,
                        height = h,
                        bitrate = br,
                        userAgent = ua
                    )
                }
            }
        }

        // Merge video options (preferring direct progressive for 360p, adaptive HD for 480p-2160p)
        val mergedVideos = LinkedHashMap<Int, DownloadOption>()
        muxedFallback.forEach { (h, opt) -> mergedVideos[h] = opt }
        videoStreams.forEach { (h, opt) ->
            if (h >= 480 || !mergedVideos.containsKey(h)) mergedVideos[h] = opt
        }

        val finalVideos = mergedVideos.values.sortedByDescending { it.height }
        return sortedAudio + finalVideos
    }

    private fun absDiff(a: Int, b: Int): Int = if (a > b) a - b else b - a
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

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\n\\r]+"), " ").replace(Regex("\\s+"), " ").trim()
        return cleaned.take(64).ifBlank { "PlayTube_${System.currentTimeMillis()}" }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
        else String.format(Locale.US, "%d KB", (bytes / 1024L).coerceAtLeast(1L))
    }

    fun startDownload(
        ctx: Context,
        title: String,
        artist: String,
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
            if (!done && !failed) {
                b.setProgress(100, progress.coerceIn(0, 100), progress < 0)
            }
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
            try {
                val finalFile: File
                if (!opt.isAudio && !opt.audioUrl.isNullOrBlank()) {
                    // Adaptive HD video + AAC audio -> download both & mux natively into MP4
                    val vOk = downloadStreamToFile(opt.videoUrl, opt.userAgent, tmpMain) { p ->
                        updateNotif("Downloading Video (${(p * 0.72f).toInt()}%)", (p * 0.72f).toInt(), done = false)
                    }
                    if (!vOk) throw IllegalStateException("Video stream failed")

                    val aOk = downloadStreamToFile(opt.audioUrl, opt.userAgent, tmpAudio) { p ->
                        val total = 72 + (p * 0.16f).toInt()
                        updateNotif("Downloading Audio ($total%)", total, done = false)
                    }
                    if (!aOk) throw IllegalStateException("Audio stream failed")

                    updateNotif("Merging HD Video & Audio...", 92, done = false)
                    val muxOk = muxMp4(tmpMain, tmpAudio, tmpMuxed)
                    if (!muxOk || !tmpMuxed.exists() || tmpMuxed.length() < 1024L) {
                        throw IllegalStateException("Muxing failed")
                    }
                    finalFile = tmpMuxed
                } else {
                    val dOk = downloadStreamToFile(opt.videoUrl, opt.userAgent, tmpMain) { p ->
                        updateNotif("Downloading ${opt.label} ($p%)", p, done = false)
                    }
                    if (!dOk) throw IllegalStateException("Download stream failed")
                    finalFile = tmpMain
                }

                updateNotif("Saving to Storage...", 98, done = false)
                ok = saveToDeviceStorage(appCtx, finalFile, fileName, safeTitle, cleanArtist, opt.mimeType, opt.isAudio)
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
                updateNotif("Download failed. Try another quality.", 0, done = false, failed = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed. Try 360p/720p or Audio.", Toast.LENGTH_LONG).show()
                    onFinished(false, opt.isAudio)
                }
            }
        }
    }

    private fun downloadStreamToFile(
        streamUrl: String,
        ua: String,
        dest: File,
        onProgress: (Int) -> Unit
    ): Boolean {
        var totalSize = -1L
        // Probe size via small ranged request or HEAD
        try {
            val probe = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Range", "bytes=0-1")
            }
            val code = probe.responseCode
            val cr = probe.getHeaderField("Content-Range")
            if (code == 206 && !cr.isNullOrBlank() && cr.contains("/")) {
                totalSize = cr.substringAfter("/").trim().toLongOrNull() ?: -1L
            } else if (code in 200..299) {
                totalSize = probe.contentLengthLong
            }
            probe.disconnect()
        } catch (_: Exception) {}

        var lastPct = -1
        fun report(done: Long) {
            if (totalSize > 0L) {
                val pct = ((done * 100L) / totalSize).toInt().coerceIn(0, 100)
                if (pct != lastPct && (pct - lastPct >= 3 || pct == 100)) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }

        // Chunked 1.5MB Range requests bypass YouTube's single-request throttling!
        if (totalSize > 0L) {
            val chunkSize = 1536L * 1024L
            var downloaded = 0L
            FileOutputStream(dest).use { out ->
                val buf = ByteArray(32 * 1024)
                while (downloaded < totalSize) {
                    val end = (downloaded + chunkSize - 1L).coerceAtMost(totalSize - 1L)
                    var chunkOk = false
                    for (attempt in 0..2) {
                        var conn: HttpURLConnection? = null
                        try {
                            val c = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 12000
                                readTimeout = 15000
                                setRequestProperty("User-Agent", ua)
                                setRequestProperty("Range", "bytes=$downloaded-$end")
                            }
                            conn = c
                            if (c.responseCode in 200..299) {
                                c.inputStream.use { inp ->
                                    while (true) {
                                        val r = inp.read(buf)
                                        if (r <= 0) break
                                        out.write(buf, 0, r)
                                        downloaded += r
                                        report(downloaded)
                                    }
                                }
                                chunkOk = true
                                break
                            }
                        } catch (_: Exception) {
                        } finally {
                            conn?.disconnect()
                        }
                    }
                    if (!chunkOk) return false
                }
            }
            return dest.exists() && dest.length() > 1024L
        }

        // Direct fallback when Content-Length is not reported
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("User-Agent", ua)
            }
            conn = c
            if (c.responseCode !in 200..299) return false
            totalSize = c.contentLengthLong
            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            FileOutputStream(dest).use { out ->
                c.inputStream.use { inp ->
                    while (true) {
                        val r = inp.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        downloaded += r
                        report(downloaded)
                    }
                }
            }
            dest.exists() && dest.length() > 1024L
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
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
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val relPath = if (isAudio) "${Environment.DIRECTORY_MUSIC}/PlayTube"
                else "${Environment.DIRECTORY_MOVIES}/PlayTube"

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
                val uri = resolver.insert(collection, cv) ?: return false
                resolver.openOutputStream(uri)?.use { copyFileToStream(srcFile, it) } ?: return false
                cv.clear()
                cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, cv, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val baseDir = Environment.getExternalStoragePublicDirectory(
                    if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
                )
                val outDir = File(baseDir, "PlayTube").apply { mkdirs() }
                val dest = File(outDir, fileName)
                FileOutputStream(dest).use { copyFileToStream(srcFile, it) }
                MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
                true
            }
        } catch (_: Throwable) {
            false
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

        // Header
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

        // Video Preview Mini Card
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

        // Loading State
        val loadingBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), dp(18))
            addView(ProgressBar(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
            })
            addView(TextView(ctx).apply {
                text = "Fetching available qualities..."; textSize = 12f; setTextColor(p.textSecondary)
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
                    MediaDownloadManager.startDownload(ctx, title, artist, opt) { ok, isAud ->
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

        YoutubeStreamExtractor.fetchOptions(videoId, fallbackStreamingJson) { list ->
            if (!dialog.isShowing) return@fetchOptions
            loadingBox.visibility = View.GONE
            optionsScroll.visibility = View.VISIBLE
            optionsCol.visibility = View.VISIBLE
            optionsCol.removeAllViews()

            if (list.isEmpty()) {
                optionsCol.addView(TextView(ctx).apply {
                    text = "Could not fetch download streams for this video right now.\nTry playing it for 2 seconds and tap Download again."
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
