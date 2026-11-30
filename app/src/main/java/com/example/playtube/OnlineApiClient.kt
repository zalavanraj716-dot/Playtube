package com.example.playtube

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

object OnlineApiClient {

    private const val PREFS = "playtube_prefs"
    private const val KEY_CUSTOM_SERVER = "custom_server"

    private val pipedServers = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz"
    )

    private val invidiousServers = listOf(
        "https://inv.nadeko.net",
        "https://yewtu.be",
        "https://iv.ggtyler.dev",
        "https://invidious.nerdvpn.de"
    )

    fun getCustomServer(context: Context): String {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_SERVER, "") ?: ""
    }

    fun setCustomServer(context: Context, url: String) {
        val clean = url.trim().trimEnd('/')
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_CUSTOM_SERVER, clean).apply()
    }

    fun extractVideoId(input: String): String? {
        val trimmed = input.trim()
        val m = Regex("(?:v=|/v/|/embed/|/shorts/|youtu\\.be/)([A-Za-z0-9_-]{11})").find(trimmed)
        return m?.groupValues?.get(1)
    }

    fun fetchTrending(context: Context): List<PlayItem> {
        val custom = getCustomServer(context)
        if (custom.isNotEmpty()) {
            tryPipedTrending(custom)?.let { if (it.isNotEmpty()) return it }
            tryInvidiousTrending(custom)?.let { if (it.isNotEmpty()) return it }
        }
        for (s in pipedServers) {
            tryPipedTrending(s)?.let { if (it.isNotEmpty()) return it }
        }
        for (s in invidiousServers) {
            tryInvidiousTrending(s)?.let { if (it.isNotEmpty()) return it }
        }
        return search(context, "Gujarati song")
    }

    fun search(context: Context, query: String): List<PlayItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val custom = getCustomServer(context)
        if (custom.isNotEmpty()) {
            tryPipedSearch(custom, encoded)?.let { if (it.isNotEmpty()) return it }
            tryInvidiousSearch(custom, encoded)?.let { if (it.isNotEmpty()) return it }
        }
        for (s in pipedServers) {
            tryPipedSearch(s, encoded)?.let { if (it.isNotEmpty()) return it }
        }
        for (s in invidiousServers) {
            tryInvidiousSearch(s, encoded)?.let { if (it.isNotEmpty()) return it }
        }
        return emptyList()
    }

    fun resolveStream(context: Context, videoId: String): ResolvedStream? {
        val candidates = mutableListOf<StreamCandidate>()
        var title = ""
        var author = ""
        val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        for (mode in listOf("ANDROID_VR", "ANDROID_CREATOR", "IOS")) {
            val res = tryInnerTubePlayer(videoId, mode)
            if (res != null) {
                if (title.isBlank() && res.title.isNotBlank()) title = res.title
                if (author.isBlank() && res.author.isNotBlank()) author = res.author
                candidates.addAll(res.candidates)
            }
        }

        val custom = getCustomServer(context)
        if (custom.isNotEmpty()) {
            tryPipedStream(custom, videoId)?.let {
                if (title.isBlank()) title = it.title
                if (author.isBlank()) author = it.author
                candidates.addAll(it.candidates)
            }
            tryInvidiousStream(custom, videoId)?.let {
                if (title.isBlank()) title = it.title
                if (author.isBlank()) author = it.author
                candidates.addAll(it.candidates)
            }
        }

        if (candidates.isEmpty()) {
            for (s in pipedServers) {
                val res = tryPipedStream(s, videoId)
                if (res != null) {
                    if (title.isBlank()) title = res.title
                    if (author.isBlank()) author = res.author
                    candidates.addAll(res.candidates)
                    break
                }
            }
        }

        // Guaranteed proxy fallback URLs (bypass 403 IP/poToken blocks)
        for (s in invidiousServers.take(2)) {
            val proxyUrl = "$s/latest_version?id=$videoId&itag=18&local=true"
            candidates.add(StreamCandidate(proxyUrl, proxyUrl, "Proxy-$s"))
        }

        val unique = candidates.distinctBy { it.videoUrl }
        if (unique.isEmpty()) return null

        return ResolvedStream(
            candidates = unique,
            title = title.ifBlank { "Online Video" },
            author = author.ifBlank { "Online" },
            thumbnailUrl = thumb
        )
    }

    private fun tryInnerTubePlayer(videoId: String, mode: String): ResolvedStream? {
        val clientJson = JSONObject().apply {
            put("hl", "en")
            put("gl", "IN")
            when (mode) {
                "ANDROID_VR" -> {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.61.48")
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "12L")
                    put("androidSdkVersion", 32)
                }
                "ANDROID_CREATOR" -> {
                    put("clientName", "ANDROID_CREATOR")
                    put("clientVersion", "23.47.101")
                    put("osName", "Android")
                    put("osVersion", "14")
                    put("androidSdkVersion", 34)
                }
                else -> {
                    put("clientName", "IOS")
                    put("clientVersion", "20.10.4")
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.3.2.22D82")
                }
            }
        }

        val body = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", JSONObject().put("client", clientJson))
        }.toString()

        val headers = when (mode) {
            "ANDROID_VR" -> mapOf(
                "User-Agent" to "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; Quest 3 Build/SQ3A.220605.009.A1) gzip",
                "X-YouTube-Client-Name" to "28",
                "X-YouTube-Client-Version" to "1.61.48"
            )
            "ANDROID_CREATOR" -> mapOf(
                "User-Agent" to "com.google.android.apps.youtube.creator/23.47.101 (Linux; U; Android 14) gzip",
                "X-YouTube-Client-Name" to "14",
                "X-YouTube-Client-Version" to "23.47.101"
            )
            else -> mapOf(
                "User-Agent" to "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                "X-YouTube-Client-Name" to "5",
                "X-YouTube-Client-Version" to "20.10.4"
            )
        }

        val raw = httpPost(
            "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
            body,
            headers
        ) ?: return null

        return try {
            val root = JSONObject(raw)
            val streaming = root.optJSONObject("streamingData") ?: return null
            val details = root.optJSONObject("videoDetails")
            val title = details?.optString("title", "") ?: ""
            val author = details?.optString("author", "") ?: ""
            val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

            val hlsUrl = streaming.optString("hlsManifestUrl", "").ifEmpty { null }

            var bestMuxed: String? = null
            var bestMuxedHeight = -1
            val formats = streaming.optJSONArray("formats")
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val u = f.optString("url", "")
                    if (u.isEmpty()) continue
                    val h = f.optInt("height", 360)
                    if (h <= 720 && h > bestMuxedHeight) {
                        bestMuxedHeight = h
                        bestMuxed = u
                    } else if (bestMuxed == null) {
                        bestMuxed = u
                    }
                }
            }

            var bestAudio: String? = null
            var bestAudioBitrate = -1
            val adaptive = streaming.optJSONArray("adaptiveFormats")
            if (adaptive != null) {
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val u = f.optString("url", "")
                    if (u.isEmpty()) continue
                    val mime = f.optString("mimeType", "")
                    if (mime.startsWith("audio/", true)) {
                        val br = f.optInt("bitrate", 0)
                        val bonus = if (mime.contains("mp4", true)) 50_000 else 0
                        if (br + bonus > bestAudioBitrate) {
                            bestAudioBitrate = br + bonus
                            bestAudio = u
                        }
                    }
                }
            }

            val list = mutableListOf<StreamCandidate>()
            if (hlsUrl != null) {
                list.add(StreamCandidate(hlsUrl, bestAudio ?: hlsUrl, "$mode-HLS"))
            }
            if (bestMuxed != null) {
                list.add(StreamCandidate(bestMuxed, bestAudio ?: bestMuxed, "$mode-MP4"))
            }
            if (list.isEmpty()) return null
            ResolvedStream(list, title, author, thumb)
        } catch (_: Exception) {
            null
        }
    }

    private fun tryPipedTrending(base: String): List<PlayItem>? {
        val raw = httpGet("$base/trending?region=IN") ?: return null
        return try {
            parsePipedArray(JSONArray(raw))
        } catch (_: Exception) {
            null
        }
    }

    private fun tryPipedSearch(base: String, encoded: String): List<PlayItem>? {
        val raw = httpGet("$base/search?q=$encoded&filter=all") ?: return null
        return try {
            val arr = JSONObject(raw).optJSONArray("items") ?: return null
            parsePipedArray(arr)
        } catch (_: Exception) {
            null
        }
    }

    private fun parsePipedArray(arr: JSONArray): List<PlayItem> {
        val out = mutableListOf<PlayItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val type = obj.optString("type", "stream")
            if (type != "stream" && type.isNotEmpty()) continue
            val urlPath = obj.optString("url", "")
            val id = extractVideoId(urlPath) ?: urlPath.substringAfter("v=", "")
            if (id.length != 11) continue
            val title = obj.optString("title", "Untitled")
            val uploader = obj.optString("uploaderName", "Online")
            val dur = obj.optLong("duration", 0L)
            val views = obj.optLong("views", -1L)
            val uploaded = obj.optString("uploadedDate", "")
            val thumb = obj.optString("thumbnail", "").ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = uploader,
                    durationText = formatSeconds(dur),
                    durationSec = dur,
                    viewsText = formatViews(views),
                    uploadedText = uploaded,
                    thumbnailUrl = thumb,
                    localUri = null,
                    isOnline = true,
                    isSong = false
                )
            )
        }
        return out
    }

    private fun tryPipedStream(base: String, videoId: String): ResolvedStream? {
        val raw = httpGet("$base/streams/$videoId") ?: return null
        return try {
            val obj = JSONObject(raw)
            val title = obj.optString("title", "")
            val author = obj.optString("uploader", "")
            val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            val hls = obj.optString("hls", "").ifEmpty { null }

            var bestVideo: String? = null
            var bestVideoHeight = -1
            val vStreams = obj.optJSONArray("videoStreams")
            if (vStreams != null) {
                for (i in 0 until vStreams.length()) {
                    val s = vStreams.optJSONObject(i) ?: continue
                    if (s.optBoolean("videoOnly", true)) continue
                    val url = s.optString("url", "")
                    if (url.isEmpty()) continue
                    val height = s.optString("quality", "360p").filter { it.isDigit() }.toIntOrNull() ?: 360
                    if (height <= 720 && height > bestVideoHeight) {
                        bestVideoHeight = height
                        bestVideo = url
                    } else if (bestVideo == null) {
                        bestVideo = url
                    }
                }
            }

            var bestAudio: String? = null
            var bestAudioBitrate = -1
            val aStreams = obj.optJSONArray("audioStreams")
            if (aStreams != null) {
                for (i in 0 until aStreams.length()) {
                    val s = aStreams.optJSONObject(i) ?: continue
                    val url = s.optString("url", "")
                    if (url.isEmpty()) continue
                    val mime = s.optString("mimeType", "")
                    val br = s.optInt("bitrate", 0)
                    val bonus = if (mime.contains("mp4", true) || mime.contains("m4a", true)) 50_000 else 0
                    if (br + bonus > bestAudioBitrate) {
                        bestAudioBitrate = br + bonus
                        bestAudio = url
                    }
                }
            }

            val list = mutableListOf<StreamCandidate>()
            if (bestVideo != null) list.add(StreamCandidate(bestVideo, bestAudio ?: bestVideo, "Piped-MP4"))
            if (hls != null) list.add(StreamCandidate(hls, bestAudio ?: hls, "Piped-HLS"))
            if (list.isEmpty()) return null
            ResolvedStream(list, title, author, thumb)
        } catch (_: Exception) {
            null
        }
    }

    private fun tryInvidiousTrending(base: String): List<PlayItem>? {
        val raw = httpGet("$base/api/v1/trending?region=IN") ?: return null
        return try {
            parseInvidiousArray(JSONArray(raw))
        } catch (_: Exception) {
            null
        }
    }

    private fun tryInvidiousSearch(base: String, encoded: String): List<PlayItem>? {
        val raw = httpGet("$base/api/v1/search?q=$encoded&type=video") ?: return null
        return try {
            parseInvidiousArray(JSONArray(raw))
        } catch (_: Exception) {
            null
        }
    }

    private fun parseInvidiousArray(arr: JSONArray): List<PlayItem> {
        val out = mutableListOf<PlayItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val type = obj.optString("type", "video")
            if (type != "video" && type.isNotEmpty()) continue
            val id = obj.optString("videoId", "")
            if (id.length != 11) continue
            val title = obj.optString("title", "Untitled")
            val author = obj.optString("author", "Online")
            val dur = obj.optLong("lengthSeconds", 0L)
            val views = obj.optLong("viewCount", -1L)
            val published = obj.optString("publishedText", "")
            val thumbs = obj.optJSONArray("videoThumbnails")
            val thumb = thumbs?.optJSONObject(0)?.optString("url", "")
                ?.ifEmpty { null } ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = author,
                    durationText = formatSeconds(dur),
                    durationSec = dur,
                    viewsText = formatViews(views),
                    uploadedText = published,
                    thumbnailUrl = thumb,
                    localUri = null,
                    isOnline = true,
                    isSong = false
                )
            )
        }
        return out
    }

    private fun tryInvidiousStream(base: String, videoId: String): ResolvedStream? {
        val raw = httpGet("$base/api/v1/videos/$videoId") ?: return null
        return try {
            val obj = JSONObject(raw)
            val title = obj.optString("title", "")
            val author = obj.optString("author", "")
            val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            val proxy = "$base/latest_version?id=$videoId&itag=18&local=true"
            ResolvedStream(listOf(StreamCandidate(proxy, proxy, "Invidious")), title, author, thumb)
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpPost(urlStr: String, jsonBody: String, headers: Map<String, String>): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 7000
                readTimeout = 9000
                setRequestProperty("Content-Type", "application/json")
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(jsonBody) }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun formatViews(views: Long): String {
        if (views <= 0L) return ""
        return when {
            views >= 10_000_000L -> String.format(Locale.getDefault(), "%.1f Cr views", views / 10_000_000.0)
            views >= 100_000L -> String.format(Locale.getDefault(), "%.1f Lakh views", views / 100_000.0)
            views >= 1_000L -> String.format(Locale.getDefault(), "%.1fK views", views / 1_000.0)
            else -> "$views views"
        }
    }

    fun formatSeconds(sec: Long): String {
        if (sec <= 0L) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.getDefault(), "%d:%02d", m, s)
        }
    }
}
