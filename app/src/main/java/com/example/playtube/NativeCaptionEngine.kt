package com.example.playtube

import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

data class CaptionCue(val startMs: Long, val endMs: Long, val text: String)
data class LoadedCaptions(val videoId: String, val langLabel: String, val cues: List<CaptionCue>)

object NativeCaptionEngine {
    private val cache = LruCache<String, LoadedCaptions>(18)
    private val exec = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class CcClient(val name: String, val ver: String, val id: String, val ua: String)
    private val clients = listOf(
        CcClient("ANDROID_VR", "1.60.19", "28", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L) gzip"),
        CcClient("IOS", "19.45.4", "5", "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)"),
        CcClient("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
    )

    fun getCached(videoId: String): LoadedCaptions? = if (videoId.length == 11) cache.get(videoId) else null

    fun cueAt(videoId: String, posMs: Long): String {
        val loaded = getCached(videoId) ?: return ""
        val cues = loaded.cues
        if (cues.isEmpty()) return ""
        val out = StringBuilder()
        var count = 0
        for (i in cues.indices) {
            val c = cues[i]
            if (posMs >= c.startMs && posMs <= c.endMs) {
                if (count > 0) out.append('\n')
                out.append(c.text)
                count++
                if (count >= 2) break
            } else if (c.startMs > posMs + 600L) break
        }
        return out.toString().trim()
    }

    fun fetchAsync(videoId: String, onDone: (LoadedCaptions?) -> Unit) {
        if (videoId.length != 11) { mainHandler.post { onDone(null) }; return }
        cache.get(videoId)?.let { mainHandler.post { onDone(it) }; return }
        exec.execute {
            val res = fetchBlocking(videoId)
            if (res != null && res.cues.isNotEmpty()) cache.put(videoId, res)
            mainHandler.post { onDone(res) }
        }
    }

    private fun fetchBlocking(videoId: String): LoadedCaptions? {
        for (cl in clients) {
            val tracks = fetchTrackList(videoId, cl)
            if (tracks.isEmpty()) continue
            val chosen = tracks.firstOrNull { it.lang.startsWith("en", true) && !it.isAsr }
                ?: tracks.firstOrNull { it.lang.startsWith("gu", true) || it.lang.startsWith("hi", true) }
                ?: tracks.firstOrNull { it.lang.startsWith("en", true) }
                ?: tracks.first()
            val cues = downloadAndParseCues(chosen.baseUrl, cl.ua)
            if (cues.isNotEmpty()) return LoadedCaptions(videoId, chosen.label, cues)
        }
        return null
    }

    private data class TrackInfo(val lang: String, val label: String, val baseUrl: String, val isAsr: Boolean)

    private fun fetchTrackList(videoId: String, cl: CcClient): List<TrackInfo> {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 3500; readTimeout = 4500; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", cl.ua)
                setRequestProperty("X-YouTube-Client-Name", cl.id)
                setRequestProperty("X-YouTube-Client-Version", cl.ver)
            }
            conn = c
            val clientObj = JSONObject().apply {
                put("clientName", cl.name); put("clientVersion", cl.ver); put("hl", "en"); put("gl", "IN")
                if (cl.name.contains("EMBEDDED")) put("clientScreen", "EMBED")
            }
            val body = JSONObject().apply {
                put("videoId", videoId); put("context", JSONObject().put("client", clientObj))
                put("contentCheckOk", true); put("racyCheckOk", true)
            }
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) return emptyList()
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val arr = root.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks") ?: return emptyList()
            val out = mutableListOf<TrackInfo>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val baseUrl = o.optString("baseUrl")
                if (!baseUrl.startsWith("http")) continue
                val lang = o.optString("languageCode", "en")
                val vss = o.optString("vssId", "")
                val nameObj = o.optJSONObject("name")
                val rawLbl = nameObj?.optString("simpleText")?.takeIf { it.isNotBlank() }
                    ?: nameObj?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")?.takeIf { it.isNotBlank() }
                    ?: lang.uppercase(Locale.US)
                val cleanLbl = rawLbl.replace(" (auto-generated)", " Auto", true)
                out.add(TrackInfo(lang, cleanLbl, baseUrl, vss.contains("asr", true) || rawLbl.contains("auto", true)))
            }
            out
        } catch (_: Throwable) { emptyList() } finally { conn?.disconnect() }
    }

    private fun downloadAndParseCues(baseUrl: String, ua: String): List<CaptionCue> {
        val jsonBody = httpGet(baseUrl + (if (baseUrl.contains("?")) "&" else "?") + "fmt=json3", ua)
        if (jsonBody.startsWith("{")) {
            val parsed = parseJson3(jsonBody)
            if (parsed.isNotEmpty()) return parsed
        }
        val xmlBody = httpGet(baseUrl, ua)
        if (xmlBody.contains("<")) {
            val parsed = parseXml(xmlBody)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun httpGet(urlStr: String, ua: String): String {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500; readTimeout = 4500; instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
            }
            conn = c
            if (c.responseCode !in 200..299) "" else c.inputStream.bufferedReader().use { it.readText() }.trim()
        } catch (_: Throwable) { "" } finally { conn?.disconnect() }
    }

    private fun parseJson3(raw: String): List<CaptionCue> {
        return try {
            val evs = JSONObject(raw).optJSONArray("events") ?: return emptyList()
            val out = ArrayList<CaptionCue>(evs.length())
            for (i in 0 until evs.length()) {
                val ev = evs.optJSONObject(i) ?: continue
                val segs = ev.optJSONArray("segs") ?: continue
                val sb = StringBuilder()
                for (j in 0 until segs.length()) sb.append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
                val txt = cleanText(sb.toString())
                if (txt.isBlank()) continue
                val st = ev.optLong("tStartMs", 0L)
                val dur = ev.optLong("dDurationMs", 2800L).coerceAtLeast(900L)
                out.add(CaptionCue(st, st + dur, txt))
            }
            out.sortBy { it.startMs }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private val xmlTextRe = Regex("<text\\s+[^>]*start=\"([0-9.]+)\"[^>]*?(?:dur=\"([0-9.]+)\")?[^>]*>([\\s\\S]*?)</text>", RegexOption.IGNORE_CASE)
    private val xmlPRe = Regex("<p\\s+[^>]*t=\"(\\d+)\"[^>]*?(?:d=\"(\\d+)\")?[^>]*>([\\s\\S]*?)</p>", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("<[^>]+>")

    private fun parseXml(raw: String): List<CaptionCue> {
        val out = ArrayList<CaptionCue>()
        for (m in xmlTextRe.findAll(raw)) {
            val st = ((m.groupValues[1].toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
            val dur = ((m.groupValues[2].toDoubleOrNull() ?: 2.8) * 1000.0).toLong().coerceAtLeast(900L)
            val txt = cleanText(m.groupValues[3])
            if (txt.isNotBlank()) out.add(CaptionCue(st, st + dur, txt))
        }
        if (out.isEmpty()) {
            for (m in xmlPRe.findAll(raw)) {
                val st = m.groupValues[1].toLongOrNull() ?: 0L
                val dur = (m.groupValues[2].toLongOrNull() ?: 2800L).coerceAtLeast(900L)
                val txt = cleanText(m.groupValues[3])
                if (txt.isNotBlank()) out.add(CaptionCue(st, st + dur, txt))
            }
        }
        out.sortBy { it.startMs }
        return out
    }

    private fun cleanText(s: String): String = tagRe.replace(s, "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&#x27;", "'")
        .replace("\u200B", "").replace(Regex("\\s+"), " ").trim()
}
