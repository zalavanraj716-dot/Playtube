package com.example.playtube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.webkit.CookieManager
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class VideoItem(
    val id: String,
    val title: String,
    val channel: String,
    val meta: String,
    val duration: String,
    val thumbUrl: String,
    val channelThumbUrl: String = ""
)

data class SearchRow(val text: String, val isHistory: Boolean)
data class FeedPage(val items: List<VideoItem>, val continuation: String? = null, val endpoint: String = "browse")

object SearchHistoryStore {
    private const val PREF = "playtube_native_prefs"
    private const val KEY = "search_history_v1"

    fun getAll(ctx: Context): MutableList<String> {
        if (!AppPrefs.isSaveSearchHistoryEnabled(ctx)) return mutableListOf()
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) out.add(s)
            }
        } catch (_: Exception) {}
        return out
    }

    private fun saveList(ctx: Context, list: List<String>) {
        val arr = JSONArray()
        list.take(30).forEach { arr.put(it) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(ctx: Context, query: String) {
        if (!AppPrefs.isSaveSearchHistoryEnabled(ctx)) return
        val q = query.trim()
        if (q.length < 2) return
        val cur = getAll(ctx)
        cur.removeAll { it.equals(q, ignoreCase = true) }
        cur.add(0, q)
        saveList(ctx, cur)
    }

    fun save(ctx: Context, query: String) = add(ctx, query)

    fun remove(ctx: Context, query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val cur = getAll(ctx)
        if (cur.removeAll { it.equals(q, ignoreCase = true) }) {
            saveList(ctx, cur)
        }
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}

object ThumbLoader {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())

    fun getCached(url: String): Bitmap? {
        val clean = if (url.startsWith("//")) "https:$url" else url
        return if (clean.isBlank()) null else cache.get(clean)?.takeIf { !it.isRecycled }
    }

    fun load(url: String, iv: ImageView) {
        val clean = if (url.startsWith("//")) "https:$url" else url
        iv.tag = clean
        if (clean.isBlank()) {
            iv.setImageDrawable(null)
            return
        }
        cache.get(clean)?.let {
            iv.setImageBitmap(it)
            return
        }
        iv.setImageDrawable(null)
        pool.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                }
                if (conn.responseCode in 200..299) {
                    val rawBytes = conn.inputStream.use { it.readBytes() }
                    val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bOpts)
                    var smp = 1
                    while (bOpts.outWidth / smp > 720) smp *= 2
                    val dOpts = BitmapFactory.Options().apply {
                        inSampleSize = smp
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, dOpts)
                    if (bmp != null) {
                        cache.put(clean, bmp)
                        main.post { if (iv.tag == clean) iv.setImageBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }
    }
}

object NativeYouTubeApi {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private const val DESK_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun getCookie(): String = try {
        CookieManager.getInstance().getCookie("https://www.youtube.com")
            ?: CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty()
    } catch (_: Exception) { "" }

    fun fetchHome(ctx: Context, onResult: (FeedPage) -> Unit) {
        pool.execute {
            val cookie = getCookie()
            var page = fetchWebInitialData("https://www.youtube.com/", cookie)
            if (page.items.size < 5) page = postInnerTube("browse", """{"browseId":"FEwhat_to_watch"}""", cookie)
            if (page.items.size < 5) {
                val lastQ = SearchHistoryStore.getAll(ctx).firstOrNull()
                val fallbackQ = if (!lastQ.isNullOrBlank()) lastQ else "trending music gujarati hindi"
                page = postInnerTube("search", """{"query":${JSONObject.quote(fallbackQ)}}""", cookie)
            }
            main.post { onResult(page) }
        }
    }

    fun search(query: String, onResult: (FeedPage) -> Unit) {
        pool.execute {
            val page = postInnerTube("search", """{"query":${JSONObject.quote(query)}}""", getCookie())
            main.post { onResult(page) }
        }
    }

    fun fetchRelated(videoId: String, fallbackTitle: String = "", onResult: (FeedPage) -> Unit) {
        pool.execute {
            val cookie = getCookie()
            var page = postInnerTube("next", """{"videoId":${JSONObject.quote(videoId)}}""", cookie)
            var filtered = page.items.filter { it.id != videoId }
            if (filtered.size < 4 && fallbackTitle.isNotBlank()) {
                val fb = postInnerTube("search", """{"query":${JSONObject.quote(fallbackTitle)}}""", cookie)
                filtered = fb.items.filter { it.id != videoId }
                page = FeedPage(filtered, fb.continuation, "search")
            } else {
                page = FeedPage(filtered, page.continuation, "next")
            }
            main.post { onResult(page) }
        }
    }

    fun fetchNextPage(endpoint: String, token: String, onResult: (FeedPage) -> Unit) {
        pool.execute {
            val page = postInnerTube(endpoint, """{"continuation":${JSONObject.quote(token)}}""", getCookie())
            main.post { onResult(page) }
        }
    }

    fun fetchSuggestions(query: String, onResult: (List<String>) -> Unit) {
        pool.execute {
            val out = mutableListOf<String>()
            var conn: HttpURLConnection? = null
            try {
                val enc = URLEncoder.encode(query, "UTF-8")
                conn = (URL("https://suggestqueries-clients6.youtube.com/complete/search?client=firefox&ds=yt&q=$enc").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", DESK_UA)
                }
                if (conn.responseCode in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val arr = JSONArray(body).optJSONArray(1)
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i, "").trim()
                            if (s.isNotEmpty()) out.add(s)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally { conn?.disconnect() }
            main.post { onResult(out) }
        }
    }

    private fun fetchWebInitialData(urlStr: String, cookie: String): FeedPage {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", DESK_UA)
                setRequestProperty("Accept-Language", "en-IN,en;q=0.9")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            if (conn.responseCode !in 200..299) return FeedPage(emptyList(), null, "browse")
            val html = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val jsonStr = extractJsonAfter(html, "var ytInitialData = ") ?: return FeedPage(emptyList(), null, "browse")
            val obj = JSONObject(jsonStr)
            val out = mutableListOf<VideoItem>()
            collectVideos(obj, out, HashSet())
            FeedPage(out, findContinuation(obj), "browse")
        } catch (_: Exception) {
            FeedPage(emptyList(), null, "browse")
        } finally { conn?.disconnect() }
    }

    private fun extractJsonAfter(src: String, marker: String): String? {
        val idx = src.indexOf(marker)
        if (idx < 0) return null
        val start = src.indexOf('{', idx + marker.length)
        if (start < 0) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until src.length) {
            val ch = src[i]
            if (inStr) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return src.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun postInnerTube(endpoint: String, extraFields: String, cookie: String): FeedPage {
        var conn: HttpURLConnection? = null
        return try {
            val bodyJson = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20241201.00.00","hl":"en","gl":"IN"}},${extraFields.trim().removePrefix("{").removeSuffix("}")}}"""
            conn = (URL("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", DESK_UA)
                setRequestProperty("Origin", "https://www.youtube.com")
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return FeedPage(emptyList(), null, endpoint)
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val obj = JSONObject(text)
            val out = mutableListOf<VideoItem>()
            collectVideos(obj, out, HashSet())
            FeedPage(out, findContinuation(obj), endpoint)
        } catch (_: Exception) {
            FeedPage(emptyList(), null, endpoint)
        } finally { conn?.disconnect() }
    }

    private fun findContinuation(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val tok1 = node.optJSONObject("continuationItemRenderer")
                    ?.optJSONObject("continuationEndpoint")
                    ?.optJSONObject("continuationCommand")
                    ?.optString("token", "").orEmpty()
                if (tok1.isNotBlank()) return tok1
                val tok2 = node.optJSONObject("nextContinuationData")?.optString("continuation", "").orEmpty()
                if (tok2.isNotBlank()) return tok2
                val keys = node.keys()
                while (keys.hasNext()) {
                    val v = node.opt(keys.next())
                    if (v is JSONObject || v is JSONArray) {
                        val r = findContinuation(v)
                        if (!r.isNullOrBlank()) return r
                    }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                val r = findContinuation(node.opt(i))
                if (!r.isNullOrBlank()) return r
            }
        }
        return null
    }

    private fun readText(obj: JSONObject?): String {
        if (obj == null) return ""
        val s = obj.optString("simpleText", "")
        if (s.isNotEmpty()) return s
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        return sb.toString()
    }

    private fun collectVideos(node: Any?, out: MutableList<VideoItem>, seen: HashSet<String>) {
        if (out.size >= 60) return
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = node.opt(k)
                    if ((k == "videoRenderer" || k == "compactVideoRenderer" || k == "videoWithContextRenderer") && v is JSONObject) {
                        parseVideoRenderer(v, out, seen)
                    } else if (k == "lockupViewModel" && v is JSONObject) {
                        parseLockup(v, out, seen)
                    } else if (v is JSONObject || v is JSONArray) {
                        collectVideos(v, out, seen)
                    }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectVideos(node.opt(i), out, seen)
        }
    }

    private fun parseVideoRenderer(o: JSONObject, out: MutableList<VideoItem>, seen: HashSet<String>) {
        val vid = o.optString("videoId", "")
        if (vid.length != 11 || !seen.add(vid)) return
        val title = readText(o.optJSONObject("title")).ifBlank { readText(o.optJSONObject("headline")) }.trim()
        if (title.isBlank()) return
        val ch = readText(o.optJSONObject("ownerText"))
            .ifBlank { readText(o.optJSONObject("longBylineText")) }
            .ifBlank { readText(o.optJSONObject("shortBylineText")) }
            .ifBlank { "YouTube" }
        val views = readText(o.optJSONObject("shortViewCountText")).ifBlank { readText(o.optJSONObject("viewCountText")) }
        val pub = readText(o.optJSONObject("publishedTimeText"))
        val meta = listOf(ch, views, pub).filter { it.isNotBlank() }.joinToString(" • ")
        var dur = readText(o.optJSONObject("lengthText"))
        if (dur.isBlank()) {
            val ov = o.optJSONArray("thumbnailOverlays")
            if (ov != null) {
                for (i in 0 until ov.length()) {
                    val t = readText(ov.optJSONObject(i)?.optJSONObject("thumbnailOverlayTimeStatusRenderer")?.optJSONObject("text"))
                    if (t.isNotBlank()) { dur = t; break }
                }
            }
        }
        val chThumb = o.optJSONObject("channelThumbnailSupportedRenderers")
            ?.optJSONObject("channelThumbnailWithLinkRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?.optJSONObject(0)?.optString("url", "")
            ?.ifBlank {
                o.optJSONObject("channelThumbnail")?.optJSONArray("thumbnails")?.optJSONObject(0)?.optString("url", "")
            }.orEmpty()
        out.add(VideoItem(vid, title, ch, meta, dur, "https://i.ytimg.com/vi/$vid/hqdefault.jpg", chThumb))
    }

    private fun parseLockup(o: JSONObject, out: MutableList<VideoItem>, seen: HashSet<String>) {
        val vid = o.optString("contentId", "")
        if (vid.length != 11 || !seen.add(vid)) return
        val m = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel") ?: return
        val title = m.optJSONObject("title")?.optString("content", "").orEmpty().trim()
        if (title.isBlank()) return
        val parts = mutableListOf<String>()
        val rows = m.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")
        if (rows != null) {
            for (r in 0 until rows.length()) {
                val mp = rows.optJSONObject(r)?.optJSONArray("metadataParts") ?: continue
                for (j in 0 until mp.length()) {
                    val t = mp.optJSONObject(j)?.optJSONObject("text")?.optString("content", "").orEmpty().trim()
                    if (t.isNotBlank()) parts.add(t)
                }
            }
        }
        val ch = parts.firstOrNull().orEmpty().ifBlank { "YouTube" }
        val meta = parts.joinToString(" • ").ifBlank { ch }
        var dur = ""
        val ov = o.optJSONObject("contentImage")?.optJSONObject("thumbnailViewModel")?.optJSONArray("overlays")
        if (ov != null) {
            for (i in 0 until ov.length()) {
                val b = ov.optJSONObject(i)?.optJSONObject("thumbnailOverlayBadgeViewModel")?.optJSONArray("thumbnailBadges")
                    ?: ov.optJSONObject(i)?.optJSONObject("thumbnailBottomOverlayViewModel")?.optJSONArray("badges")
                if (b != null && b.length() > 0) {
                    dur = b.optJSONObject(0)?.optJSONObject("thumbnailBadgeViewModel")?.optString("text", "").orEmpty()
                    if (dur.isNotBlank()) break
                }
            }
        }
        val chThumb = m.optJSONObject("image")?.optJSONObject("decoratedAvatarViewModel")
            ?.optJSONObject("avatar")?.optJSONObject("avatarViewModel")
            ?.optJSONObject("image")?.optJSONArray("sources")
            ?.optJSONObject(0)?.optString("url", "").orEmpty()
        out.add(VideoItem(vid, title, ch, meta, dur, "https://i.ytimg.com/vi/$vid/hqdefault.jpg", chThumb))
    }
}
