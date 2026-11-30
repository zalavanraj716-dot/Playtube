package com.example.playtube

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object YouTubeStreamResolver {

    const val VR_USER_AGENT =
        "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L) gzip"

    data class ResolvedStreams(
        val videoId: String,
        val title: String,
        val channel: String,
        val description: String,
        val viewsText: String,
        val progressiveUrl: String?,
        val hdVideoUrl: String?,
        val audioUrl: String?
    ) {
        val hasPlayableStream: Boolean
            get() = !progressiveUrl.isNullOrBlank() || (!hdVideoUrl.isNullOrBlank() && !audioUrl.isNullOrBlank()) || !audioUrl.isNullOrBlank()
    }

    fun resolve(videoId: String): ResolvedStreams? {
        val vrResult = fetchFromPlayerApi(
            videoId = videoId,
            clientName = "ANDROID_VR",
            clientVersion = "1.65.10",
            userAgent = VR_USER_AGENT,
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdk = 32
        )
        if (vrResult != null && vrResult.hasPlayableStream) {
            return vrResult
        }

        // Backup client if a specific video restricts VR
        return fetchFromPlayerApi(
            videoId = videoId,
            clientName = "IOS",
            clientVersion = "20.10.4",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            androidSdk = null
        )
    }

    private fun fetchFromPlayerApi(
        videoId: String,
        clientName: String,
        clientVersion: String,
        userAgent: String,
        deviceMake: String,
        deviceModel: String,
        osName: String,
        osVersion: String,
        androidSdk: Int?
    ): ResolvedStreams? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("X-YouTube-Client-Name", if (clientName == "ANDROID_VR") "28" else "5")
                setRequestProperty("X-YouTube-Client-Version", clientVersion)
            }

            val clientObj = JSONObject().apply {
                put("clientName", clientName)
                put("clientVersion", clientVersion)
                put("deviceMake", deviceMake)
                put("deviceModel", deviceModel)
                put("userAgent", userAgent)
                put("osName", osName)
                put("osVersion", osVersion)
                put("hl", "en")
                put("gl", "IN")
                if (androidSdk != null) {
                    put("androidSdkVersion", androidSdk)
                }
            }

            val body = JSONObject().apply {
                put("context", JSONObject().put("client", clientObj))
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
            val viewsText = formatViewCount(rawViews)

            val streamingData = json.optJSONObject("streamingData") ?: return null
            val formats = streamingData.optJSONArray("formats")
            val adaptive = streamingData.optJSONArray("adaptiveFormats")

            val progressiveUrl = pickBestProgressiveUrl(formats)
            val hdVideoUrl = pickBestVideoUrl(adaptive)
            val audioUrl = pickBestAudioUrl(adaptive)

            ResolvedStreams(
                videoId = videoId,
                title = title,
                channel = channel,
                description = description,
                viewsText = viewsText,
                progressiveUrl = progressiveUrl,
                hdVideoUrl = hdVideoUrl,
                audioUrl = audioUrl
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun pickBestProgressiveUrl(formats: JSONArray?): String? {
        if (formats == null) return null
        var bestUrl: String? = null
        var bestHeight = -1
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            val h = f.optInt("height", 0)
            if (mime.contains("video/mp4") && h > bestHeight) {
                bestHeight = h
                bestUrl = url
            } else if (bestUrl == null) {
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun pickBestVideoUrl(adaptive: JSONArray?): String? {
        if (adaptive == null) return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("video/")) continue
            val h = f.optInt("height", 0)
            if (h > 1080) continue
            val isAvc = mime.contains("avc1")
            val score = h * 10 + if (isAvc) 5 else 0
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun pickBestAudioUrl(adaptive: JSONArray?): String? {
        if (adaptive == null) return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("audio/")) continue
            val bitrate = f.optInt("bitrate", 0)
            val isM4a = mime.contains("mp4a")
            val score = (bitrate / 1000) + if (isM4a) 500 else 0
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun formatViewCount(raw: String): String {
        val v = raw.toLongOrNull() ?: return ""
        return when {
            v >= 10_000_000L -> String.format("%.1f Cr views", v / 10_000_000.0)
            v >= 100_000L -> String.format("%.1f Lakh views", v / 100_000.0)
            v >= 1_000L -> String.format("%.1fK views", v / 1_000.0)
            v > 0L -> "$v views"
            else -> ""
        }
    }
}
