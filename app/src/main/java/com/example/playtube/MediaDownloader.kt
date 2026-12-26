package com.example.playtube

import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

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
    private val mainHandler = Handler(Looper.getMainLooper())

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
            label = "1080p Full HD MP4",
            subLabel = "H.264 + AAC • Movies/PlayTube",
            isAudio = false,
            formatSelector = "bestvideo[height<=1080][vcodec^=avc1]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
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
        ),
        DownloadOption(
            label = "360p MP4",
            subLabel = "Data Saver • Movies/PlayTube",
            isAudio = false,
            formatSelector = "bestvideo[height<=360]+bestaudio/best[height<=360]/best",
            audioCodec = null,
            audioQuality = null,
            mimeType = "video/mp4",
            ext = "mp4",
            approxBytes = 0L,
            height = 360
        )
    )

    fun fetchOptions(ctx: Context, videoId: String, onResult: (List<DownloadOption>) -> Unit) {
        val appCtx = ctx.applicationContext
        executor.execute {
            if (!YtDlpEngine.ensureInitialized(appCtx)) {
                mainHandler.post { onResult(defaultPresetOptions()) }
                return@execute
            }
            YtDlpEngine.maybeAutoUpdate(appCtx, force = false)

            var parsed = queryFormatsWithYtDlp(videoId)
            if (parsed.isEmpty()) {
                // Auto-update yt-dlp once and retry if extraction returned empty
                if (YtDlpEngine.maybeAutoUpdate(appCtx, force = true)) {
                    parsed = queryFormatsWithYtDlp(videoId)
                }
            }
            val finalOpts = if (parsed.isNotEmpty()) parsed else defaultPresetOptions()
            mainHandler.post { onResult(finalOpts) }
        }
    }

    private fun queryFormatsWithYtDlp(videoId: String): List<DownloadOption> {
        return try {
            val req = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId").apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--socket-timeout", "12")
            }
            val res = YoutubeDL.getInstance().execute(req)
            val raw = res.out.trim()
            val start = raw.indexOf('{')
            if (start < 0) return emptyList()
            val root = JSONObject(raw.substring(start))
            parseYtDlpJson(root)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseYtDlpJson(root: JSONObject): List<DownloadOption> {
        val formats = root.optJSONArray("formats") ?: JSONArray()
        val durationSec = root.optDouble("duration", 0.0).coerceAtLeast(0.0)

        var bestAudioSize = 0L
        var bestAudioKbps = 0
        var bestOpusKbps = 0
        var bestOpusSize = 0L

        data class VidInfo(val height: Int, val fps: Int, val size: Long, val isAvc: Boolean)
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

            // Audio-only streams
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

            // Video streams
            if (vcodec != "none" && vcodec.isNotBlank()) {
                val h = f.optInt("height", 0)
                if (h !in 240..2160) continue
                val fps = f.optInt("fps", 30)
                val isAvc = vcodec.startsWith("avc") || vcodec.contains("h264")
                val prev = videoByHeight[h]
                if (prev == null || (isAvc && !prev.isAvc) || (isAvc == prev.isAvc && estBytes > prev.size)) {
                    videoByHeight[h] = VidInfo(h, fps, estBytes, isAvc)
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
        for (targetH in allowedHeights) {
            val match = videoByHeight.values.firstOrNull { kotlin.math.abs(it.height - targetH) <= 40 } ?: continue
            val h = match.height
            val qLbl = when {
                h >= 2100 -> "4K (2160p)"
                h >= 1400 -> "2K (1440p)"
                h >= 1040 -> if (match.fps >= 50) "1080p60 Full HD" else "1080p Full HD"
                h >= 700 -> if (match.fps >= 50) "720p60 HD" else "720p HD"
                else -> "${h}p"
            }
            val totalEst = if (match.size > 0L) match.size + topAudioBytes else 0L
            videoList.add(
                DownloadOption(
                    label = "$qLbl MP4",
                    subLabel = "yt-dlp + FFmpeg • Movies/PlayTube",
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

        return if (videoList.isNotEmpty()) audioList + videoList else defaultPresetOptions()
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
        updateNotif("Preparing ${opt.label}...", -1, done = false)

        executor.execute {
            val jobDir = File(appCtx.cacheDir, "ytdl_job_$notifId").apply { mkdirs() }
            var ok = false
            var errMsg = "Download error"

            try {
                if (!YtDlpEngine.ensureInitialized(appCtx)) {
                    errMsg = "Engine init failed"
                    throw IllegalStateException(errMsg)
                }

                fun runYtDlpDownload(): File? {
                    jobDir.listFiles()?.forEach { try { it.delete() } catch (_: Exception) {} }
                    val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                    val req = YoutubeDLRequest(watchUrl).apply {
                        addOption("--no-playlist")
                        addOption("--no-mtime")
                        addOption("--no-part")
                        addOption("--add-metadata")
                        addOption("-f", opt.formatSelector)
                        if (opt.isAudio) {
                            addOption("-x")
                            addOption("--audio-format", opt.audioCodec ?: "m4a")
                            addOption("--audio-quality", opt.audioQuality ?: "0")
                        } else {
                            addOption("--merge-output-format", "mp4")
                        }
                        addOption("-o", File(jobDir, "media.%(ext)s").absolutePath)
                    }

                    var lastPct = -1
                    val pid = "pt_dl_$notifId"
                    YoutubeDL.getInstance().execute(req, pid) { progress, etaSec, _ ->
                        val p = progress.toInt().coerceIn(0, 99)
                        if (p != lastPct && (p - lastPct >= 2 || p >= 98)) {
                            lastPct = p
                            val etaTxt = if (etaSec > 0L) " • ${etaSec}s left" else ""
                            val stage = if (p >= 98) "Merging with FFmpeg..." else "Downloading ${opt.label} ($p%)$etaTxt"
                            updateNotif(stage, p, done = false)
                        }
                    }

                    return jobDir.listFiles()
                        ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                        ?.maxByOrNull { it.length() }
                }

                var outFile = try {
                    runYtDlpDownload()
                } catch (firstErr: Throwable) {
                    errMsg = firstErr.message?.lines()?.lastOrNull { it.isNotBlank() }?.take(70) ?: "yt-dlp error"
                    // Auto-update yt-dlp and retry ONCE automatically if first attempt failed!
                    updateNotif("Updating yt-dlp engine & retrying...", -1, done = false)
                    if (YtDlpEngine.maybeAutoUpdate(appCtx, force = true)) {
                        runYtDlpDownload()
                    } else null
                }

                if (outFile == null || !outFile.exists() || outFile.length() < 1024L) {
                    throw IllegalStateException(errMsg)
                }

                val actualExt = outFile.extension.lowercase(Locale.US).ifBlank { opt.ext }
                val actualMime = when (actualExt) {
                    "mp3" -> "audio/mpeg"
                    "m4a" -> "audio/mp4"
                    "opus", "webm" -> if (opt.isAudio) "audio/webm" else "video/webm"
                    "mkv" -> "video/x-matroska"
                    else -> if (opt.isAudio) "audio/mp4" else "video/mp4"
                }
                val fileName = "${safeTitle}_${if (opt.isAudio) "audio" else "${opt.height}p"}.$actualExt"

                updateNotif("Saving to Storage...", 99, done = false)
                ok = saveToDeviceStorage(appCtx, outFile, fileName, safeTitle, cleanArtist, actualMime, opt.isAudio)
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
                try { jobDir.deleteRecursively() } catch (_: Exception) {}
            }

            if (ok) {
                val locText = if (opt.isAudio) "Saved to Music/PlayTube" else "Saved to Movies/PlayTube"
                updateNotif(locText, 100, done = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "$locText (${opt.label})", Toast.LENGTH_LONG).show()
                    onFinished(true, opt.isAudio)
                }
            } else {
                updateNotif("Failed: $errMsg", 0, done = false, failed = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed: $errMsg", Toast.LENGTH_LONG).show()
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
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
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
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(ExtraIcons.refresh(dp(16), p.textSecondary))
                background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                AppTheme.attachBounce(this)
                setOnClickListener {
                    Toast.makeText(ctx, "Updating yt-dlp engine...", Toast.LENGTH_SHORT).show()
                    YtDlpEngine.updateManualAsync(ctx) { updated ->
                        Toast.makeText(
                            ctx,
                            if (updated) "yt-dlp engine updated!" else "Engine is already up to date",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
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
            setPadding(dp(8), dp(14), dp(8), dp(14))
            addView(ProgressBar(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
            })
            addView(TextView(ctx).apply {
                text = "Scanning HD Video & Audio qualities..."; textSize = 12f; setTextColor(p.textSecondary)
            })
        }
        root.addView(loadingBox)

        val optionsCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val optionsScroll = ScrollView(ctx).apply {
            addView(optionsCol)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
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

        YoutubeStreamExtractor.fetchOptions(ctx, videoId) { list ->
            if (!dialog.isShowing) return@fetchOptions
            loadingBox.visibility = View.GONE
            optionsScroll.visibility = View.VISIBLE
            optionsCol.visibility = View.VISIBLE
            optionsCol.removeAllViews()

            optionsScroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (list.size > 5) UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(330))
                else ViewGroup.LayoutParams.WRAP_CONTENT
            )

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
