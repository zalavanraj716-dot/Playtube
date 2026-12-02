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
    private val falatuKeywords = listOf(
        "#shorts", "shorts", "status", "whatsapp status", "vlog", "daily vlog",
        "news", "breaking news", "live news", "podcast", "interview", "reaction",
        "prank", "comedy", "funny", "roast", "gameplay", "free fire", "bgmi",
        "minecraft", "unboxing", "review", "tutorial", "how to", "trailer", "teaser"
    )

    private fun isFalatuVideo(title: String, durationSec: Long): Boolean {
        val t = title.lowercase()
        if (durationSec in 1L..75L) return true
        return falatuKeywords.any { t.contains(it) }
    }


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
        if (Regex("^[A-Za-z0-9_-]{11}$").matches(trimmed)) return trimmed
        val m = Regex("(?:v=|/v/|/embed/|/shorts/|youtu\\.be/)([A-Za-z0-9_-]{11})").find(trimmed)
        return m?.groupValues?.get(1)
    }

    fun fetchTrending(context: Context): List<PlayItem> {
        val ytTrending = searchInnerTube("Trending Gujarati Hindi songs 2026")
        if (ytTrending.isNotEmpty()) return ytTrending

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
        val ytResults = searchInnerTube(query)
        if (ytResults.isNotEmpty()) return ytResults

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

    private fun searchInnerTube(query: String): List<PlayItem> {
        val client = JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", "2.20260115.01.00")
            put("hl", "en")
            put("gl", "IN")
        }
        val body = JSONObject().apply {
            put("query", query)
            put("context", JSONObject().put("client", client))
        }.toString()

        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            "X-YouTube-Client-Name" to "1",
            "X-YouTube-Client-Version" to "2.20260115.01.00"
        )

        val raw = httpPost(
            "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            body,
            headers
        ) ?: return emptyList()

        return try {
            val root = JSONObject(raw)
            val list = mutableListOf<PlayItem>()
            collectVideoRenderers(root, list)
            list.distinctBy { it.id }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<PlayItem>) {
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val vr = node.optJSONObject("videoRenderer")
                    if (vr != null) parseVideoRenderer(vr)?.let { out.add(it) }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "videoRenderer") {
                        collectVideoRenderers(node.opt(k), out)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectVideoRenderers(node.opt(i), out)
                }
            }
        }
    }

    private fun parseVideoRenderer(vr: JSONObject): PlayItem? {
        val id = vr.optString("videoId", "")
        if (id.length != 11) return null

        val title = readTextField(vr.optJSONObject("title"))
        if (title.isBlank()) return null

        val author = readTextField(vr.optJSONObject("ownerText"))
            .ifBlank { readTextField(vr.optJSONObject("longBylineText")) }
            .ifBlank { "YouTube" }

        val durText = readTextField(vr.optJSONObject("lengthText"))
        val durSec = parseDurationToSeconds(durText)
        val views = readTextField(vr.optJSONObject("shortViewCountText"))
            .ifBlank { readTextField(vr.optJSONObject("viewCountText")) }
        val published = readTextField(vr.optJSONObject("publishedTimeText"))

        return PlayItem(
            id = id,
            title = title,
            subtitle = author,
            durationText = durText,
            durationSec = durSec,
            viewsText = views,
            uploadedText = published,
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            localUri = null,
            isOnline = true,
            isSong = false
        )
    }

    private fun readTextField(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "")
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        return sb.toString()
    }

    private fun parseDurationToSeconds(text: String): Long {
        if (text.isBlank() || !text.contains(":")) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            else -> 0L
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
            val uploader = obj.optString("uploaderName", "YouTube")
            val dur = obj.optLong("duration", 0L)
            val views = obj.optLong("views", -1L)
            val uploaded = obj.optString("uploadedDate", "")
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = uploader,
                    durationText = formatSeconds(dur),
                    durationSec = dur,
                    viewsText = formatViews(views),
                    uploadedText = uploaded,
                    thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                    localUri = null,
                    isOnline = true,
                    isSong = false
                )
            )
        }
        return out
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
            val author = obj.optString("author", "YouTube")
            val dur = obj.optLong("lengthSeconds", 0L)
            val views = obj.optLong("viewCount", -1L)
            val published = obj.optString("publishedText", "")
            out.add(
                PlayItem(
                    id = id,
                    title = title,
                    subtitle = author,
                    durationText = formatSeconds(dur),
                    durationSec = dur,
                    viewsText = formatViews(views),
                    uploadedText = published,
                    thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                    localUri = null,
                    isOnline = true,
                    isSong = false
                )
            )
        }
        return out
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 9000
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
                connectTimeout = 8000
                readTimeout = 10000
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
