package com.example.playtube

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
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
        "https://api.piped.private.coffee"
    )

    private val invidiousServers = listOf(
        "https://inv.nadeko.net",
        "https://yewtu.be",
        "https://iv.ggtyler.dev"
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
        val regexes = listOf(
            Regex("(?:v=|/v/|/embed/|/shorts/|youtu\\.be/)([A-Za-z0-9_-]{11})")
        )
        for (r in regexes) {
            val m = r.find(trimmed)
            if (m != null) return m.groupValues[1]
        }
        return null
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
        return emptyList()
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
        val custom = getCustomServer(context)
        if (custom.isNotEmpty()) {
            tryPipedStream(custom, videoId)?.let { return it }
            tryInvidiousStream(custom, videoId)?.let { return it }
        }
        for (s in pipedServers) {
            tryPipedStream(s, videoId)?.let { return it }
        }
        for (s in invidiousServers) {
            tryInvidiousStream(s, videoId)?.let { return it }
        }
        return null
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
            val thumb = obj.optString("thumbnail", "")
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = uploader,
                    durationText = formatSeconds(dur),
                    thumbnailUrl = thumb.ifEmpty { null },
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
            val title = obj.optString("title", "Online Video")
            val author = obj.optString("uploader", "Online")
            val thumb = obj.optString("thumbnailUrl", "").ifEmpty { null }

            var bestVideo: String? = null
            var bestVideoHeight = -1
            val vStreams = obj.optJSONArray("videoStreams")
            if (vStreams != null) {
                for (i in 0 until vStreams.length()) {
                    val s = vStreams.optJSONObject(i) ?: continue
                    if (s.optBoolean("videoOnly", true)) continue
                    val url = s.optString("url", "")
                    if (url.isEmpty()) continue
                    val quality = s.optString("quality", "360p")
                    val height = quality.filter { it.isDigit() }.toIntOrNull() ?: 360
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
                    val bitrate = s.optInt("bitrate", 0)
                    val bonus = if (mime.contains("mp4", true) || mime.contains("m4a", true)) 50_000 else 0
                    if (bitrate + bonus > bestAudioBitrate) {
                        bestAudioBitrate = bitrate + bonus
                        bestAudio = url
                    }
                }
            }

            if (bestVideo == null && bestAudio == null) return null
            ResolvedStream(bestVideo, bestAudio ?: bestVideo, title, author, thumb)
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
            val thumbs = obj.optJSONArray("videoThumbnails")
            val thumb = thumbs?.optJSONObject(0)?.optString("url", "")
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = author,
                    durationText = formatSeconds(dur),
                    thumbnailUrl = thumb?.ifEmpty { null },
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
            val title = obj.optString("title", "Online Video")
            val author = obj.optString("author", "Online")
            val thumbs = obj.optJSONArray("videoThumbnails")
            val thumb = thumbs?.optJSONObject(0)?.optString("url", "")?.ifEmpty { null }

            var bestVideo: String? = null
            val formats = obj.optJSONArray("formatStreams")
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val url = f.optString("url", "")
                    if (url.isNotEmpty()) {
                        bestVideo = url
                        if (f.optString("qualityLabel", "").contains("720")) break
                    }
                }
            }

            var bestAudio: String? = null
            val adaptive = obj.optJSONArray("adaptiveFormats")
            if (adaptive != null) {
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val type = f.optString("type", "")
                    val url = f.optString("url", "")
                    if (type.startsWith("audio/") && url.isNotEmpty()) {
                        bestAudio = url
                        if (type.contains("mp4", true)) break
                    }
                }
            }

            if (bestVideo == null && bestAudio == null) return null
            ResolvedStream(bestVideo, bestAudio ?: bestVideo, title, author, thumb)
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 9000
                setRequestProperty("User-Agent", "PlayTubeAndroid/1.0")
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
