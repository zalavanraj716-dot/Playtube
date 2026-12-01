package com.example.playtube

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object YouTubeStreamResolver {

    const val VR_USER_AGENT =
        "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L) gzip"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://api.piped.private.coffee",
        "https://pipedapi.adminforge.de"
    )

    data class FormatOption(
        val label: String,
        val tag: String,
        val height: Int,
        val bitrate: Int,
        val sizeBytes: Long,
        val videoUrl: String?,
        val audioUrl: String?,
        val isInstantProgressive: Boolean,
        val isAudioOnly: Boolean
    ) {
        val sizeText: String
            get() = formatBytes(sizeBytes)
    }

    data class ResolvedStreams(
        val videoId: String,
        val title: String,
        val channel: String,
        val description: String,
        val viewsText: String,
        val progressiveUrl: String?,
        val hdVideoUrl: String?,
        val audioUrl: String?,
        val videoFormats: List<FormatOption>,
        val audioFormats: List<FormatOption>,
        val userAgent: String = VR_USER_AGENT
    ) {
        val hasPlayableStream: Boolean
            get() = !progressiveUrl.isNullOrBlank() ||
                (!hdVideoUrl.isNullOrBlank() && !audioUrl.isNullOrBlank()) ||
                !audioUrl.isNullOrBlank()
    }

    fun resolve(videoId: String): ResolvedStreams? {
        // 1. Try TVHTML5_SIMPLY_EMBEDDED_PLAYER (most reliable without PO token)
        val tvResult = fetchFromPlayerApi(
            videoId = videoId,
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientId = "85",
            clientVersion = "2.0",
            userAgent = WEB_USER_AGENT,
            deviceMake = null,
            deviceModel = null,
            osName = null,
            osVersion = null,
            androidSdk = null,
            isEmbedded = true
        )
        if (tvResult != null && tvResult.hasPlayableStream) return tvResult

        // 2. Try ANDROID_VR
        val vrResult = fetchFromPlayerApi(
            videoId = videoId,
            clientName = "ANDROID_VR",
            clientId = "28",
            clientVersion = "1.65.10",
            userAgent = VR_USER_AGENT,
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdk = 32,
            isEmbedded = false
        )
        if (vrResult != null && vrResult.hasPlayableStream) return vrResult

        // 3. Try IOS
        val iosResult = fetchFromPlayerApi(
            videoId = videoId,
            clientName = "IOS",
            clientId = "5",
            clientVersion = "20.10.4",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            androidSdk = null,
            isEmbedded = false
        )
        if (iosResult != null && iosResult.hasPlayableStream) return iosResult

        // 4. Fallback to Piped public instances
        for (base in pipedInstances) {
            val piped = fetchFromPiped(base, videoId)
            if (piped != null && piped.hasPlayableStream) return piped
        }
        return null
    }

    private fun fetchFromPiped(baseUrl: String, videoId: String): ResolvedStreams? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("$baseUrl/streams/$videoId")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", WEB_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(raw)

            val title = json.optString("title").orEmpty()
            val channel = json.optString("uploader").orEmpty()
            val description = json.optString("description").orEmpty()
            val viewsText = formatViewCount(json.optLong("views", 0L).toString())

            val audioStreams = json.optJSONArray("audioStreams")
            val videoStreams = json.optJSONArray("videoStreams")

            val audioChoices = mutableListOf<FormatOption>()
            if (audioStreams != null) {
                for (i in 0 until audioStreams.length()) {
                    val a = audioStreams.optJSONObject(i) ?: continue
                    val aUrl = a.optString("url")
                    if (aUrl.isBlank()) continue
                    val bitrate = a.optInt("bitrate", 128000)
                    val kbps = (bitrate / 1000).coerceAtLeast(64)
                    audioChoices.add(
                        FormatOption(
                            label = "Audio (${kbps}kbps)",
                            tag = "Instant",
                            height = 0,
                            bitrate = bitrate,
                            sizeBytes = a.optLong("contentLength", 0L),
                            videoUrl = null,
                            audioUrl = aUrl,
                            isInstantProgressive = true,
                            isAudioOnly = true
                        )
                    )
                }
            }
            val bestAudio = audioChoices.maxByOrNull { it.bitrate }
            val bestAudioUrl = bestAudio?.audioUrl

            var progressiveUrl: String? = null
            var bestProgHeight = -1
            val videoChoices = mutableListOf<FormatOption>()

            if (videoStreams != null) {
                for (i in 0 until videoStreams.length()) {
                    val v = videoStreams.optJSONObject(i) ?: continue
                    val vUrl = v.optString("url")
                    if (vUrl.isBlank()) continue
                    val h = v.optInt("height", 0)
                    val videoOnly = v.optBoolean("videoOnly", true)
                    val bitrate = v.optInt("bitrate", 0)
                    if (!videoOnly) {
                        if (h > bestProgHeight) {
                            bestProgHeight = h
                            progressiveUrl = vUrl
                        }
                        videoChoices.add(
                            FormatOption(
                                label = "${if (h > 0) h else 360}p MP4",
                                tag = "Instant",
                                height = if (h > 0) h else 360,
                                bitrate = bitrate,
                                sizeBytes = v.optLong("contentLength", 0L),
                                videoUrl = vUrl,
                                audioUrl = null,
                                isInstantProgressive = true,
                                isAudioOnly = false
                            )
                        )
                    } else if (!bestAudioUrl.isNullOrBlank() && h in 144..1080) {
                        videoChoices.add(
                            FormatOption(
                                label = "${h}p HD",
                                tag = "HD Mux",
                                height = h,
                                bitrate = bitrate,
                                sizeBytes = v.optLong("contentLength", 0L) + (bestAudio?.sizeBytes ?: 0L),
                                videoUrl = vUrl,
                                audioUrl = bestAudioUrl,
                                isInstantProgressive = false,
                                isAudioOnly = false
                            )
                        )
                    }
                }
            }

            val sortedVideos = videoChoices.sortedByDescending { it.height }.distinctBy { it.height }
            ResolvedStreams(
                videoId = videoId,
                title = title,
                channel = channel,
                description = description,
                viewsText = viewsText,
                progressiveUrl = progressiveUrl,
                hdVideoUrl = sortedVideos.firstOrNull { !it.isInstantProgressive }?.videoUrl,
                audioUrl = bestAudioUrl,
                videoFormats = sortedVideos,
                audioFormats = audioChoices.sortedByDescending { it.bitrate }.distinctBy { it.label },
                userAgent = WEB_USER_AGENT
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromPlayerApi(
        videoId: String,
        clientName: String,
        clientId: String,
        clientVersion: String,
        userAgent: String,
        deviceMake: String?,
        deviceModel: String?,
        osName: String?,
        osVersion: String?,
        androidSdk: Int?,
        isEmbedded: Boolean
    ): ResolvedStreams? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("X-YouTube-Client-Name", clientId)
                setRequestProperty("X-YouTube-Client-Version", clientVersion)
            }

            val clientObj = JSONObject().apply {
                put("clientName", clientName)
                put("clientVersion", clientVersion)
                put("userAgent", userAgent)
                put("hl", "en")
                put("gl", "IN")
                if (deviceMake != null) put("deviceMake", deviceMake)
                if (deviceModel != null) put("deviceModel", deviceModel)
                if (osName != null) put("osName", osName)
                if (osVersion != null) put("osVersion", osVersion)
                if (androidSdk != null) put("androidSdkVersion", androidSdk)
            }

            val contextObj = JSONObject().put("client", clientObj)
            if (isEmbedded) {
                contextObj.put(
                    "thirdParty",
                    JSONObject().put("embedUrl", "https://www.youtube.com/")
                )
            }

            val body = JSONObject().apply {
                put("context", contextObj)
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            if (conn.responseCode !in 200..299) return null
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(raw)

            val status = json.optJSONObject("playabilityStatus")?.optString("status") ?: ""
            if (status != "OK") return null

            val details = json.optJSONObject("videoDetails")
            val title = details?.optString("title").orEmpty()
            val channel = details?.optString("author").orEmpty()
            val description = details?.optString("shortDescription").orEmpty()
            val rawViews = details?.optString("viewCount").orEmpty()
            val lengthSec = details?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
            val viewsText = formatViewCount(rawViews)

            val streamingData = json.optJSONObject("streamingData") ?: return null
            val formats = streamingData.optJSONArray("formats")
            val adaptive = streamingData.optJSONArray("adaptiveFormats")

            val audioChoices = extractAudioFormats(adaptive, lengthSec)
            val bestAudio = audioChoices.firstOrNull()
            val audioUrl = bestAudio?.audioUrl
            val audioSize = bestAudio?.sizeBytes ?: 0L

            val progPair = pickBestProgressive(formats, lengthSec)
            val progressiveUrl = progPair?.first
            val progHeight = progPair?.second ?: 0
            val progSize = progPair?.third ?: 0L

            val adaptiveVideos = extractAdaptiveVideoFormats(adaptive, lengthSec, audioUrl, audioSize)
            val hdVideoUrl = adaptiveVideos.firstOrNull()?.videoUrl

            val allVideoFormats = mutableListOf<FormatOption>()
            if (!progressiveUrl.isNullOrBlank()) {
                val h = if (progHeight > 0) progHeight else 360
                allVideoFormats.add(
                    FormatOption(
                        label = "${h}p MP4",
                        tag = "Instant",
                        height = h,
                        bitrate = 0,
                        sizeBytes = progSize,
                        videoUrl = progressiveUrl,
                        audioUrl = null,
                        isInstantProgressive = true,
                        isAudioOnly = false
                    )
                )
            }
            for (v in adaptiveVideos) {
                if (v.height > progHeight || progressiveUrl.isNullOrBlank()) {
                    allVideoFormats.add(v)
                }
            }

            ResolvedStreams(
                videoId = videoId,
                title = title,
                channel = channel,
                description = description,
                viewsText = viewsText,
                progressiveUrl = progressiveUrl,
                hdVideoUrl = hdVideoUrl,
                audioUrl = audioUrl,
                videoFormats = allVideoFormats.sortedByDescending { it.height },
                audioFormats = audioChoices,
                userAgent = userAgent
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun pickBestProgressive(formats: JSONArray?, lengthSec: Long): Triple<String, Int, Long>? {
        if (formats == null) return null
        var bestUrl: String? = null
        var bestHeight = -1
        var bestSize = 0L
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            val h = f.optInt("height", 0)
            val size = estimateBytes(f, lengthSec)
            if (mime.contains("video/mp4") && h > bestHeight) {
                bestHeight = h
                bestUrl = url
                bestSize = size
            } else if (bestUrl == null) {
                bestHeight = h
                bestUrl = url
                bestSize = size
            }
        }
        return if (bestUrl != null) Triple(bestUrl, bestHeight, bestSize) else null
    }

    private fun extractAdaptiveVideoFormats(
        adaptive: JSONArray?,
        lengthSec: Long,
        bestAudioUrl: String?,
        bestAudioSize: Long
    ): List<FormatOption> {
        if (adaptive == null || bestAudioUrl.isNullOrBlank()) return emptyList()
        val byHeight = mutableMapOf<Int, FormatOption>()
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("video/mp4") || !mime.contains("avc1")) continue
            val h = f.optInt("height", 0)
            if (h !in 144..1080) continue
            val bitrate = f.optInt("bitrate", 0)
            val existing = byHeight[h]
            if (existing == null || bitrate > existing.bitrate) {
                val qualityTag = when {
                    h >= 1080 -> "1080p Full HD"
                    h >= 720 -> "720p HD"
                    else -> "${h}p MP4"
                }
                val totalBytes = estimateBytes(f, lengthSec) + bestAudioSize
                byHeight[h] = FormatOption(
                    label = qualityTag,
                    tag = "HD Mux",
                    height = h,
                    bitrate = bitrate,
                    sizeBytes = totalBytes,
                    videoUrl = url,
                    audioUrl = bestAudioUrl,
                    isInstantProgressive = false,
                    isAudioOnly = false
                )
            }
        }
        return byHeight.values.sortedByDescending { it.height }
    }

    private fun extractAudioFormats(adaptive: JSONArray?, lengthSec: Long): List<FormatOption> {
        if (adaptive == null) return emptyList()
        val list = mutableListOf<FormatOption>()
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("audio/mp4") || !mime.contains("mp4a")) continue
            val bitrate = f.optInt("bitrate", 0)
            val kbps = (bitrate / 1000).coerceAtLeast(64)
            list.add(
                FormatOption(
                    label = "Audio M4A (${kbps}kbps)",
                    tag = "Instant",
                    height = 0,
                    bitrate = bitrate,
                    sizeBytes = estimateBytes(f, lengthSec),
                    videoUrl = null,
                    audioUrl = url,
                    isInstantProgressive = true,
                    isAudioOnly = true
                )
            )
        }
        return list.sortedByDescending { it.bitrate }.distinctBy { it.label }
    }

    private fun estimateBytes(f: JSONObject, lengthSec: Long): Long {
        val cl = f.optString("contentLength").toLongOrNull() ?: 0L
        if (cl > 0L) return cl
        val bitrate = f.optLong("bitrate", 0L)
        return if (bitrate > 0L && lengthSec > 0L) (bitrate * lengthSec) / 8L else 0L
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    private fun formatViewCount(raw: String): String {
        val v = raw.toLongOrNull() ?: return ""
        return when {
            v >= 10_000_000L -> String.format(Locale.US, "%.1f Cr views", v / 10_000_000.0)
            v >= 100_000L -> String.format(Locale.US, "%.1f Lakh views", v / 100_000.0)
            v >= 1_000L -> String.format(Locale.US, "%.1fK views", v / 1_000.0)
            v > 0L -> "$v views"
            else -> ""
        }
    }
}
