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
import kotlin.random.Random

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
    val referer: String = "",
    val isHls: Boolean = false
)

object YoutubeStreamExtractor {
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val WEB_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    private data class ClientProfile(
        val name: String,
        val clientId: String,
        val version: String,
        val userAgent: String,
        val bodyExtra: Map<String, Any>,
        val thirdPartyEmbed: Boolean = false
    )

    private val iosProfile = ClientProfile(
        name = "IOS",
        clientId = "5",
        version = "20.10.4",
        userAgent = IOS_UA,
        bodyExtra = mapOf(
            "deviceMake" to "Apple",
            "deviceModel" to "iPhone16,2",
            "osName" to "iPhone",
            "osVersion" to "18.3.2.22D82",
            "utcOffsetMinutes" to 330
        )
    )

    private val directClients = listOf(
        ClientProfile(
            name = "ANDROID_VR",
            clientId = "28",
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
            name = "ANDROID_MUSIC",
            clientId = "21",
            version = "7.29.52",
            userAgent = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14; en_US) gzip",
            bodyExtra = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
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
            name = "ANDROID_CREATOR",
            clientId = "14",
            version = "24.21.100",
            userAgent = "com.google.android.youtube.creator/24.21.100 (Linux; U; Android 14; en_US) gzip",
            bodyExtra = mapOf(
                "osName" to "Android",
                "osVersion" to "14",
                "androidSdkVersion" to 34
            )
        )
    )

    private val pipedInstances = listOf(
        "https://api.piped.private.coffee",
        "https://pipedapi.adminforge.de",
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.leptons.xyz"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be"
    )

    private val cobaltInstances = listOf(
        "https://cobalt-api.meowing.de",
        "https://cobalt-backend.canine.tools",
        "https://api.cobalt.tools"
    )

    private fun randomCpn(): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"
        return buildString(16) { repeat(16) { append(chars[Random.nextInt(chars.length)]) } }
    }

    fun fetchOptions(
        videoId: String,
        fallbackStreamingJson: String?,
        capturedWebUrls: List<String> = emptyList(),
        onResult: (List<DownloadOption>) -> Unit
    ) {
        executor.execute {
            val webCookie = try { CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty() } catch (_: Throwable) { "" }
            val collectedAudio = mutableListOf<DownloadOption>()
            val collectedVideo = LinkedHashMap<Int, DownloadOption>()

            fun mergeVerified(opts: List<DownloadOption>) {
                for (o in opts) {
                    if (o.isAudio) {
                        if (collectedAudio.none { it.label == o.label && it.ext == o.ext }) {
                            collectedAudio.add(o)
                        }
                    } else {
                        val cur = collectedVideo[o.height]
                        // Prefer verified HLS (immune to mid-stream 403!) or higher bitrate verified stream
                        if (cur == null || (o.isHls && !cur.isHls) || (o.bitrate > cur.bitrate && o.isHls == cur.isHls)) {
                            collectedVideo[o.height] = o
                        }
                    }
                }
            }

            // PRIORITY 1: iOS HLS Master Manifest (immune to HTTP 403 / PO-token blocks!)
            val iosSd = requestInnertubeStreamingData(videoId, iosProfile)
            if (iosSd != null) {
                val hlsUrl = iosSd.optString("hlsManifestUrl")
                if (hlsUrl.startsWith("http")) {
                    val hlsOpts = parseHlsMasterManifest(hlsUrl, IOS_UA)
                    if (hlsOpts.isNotEmpty()) mergeVerified(hlsOpts)
                }
            }

            // PRIORITY 2: Direct Innertube clients with STRICT 2-chunk HTTP 206 verification
            if (collectedAudio.isEmpty() || collectedVideo.size < 2) {
                for (prof in directClients) {
                    val sd = requestInnertubeStreamingData(videoId, prof) ?: continue
                    val hls = sd.optString("hlsManifestUrl")
                    if (hls.startsWith("http") && collectedVideo.isEmpty()) {
                        mergeVerified(parseHlsMasterManifest(hls, prof.userAgent))
                    }
                    val parsed = parseStreamingData(sd, prof.userAgent, "", "")
                    val working = verifyEachOptionStrict(parsed)
                    if (working.isNotEmpty()) {
                        mergeVerified(working)
                        if (collectedAudio.isNotEmpty() && collectedVideo.size >= 2) break
                    }
                }
            }

            // PRIORITY 3: Live WebView streamingData (with session cookies & Origin)
            if ((collectedAudio.isEmpty() || collectedVideo.isEmpty()) &&
                !fallbackStreamingJson.isNullOrBlank() && fallbackStreamingJson != "null"
            ) {
                try {
                    val cleaned = fallbackStreamingJson.trim().let {
                        if (it.startsWith("\"") && it.endsWith("\"")) JSONObject("{\"v\":$it}").optString("v") else it
                    }
                    if (cleaned.startsWith("{")) {
                        val sd = JSONObject(cleaned)
                        val hls = sd.optString("hlsManifestUrl")
                        if (hls.startsWith("http")) mergeVerified(parseHlsMasterManifest(hls, WEB_UA))
                        val parsed = parseStreamingData(sd, WEB_UA, webCookie, "https://m.youtube.com/")
                        mergeVerified(verifyEachOptionStrict(parsed))
                    }
                } catch (_: Exception) {}
            }

            // PRIORITY 4: Live captured WebView playback URLs
            if ((collectedAudio.isEmpty() || collectedVideo.isEmpty()) && capturedWebUrls.isNotEmpty()) {
                mergeVerified(buildOptionsFromCapturedUrls(capturedWebUrls, WEB_UA, webCookie))
            }

            // PRIORITY 5: Server-deciphered Piped / Invidious / Cobalt fallbacks
            if (collectedAudio.isEmpty() || collectedVideo.isEmpty()) {
                for (base in pipedInstances) {
                    val working = verifyEachOptionStrict(fetchFromPiped(base, videoId))
                    if (working.isNotEmpty()) {
                        mergeVerified(working)
                        if (collectedAudio.isNotEmpty() && collectedVideo.isNotEmpty()) break
                    }
                }
            }
            if (collectedAudio.isEmpty() || collectedVideo.isEmpty()) {
                for (base in invidiousInstances) {
                    val working = verifyEachOptionStrict(fetchFromInvidious(base, videoId))
                    if (working.isNotEmpty()) {
                        mergeVerified(working)
                        if (collectedAudio.isNotEmpty() && collectedVideo.isNotEmpty()) break
                    }
                }
            }
            if (collectedAudio.isEmpty() || collectedVideo.isEmpty()) {
                mergeVerified(fetchFromCobalt(videoId))
            }

            val finalAudios = collectedAudio.sortedByDescending { it.bitrate }.take(4)
            val finalVideos = collectedVideo.values.sortedByDescending { it.height }.take(6)
            mainHandler.post { onResult(finalAudios + finalVideos) }
        }
    }

    // Emergency runtime HLS fallback if a non-HLS stream unexpectedly 403s mid-download
    fun fetchEmergencyHlsOption(videoId: String, wantAudio: Boolean, targetHeight: Int): DownloadOption? {
        val sd = requestInnertubeStreamingData(videoId, iosProfile) ?: return null
        val hls = sd.optString("hlsManifestUrl")
        if (!hls.startsWith("http")) return null
        val opts = parseHlsMasterManifest(hls, IOS_UA)
        return if (wantAudio) {
            opts.firstOrNull { it.isAudio }
        } else {
            val vids = opts.filter { !it.isAudio }
            vids.minByOrNull { kotlin.math.abs(it.height - targetHeight) } ?: vids.firstOrNull()
        }
    }

    // Strict 2-range check (0-8KB AND 64KB-72KB) so fake/throttled 403 streams are NEVER shown
    private fun verifyEachOptionStrict(opts: List<DownloadOption>): List<DownloadOption> {
        if (opts.isEmpty()) return emptyList()
        val cache = HashMap<String, Boolean>()
        fun ok(u: String, ua: String, ck: String, ref: String): Boolean {
            return cache.getOrPut(u) { verifyStreamDoubleProbe(u, ua, ck, ref) }
        }
        val out = mutableListOf<DownloadOption>()
        var aCount = 0; var vCount = 0
        for (o in opts) {
            if (o.isHls) { out.add(o); continue }
            if (o.isAudio) {
                if (aCount >= 3) continue
                aCount++
                if (ok(o.videoUrl, o.userAgent, o.cookie, o.referer)) out.add(o)
            } else {
                if (vCount >= 5) continue
                vCount++
                val vOk = ok(o.videoUrl, o.userAgent, o.cookie, o.referer)
                val aOk = o.audioUrl.isNullOrBlank() || ok(o.audioUrl, o.userAgent, o.cookie, o.referer)
                if (vOk && aOk) out.add(o)
            }
        }
        return out
    }

    fun verifyStreamDoubleProbe(streamUrl: String, ua: String, cookie: String, referer: String): Boolean {
        fun probe(range: String): Boolean {
            var conn: HttpURLConnection? = null
            return try {
                val c = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4500
                    readTimeout = 4500
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", ua)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Range", range)
                    if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                    if (referer.isNotBlank()) {
                        setRequestProperty("Referer", referer)
                        setRequestProperty("Origin", "https://m.youtube.com")
                    }
                }
                conn = c
                val code = c.responseCode
                if (code == 200 || code == 206) {
                    val buf = ByteArray(64)
                    c.inputStream.use { it.read(buf) } > 0
                } else false
            } catch (_: Throwable) {
                false
            } finally {
                conn?.disconnect()
            }
        }
        return probe("bytes=0-8191") && probe("bytes=65536-73727")
    }

    private fun verifyHlsSegmentReadable(playlistUrl: String, ua: String): Boolean {
        val text = fetchText(playlistUrl, ua) ?: return false
        val base = try { URL(playlistUrl) } catch (_: Exception) { return false }
        val firstSeg = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return false
        val segUrl = try { URL(base, firstSeg).toString() } catch (_: Exception) { firstSeg }
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(segUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Range", "bytes=0-4095")
            }
            conn = c
            val code = c.responseCode
            if (code == 200 || code == 206) {
                val buf = ByteArray(32)
                c.inputStream.use { it.read(buf) } > 0
            } else false
        } catch (_: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseHlsMasterManifest(manifestUrl: String, ua: String): List<DownloadOption> {
        val text = fetchText(manifestUrl, ua) ?: return emptyList()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val audioPlaylists = mutableListOf<Pair<String, String>>()
        val videoPlaylists = LinkedHashMap<Int, Triple<Int, String, Boolean>>()
        val base = try { URL(manifestUrl) } catch (_: Exception) { return emptyList() }

        fun resolve(u: String): String = try { URL(base, u).toString() } catch (_: Exception) { u }
        fun attr(line: String, key: String): String {
            val mQuoted = Regex("$key=\"([^\"]+)\"").find(line)
            if (mQuoted != null) return mQuoted.groupValues[1]
            val mPlain = Regex("$key=([^,\\s]+)").find(line)
            return mPlain?.groupValues?.getOrNull(1).orEmpty()
        }

        for (i in lines.indices) {
            val ln = lines[i]
            if (ln.startsWith("#EXT-X-MEDIA:") && ln.contains("TYPE=AUDIO")) {
                val uri = attr(ln, "URI")
                if (uri.isNotBlank()) {
                    val name = attr(ln, "NAME").ifBlank { "High Quality AAC" }
                    val groupId = attr(ln, "GROUP-ID")
                    val full = resolve(uri)
                    val isHigh = groupId.contains("234") || groupId.contains("140") || name.contains("high", true)
                    if (isHigh) audioPlaylists.add(0, name to full) else audioPlaylists.add(name to full)
                }
            } else if (ln.startsWith("#EXT-X-STREAM-INF:") && i + 1 < lines.size) {
                val nextUrl = lines[i + 1]
                if (!nextUrl.startsWith("#")) {
                    val res = attr(ln, "RESOLUTION")
                    val h = res.substringAfter("x", "").toIntOrNull() ?: 0
                    val bw = attr(ln, "BANDWIDTH").toIntOrNull() ?: (h * 1500)
                    val codecs = attr(ln, "CODECS").lowercase(Locale.US)
                    val isAvc = codecs.isBlank() || codecs.contains("avc") || codecs.contains("mp4a")
                    val hasAudioGroup = ln.contains("AUDIO=")
                    if (h in 240..2160 && isAvc) {
                        val full = resolve(nextUrl)
                        val prev = videoPlaylists[h]
                        if (prev == null || bw > prev.first) {
                            videoPlaylists[h] = Triple(bw, full, hasAudioGroup)
                        }
                    }
                }
            }
        }

        val out = mutableListOf<DownloadOption>()
        val bestAudioUrl = audioPlaylists.firstOrNull()?.second
        val audioOk = !bestAudioUrl.isNullOrBlank() && verifyHlsSegmentReadable(bestAudioUrl, ua)
        if (audioOk && bestAudioUrl != null) {
            out.add(
                DownloadOption(
                    label = "Best Quality M4A Audio",
                    subLabel = "Verified HD AAC • Music/PlayTube",
                    isAudio = true,
                    videoUrl = bestAudioUrl,
                    audioUrl = null,
                    mimeType = "audio/mp4",
                    ext = "m4a",
                    approxBytes = 0L,
                    height = 0,
                    bitrate = 160000,
                    userAgent = ua,
                    isHls = true
                )
            )
            // Secondary standard audio option if available
            audioPlaylists.getOrNull(1)?.second?.takeIf { it != bestAudioUrl }?.let { medUrl ->
                out.add(
                    DownloadOption(
                        label = "Standard M4A Audio",
                        subLabel = "Compact AAC • Music/PlayTube",
                        isAudio = true,
                        videoUrl = medUrl,
                        audioUrl = null,
                        mimeType = "audio/mp4",
                        ext = "m4a",
                        approxBytes = 0L,
                        height = 0,
                        bitrate = 96000,
                        userAgent = ua,
                        isHls = true
                    )
                )
            }
        }

        val sortedVids = videoPlaylists.entries.sortedByDescending { it.key }
        val firstVidEntry = sortedVids.firstOrNull()
        val vidOk = firstVidEntry != null && verifyHlsSegmentReadable(firstVidEntry.value.second, ua)
        if (vidOk) {
            sortedVids.forEach { (h, triple) ->
                val (bw, vUrl, needsAudio) = triple
                if (needsAudio && !audioOk) return@forEach
                val qLbl = when {
                    h >= 2160 -> "4K (2160p)"
                    h >= 1440 -> "2K (1440p)"
                    h >= 1080 -> "1080p Full HD"
                    h >= 720 -> "720p HD"
                    else -> "${h}p"
                }
                out.add(
                    DownloadOption(
                        label = "$qLbl MP4",
                        subLabel = "Verified HD • Movies/PlayTube",
                        isAudio = false,
                        videoUrl = vUrl,
                        audioUrl = if (needsAudio) bestAudioUrl else null,
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = 0L,
                        height = h,
                        bitrate = bw,
                        userAgent = ua,
                        isHls = true
                    )
                )
            }
        }
        return out
    }

    fun fetchText(urlStr: String, ua: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6500
                readTimeout = 6500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
            }
            conn = c
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromCobalt(videoId: String): List<DownloadOption> {
        val out = mutableListOf<DownloadOption>()
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        for (base in cobaltInstances) {
            var gotAny = false
            requestCobaltUrl(base, watchUrl, isAudio = true, quality = "1080")?.let { aUrl ->
                out.add(
                    DownloadOption(
                        label = "Best Quality MP3 Audio",
                        subLabel = "High Bitrate • Music/PlayTube",
                        isAudio = true,
                        videoUrl = aUrl,
                        audioUrl = null,
                        mimeType = "audio/mpeg",
                        ext = "mp3",
                        approxBytes = 0L,
                        height = 0,
                        bitrate = 192000,
                        userAgent = WEB_UA
                    )
                )
                gotAny = true
            }
            for (q in listOf(1080, 720)) {
                requestCobaltUrl(base, watchUrl, isAudio = false, quality = q.toString())?.let { vUrl ->
                    out.add(
                        DownloadOption(
                            label = "${q}p HD MP4",
                            subLabel = "Direct HD MP4 • Movies/PlayTube",
                            isAudio = false,
                            videoUrl = vUrl,
                            audioUrl = null,
                            mimeType = "video/mp4",
                            ext = "mp4",
                            approxBytes = 0L,
                            height = q,
                            bitrate = q * 2000,
                            userAgent = WEB_UA
                        )
                    )
                    gotAny = true
                }
            }
            if (gotAny) break
        }
        return out
    }

    private fun requestCobaltUrl(base: String, watchUrl: String, isAudio: Boolean, quality: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("$base/").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 6000
                doOutput = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", WEB_UA)
            }
            conn = c
            val body = JSONObject().apply {
                put("url", watchUrl)
                put("downloadMode", if (isAudio) "audio" else "auto")
                if (isAudio) {
                    put("audioFormat", "mp3")
                    put("audioBitrate", "192")
                } else {
                    put("videoQuality", quality)
                }
            }
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode in 200..299) {
                val obj = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                obj.optString("url").takeIf { it.startsWith("http") }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromPiped(baseUrl: String, videoId: String): List<DownloadOption> {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("$baseUrl/streams/$videoId").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", WEB_UA)
                setRequestProperty("Accept", "application/json")
            }
            conn = c
            if (c.responseCode !in 200..299) return emptyList()
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val hls = root.optString("hls")
            if (hls.startsWith("http")) {
                val hlsOpts = parseHlsMasterManifest(hls, WEB_UA)
                if (hlsOpts.isNotEmpty()) return hlsOpts
            }
            val audios = mutableListOf<DownloadOption>()
            val aArr = root.optJSONArray("audioStreams") ?: JSONArray()
            for (i in 0 until aArr.length()) {
                val o = aArr.optJSONObject(i) ?: continue
                val u = o.optString("url")
                if (!u.startsWith("http")) continue
                val mime = o.optString("mimeType").lowercase(Locale.US)
                val isM4a = mime.contains("mp4") || o.optString("format").equals("M4A", true)
                val isWebm = mime.contains("webm") || o.optString("format").equals("WEBMA_OPUS", true)
                if (!isM4a && !isWebm) continue
                val br = o.optInt("bitrate", 128000)
                val kbps = (br / 1000).coerceAtLeast(32)
                audios.add(
                    DownloadOption(
                        label = "${if (isM4a) "M4A AAC" else "Opus Audio"} • ${kbps} kbps",
                        subLabel = "High Quality • Music/PlayTube",
                        isAudio = true,
                        videoUrl = u,
                        audioUrl = null,
                        mimeType = if (isM4a) "audio/mp4" else "audio/webm",
                        ext = if (isM4a) "m4a" else "webm",
                        approxBytes = o.optLong("contentLength", 0L),
                        height = 0,
                        bitrate = br,
                        userAgent = WEB_UA
                    )
                )
            }
            val bestM4a = audios.filter { it.ext == "m4a" }.maxByOrNull { it.bitrate }
            val vMap = LinkedHashMap<Int, DownloadOption>()
            val vArr = root.optJSONArray("videoStreams") ?: JSONArray()
            for (i in 0 until vArr.length()) {
                val o = vArr.optJSONObject(i) ?: continue
                val u = o.optString("url")
                if (!u.startsWith("http")) continue
                val mime = o.optString("mimeType").lowercase(Locale.US)
                if (!mime.contains("mp4") && !o.optString("format").equals("MPEG_4", true)) continue
                val h = o.optInt("height", 0)
                if (h < 240 || h > 2160) continue
                val videoOnly = o.optBoolean("videoOnly", true)
                if (videoOnly && bestM4a == null) continue
                val br = o.optInt("bitrate", h * 1000)
                val sz = o.optLong("contentLength", 0L)
                val totalSz = if (videoOnly && sz > 0L && bestM4a != null) sz + bestM4a.approxBytes else sz
                val qLbl = o.optString("quality").ifBlank { "${h}p" }
                if (!vMap.containsKey(h)) {
                    vMap[h] = DownloadOption(
                        label = "$qLbl MP4",
                        subLabel = if (!videoOnly) "Direct MP4 • Movies/PlayTube" else "H.264 + AAC • Movies/PlayTube",
                        isAudio = false,
                        videoUrl = u,
                        audioUrl = if (videoOnly) bestM4a?.videoUrl else null,
                        mimeType = "video/mp4",
                        ext = "mp4",
                        approxBytes = totalSz,
                        height = h,
                        bitrate = br,
                        userAgent = WEB_UA
                    )
                }
            }
            audios.sortedByDescending { it.bitrate }.take(3) + vMap.values.sortedByDescending { it.height }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromInvidious(baseUrl: String, videoId: String): List<DownloadOption> {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("$baseUrl/api/v1/videos/$videoId?local=true").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", WEB_UA)
                setRequestProperty("Accept", "application/json")
            }
            conn = c
            if (c.responseCode !in 200..299) return emptyList()
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val sd = JSONObject().apply {
                put("formats", root.optJSONArray("formatStreams") ?: JSONArray())
                put("adaptiveFormats", root.optJSONArray("adaptiveFormats") ?: JSONArray())
            }
            parseStreamingData(sd, WEB_UA, "", "")
        } catch (_: Throwable) {
            emptyList()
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
                val br = when (itag) { 251, 141 -> 160000; 140 -> 128000; else -> 128000 }
                if (!audioByItag.containsKey(itag) && verifyStreamDoubleProbe(clean, ua, cookie, "https://m.youtube.com/")) {
                    audioByItag[itag] = DownloadOption(
                        label = if (isMp4) "High Audio M4A (${br / 1000} kbps)" else "High Audio Opus (${br / 1000} kbps)",
                        subLabel = "Direct player stream • Music/PlayTube",
                        isAudio = true,
                        videoUrl = clean,
                        audioUrl = null,
                        mimeType = if (isMp4) "audio/mp4" else "audio/webm",
                        ext = if (isMp4) "m4a" else "webm",
                        approxBytes = clen,
                        height = 0,
                        bitrate = br,
                        userAgent = ua,
                        cookie = cookie,
                        referer = "https://m.youtube.com/"
                    )
                }
            } else if (mime.contains("video/mp4")) {
                val h = when (itag) { 137, 299 -> 1080; 136, 298, 22 -> 720; 135 -> 480; 18, 134 -> 360; else -> 480 }
                val isMuxed = (itag == 18 || itag == 22)
                if (!videoByItag.containsKey(itag) && verifyStreamDoubleProbe(clean, ua, cookie, "https://m.youtube.com/")) {
                    videoByItag[itag] = DownloadOption(
                        label = "${h}p MP4",
                        subLabel = "Direct player stream • Movies/PlayTube",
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
        return audioByItag.values.sortedByDescending { it.bitrate } + videos
    }

    private fun requestInnertubeStreamingData(videoId: String, prof: ClientProfile): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            val c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6500
                readTimeout = 6500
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
                put("cpn", randomCpn())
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

        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val u = f.optString("url")
            if (!u.startsWith("http")) continue
            val rawMime = f.optString("mimeType").ifBlank { f.optString("type") }.lowercase(Locale.US)
            if (!rawMime.startsWith("audio/")) continue
            val isM4a = rawMime.contains("mp4")
            val isWebm = rawMime.contains("webm")
            if (!isM4a && !isWebm) continue
            val br = f.optInt("averageBitrate", f.optInt("bitrate", f.optString("bitrate").toIntOrNull() ?: 128000))
            val kbps = (br / 1000).coerceAtLeast(32)
            val len = f.optString("contentLength").toLongOrNull() ?: f.optString("clen").toLongOrNull() ?: 0L
            allAudio.add(
                DownloadOption(
                    label = "${if (isM4a) "M4A AAC" else "Opus Audio"} • ${kbps} kbps",
                    subLabel = if (isM4a) "Universal Music • Music/PlayTube" else "Highest clarity • Music/PlayTube",
                    isAudio = true,
                    videoUrl = u,
                    audioUrl = null,
                    mimeType = if (isM4a) "audio/mp4" else "audio/webm",
                    ext = if (isM4a) "m4a" else "webm",
                    approxBytes = len,
                    height = 0,
                    bitrate = br,
                    userAgent = ua,
                    cookie = cookie,
                    referer = referer
                )
            )
        }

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

        for (i in 0 until progressive.length()) {
            val f = progressive.optJSONObject(i) ?: continue
            val u = f.optString("url")
            if (!u.startsWith("http")) continue
            val rawMime = f.optString("mimeType").ifBlank { f.optString("type") }.lowercase(Locale.US)
            if (!rawMime.contains("video/mp4")) continue
            val qLabelRaw = f.optString("qualityLabel").ifBlank { f.optString("resolution") }
            val h = f.optInt("height", qLabelRaw.filter { it.isDigit() }.toIntOrNull() ?: 360)
            val br = f.optInt("bitrate", h * 1000)
            val len = f.optString("contentLength").toLongOrNull() ?: f.optString("clen").toLongOrNull() ?: 0L
            val lbl = qLabelRaw.ifBlank { "${h}p" }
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

        if (bestM4a != null) {
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val u = f.optString("url")
                if (!u.startsWith("http")) continue
                val rawMime = f.optString("mimeType").ifBlank { f.optString("type") }.lowercase(Locale.US)
                if (!rawMime.contains("video/mp4")) continue
                val isAvc = rawMime.contains("avc1")
                val qLabelRaw = f.optString("qualityLabel").ifBlank { f.optString("resolution") }
                val h = f.optInt("height", qLabelRaw.filter { it.isDigit() }.toIntOrNull() ?: 0)
                if (h < 240 || h > 2160) continue
                val br = f.optInt("bitrate", h * 1000)
                val vLen = f.optString("contentLength").toLongOrNull() ?: f.optString("clen").toLongOrNull() ?: 0L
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
        initialOpt: DownloadOption,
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
            Toast.makeText(appCtx, "Downloading ${initialOpt.label}...", Toast.LENGTH_SHORT).show()
        }
        updateNotif("Starting ${initialOpt.label}...", -1, done = false)

        executor.execute {
            val tmpDir = File(appCtx.cacheDir, "dl_tmp").apply { mkdirs() }
            val tmpMain = File(tmpDir, "m_${notifId}.bin")
            val tmpAudio = File(tmpDir, "a_${notifId}.bin")
            val tmpMuxed = File(tmpDir, "x_${notifId}.${initialOpt.ext}")

            fun executeOption(opt: DownloadOption): Pair<File?, String?> {
                try { tmpMain.delete(); tmpAudio.delete(); tmpMuxed.delete() } catch (_: Exception) {}
                return if (opt.isHls) {
                    if (opt.isAudio) {
                        val (isFmp4, err) = downloadHlsPlaylistToFile(opt.videoUrl, opt.userAgent, tmpAudio) { p ->
                            updateNotif("Downloading Audio ($p%)", (p * 0.88f).toInt(), done = false)
                        }
                        if (err != null) return null to err
                        if (isFmp4) tmpAudio to null
                        else {
                            updateNotif("Finalizing M4A Audio...", 94, done = false)
                            if (remuxSingleFile(tmpAudio, tmpMuxed, keepVideo = false, keepAudio = true)) tmpMuxed to null
                            else tmpAudio to null
                        }
                    } else if (!opt.audioUrl.isNullOrBlank()) {
                        val (_, vErr) = downloadHlsPlaylistToFile(opt.videoUrl, opt.userAgent, tmpMain) { p ->
                            val total = (p * 0.68f).toInt()
                            updateNotif("Downloading Video ($total%)", total, done = false)
                        }
                        if (vErr != null) return null to "Video $vErr"
                        val (_, aErr) = downloadHlsPlaylistToFile(opt.audioUrl, opt.userAgent, tmpAudio) { p ->
                            val total = 68 + (p * 0.20f).toInt()
                            updateNotif("Downloading Audio ($total%)", total, done = false)
                        }
                        if (aErr != null) return null to "Audio $aErr"
                        updateNotif("Merging HD Video & Audio...", 93, done = false)
                        if (muxMp4(tmpMain, tmpAudio, tmpMuxed)) tmpMuxed to null else null to "Merge failed"
                    } else {
                        val (isFmp4, vErr) = downloadHlsPlaylistToFile(opt.videoUrl, opt.userAgent, tmpMain) { p ->
                            updateNotif("Downloading Video ($p%)", (p * 0.88f).toInt(), done = false)
                        }
                        if (vErr != null) return null to vErr
                        if (isFmp4) tmpMain to null
                        else {
                            updateNotif("Finalizing MP4 Video...", 94, done = false)
                            if (remuxSingleFile(tmpMain, tmpMuxed, keepVideo = true, keepAudio = true)) tmpMuxed to null
                            else null to "Remux failed"
                        }
                    }
                } else if (!opt.isAudio && !opt.audioUrl.isNullOrBlank()) {
                    val vErr = downloadStreamToFile(opt.videoUrl, opt.userAgent, opt.cookie, opt.referer, tmpMain) { p ->
                        val total = (p * 0.72f).toInt()
                        updateNotif("Downloading Video ($total%)", total, done = false)
                    }
                    if (vErr != null) return null to "Video $vErr"
                    val aErr = downloadStreamToFile(opt.audioUrl, opt.userAgent, opt.cookie, opt.referer, tmpAudio) { p ->
                        val total = 72 + (p * 0.16f).toInt()
                        updateNotif("Downloading Audio ($total%)", total, done = false)
                    }
                    if (aErr != null) return null to "Audio $aErr"
                    updateNotif("Merging HD Video & Audio...", 92, done = false)
                    if (muxMp4(tmpMain, tmpAudio, tmpMuxed)) tmpMuxed to null else null to "Merge failed"
                } else {
                    val dErr = downloadStreamToFile(opt.videoUrl, opt.userAgent, opt.cookie, opt.referer, tmpMain) { p ->
                        updateNotif("Downloading ${opt.label} ($p%)", p, done = false)
                    }
                    if (dErr != null) return null to dErr
                    tmpMain to null
                }
            }

            var activeOpt = initialOpt
            var ok = false
            var errMsg = "Stream error"
            try {
                var (finalFile, err) = executeOption(activeOpt)
                // Automatic mid-download HLS rescue if a non-HLS stream got 403!
                if (finalFile == null && !activeOpt.isHls) {
                    updateNotif("Switching to backup HD stream...", -1, done = false)
                    val hlsBackup = YoutubeStreamExtractor.fetchEmergencyHlsOption(videoId, activeOpt.isAudio, activeOpt.height)
                    if (hlsBackup != null) {
                        activeOpt = hlsBackup
                        val retryRes = executeOption(activeOpt)
                        finalFile = retryRes.first
                        err = retryRes.second
                    }
                }
                if (finalFile == null) {
                    errMsg = err ?: "Download failed"
                    throw IllegalStateException(errMsg)
                }

                val fileName = "${safeTitle}_${if (activeOpt.isAudio) "audio" else "${activeOpt.height}p"}.${activeOpt.ext}"
                updateNotif("Saving to Storage...", 98, done = false)
                ok = saveToDeviceStorage(appCtx, finalFile, fileName, safeTitle, cleanArtist, activeOpt.mimeType, activeOpt.isAudio)
                if (!ok) errMsg = "Storage save failed"
                else if (activeOpt.isAudio) saveCoverArtForSong(appCtx, safeTitle, videoId, thumbUrl)
            } catch (_: Throwable) {
                ok = false
            } finally {
                try { tmpMain.delete() } catch (_: Exception) {}
                try { tmpAudio.delete() } catch (_: Exception) {}
                try { tmpMuxed.delete() } catch (_: Exception) {}
            }

            if (ok) {
                val locText = if (activeOpt.isAudio) "Saved to Music/PlayTube" else "Saved to Movies/PlayTube"
                updateNotif(locText, 100, done = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "$locText (${activeOpt.label})", Toast.LENGTH_LONG).show()
                    onFinished(true, activeOpt.isAudio)
                }
            } else {
                updateNotif("Failed ($errMsg). Try another quality.", 0, done = false, failed = true)
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed ($errMsg)", Toast.LENGTH_LONG).show()
                    onFinished(false, activeOpt.isAudio)
                }
            }
        }
    }

    private fun downloadHlsPlaylistToFile(
        playlistUrl: String,
        ua: String,
        dest: File,
        onProgress: (Int) -> Unit
    ): Pair<Boolean, String?> {
        val text = YoutubeStreamExtractor.fetchText(playlistUrl, ua) ?: return false to "Playlist unreachable"
        val base = try { URL(playlistUrl) } catch (_: Exception) { return false to "Invalid HLS URL" }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var initUrl: String? = null
        val segments = mutableListOf<String>()
        for (ln in lines) {
            if (ln.startsWith("#EXT-X-MAP:")) {
                val m = Regex("URI=\"([^\"]+)\"").find(ln)
                if (m != null) initUrl = try { URL(base, m.groupValues[1]).toString() } catch (_: Exception) { m.groupValues[1] }
            } else if (!ln.startsWith("#")) {
                segments.add(try { URL(base, ln).toString() } catch (_: Exception) { ln })
            }
        }
        if (segments.isEmpty()) return false to "Empty HLS playlist"

        val allUrls = mutableListOf<String>()
        initUrl?.let { allUrls.add(it) }
        allUrls.addAll(segments)
        val total = allUrls.size
        var lastPct = -1

        FileOutputStream(dest).use { out ->
            val buf = ByteArray(32 * 1024)
            allUrls.forEachIndexed { idx, segUrl ->
                var segOk = false
                var code = 0
                for (attempt in 0..2) {
                    var conn: HttpURLConnection? = null
                    try {
                        val c = (URL(segUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 10000
                            readTimeout = 14000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", ua)
                        }
                        conn = c
                        code = c.responseCode
                        if (code in 200..299) {
                            c.inputStream.use { inp ->
                                while (true) {
                                    val r = inp.read(buf)
                                    if (r <= 0) break
                                    out.write(buf, 0, r)
                                }
                            }
                            segOk = true
                            break
                        }
                    } catch (_: Throwable) {
                    } finally {
                        conn?.disconnect()
                    }
                }
                if (!segOk) return false to "HLS HTTP $code"
                val pct = (((idx + 1) * 100) / total).coerceIn(0, 100)
                if (pct != lastPct && (pct - lastPct >= 3 || pct == 100)) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }
        val isFmp4 = initUrl != null
        return if (dest.exists() && dest.length() > 1024L) (isFmp4 to null) else (false to "Empty HLS file")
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

    // Try Chunked Range FIRST (matches YouTube mobile clients & prevents unranged-GET 403!), fallback to Direct GET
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
                if (referer.isNotBlank()) {
                    setRequestProperty("Referer", referer)
                    setRequestProperty("Origin", "https://m.youtube.com")
                }
                if (rangeHeader != null) setRequestProperty("Range", rangeHeader)
            }
        }

        var firstConn: HttpURLConnection? = null
        var lastCode = 0
        try {
            val c = openConn("bytes=0-${chunkSize - 1L}")
            firstConn = c
            lastCode = c.responseCode
            if (lastCode == 206 || lastCode == 200) {
                val cr = c.getHeaderField("Content-Range")
                val totalSize = cr?.substringAfter("/", "")?.trim()?.toLongOrNull() ?: c.contentLengthLong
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
                    if (lastCode == 206 && totalSize > 0L) {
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
                if (dest.exists() && dest.length() > 1024L) return null
            }
        } catch (_: Throwable) {
        } finally {
            firstConn?.disconnect()
        }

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

    private fun remuxSingleFile(srcFile: File, outFile: File, keepVideo: Boolean, keepAudio: Boolean): Boolean {
        var muxer: MediaMuxer? = null
        val ext = MediaExtractor()
        return try {
            ext.setDataSource(srcFile.absolutePath)
            val trackMap = HashMap<Int, Int>()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val take = (keepVideo && mime.startsWith("video/")) || (keepAudio && mime.startsWith("audio/"))
                if (take) {
                    ext.selectTrack(i)
                    trackMap[i] = muxer.addTrack(fmt)
                }
            }
            if (trackMap.isEmpty()) return false
            muxer.start()
            val buf = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sz = ext.readSampleData(buf, 0)
                if (sz < 0) break
                val srcTrack = ext.sampleTrackIndex
                val dstTrack = trackMap[srcTrack]
                if (dstTrack != null) {
                    info.offset = 0
                    info.size = sz
                    info.presentationTimeUs = ext.sampleTime.coerceAtLeast(0L)
                    var flags = 0
                    val sf = ext.sampleFlags
                    if ((sf and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    if ((sf and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    info.flags = flags
                    muxer.writeSampleData(dstTrack, buf, info)
                }
                ext.advance()
            }
            muxer.stop()
            outFile.exists() && outFile.length() > 1024L
        } catch (_: Throwable) {
            false
        } finally {
            try { muxer?.release() } catch (_: Throwable) {}
            try { ext.release() } catch (_: Throwable) {}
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
            outFile.exists() && outFile.length() > 1024L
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
                text = "Finding 403-free HD & Audio streams..."; textSize = 12f; setTextColor(p.textSecondary)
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

        fun loadStreams() {
            loadingBox.visibility = View.VISIBLE
            optionsScroll.visibility = View.GONE
            optionsCol.visibility = View.GONE
            YoutubeStreamExtractor.fetchOptions(videoId, fallbackStreamingJson, capturedWebUrls) { list ->
                if (!dialog.isShowing) return@fetchOptions
                loadingBox.visibility = View.GONE
                optionsScroll.visibility = View.VISIBLE
                optionsCol.visibility = View.VISIBLE
                optionsCol.removeAllViews()

                if (list.isEmpty()) {
                    optionsScroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    optionsCol.addView(TextView(ctx).apply {
                        text = "Could not fetch downloadable streams right now.\nTap Retry to scan again."
                        textSize = 12f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                        setPadding(dp(8), dp(8), dp(8), dp(12))
                    })
                    val retryBtn = IconPillButton(ctx, "Retry") { loadStreams() }.apply {
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        update(
                            ExtraIcons.refresh(dp(15), p.chipSelText),
                            "Retry Download Scan",
                            p.chipSelText,
                            GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
                        )
                    }
                    optionsCol.addView(retryBtn)
                    return@fetchOptions
                }

                optionsScroll.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (list.size > 5) UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(320))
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
        }
        loadStreams()

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}
