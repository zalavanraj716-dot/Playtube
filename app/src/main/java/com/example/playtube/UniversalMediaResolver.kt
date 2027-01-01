package com.example.playtube

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object UniversalMediaResolver {
    const val PREFIX_VIDEO = "PT_DIRECT_VIDEO:"
    const val PREFIX_AUDIO_M4A = "PT_DIRECT_AUDIO_M4A:"
    const val PREFIX_AUDIO_MP3 = "PT_DIRECT_AUDIO_MP3:"
    const val PREFIX_FILE = "PT_DIRECT_FILE:"

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun isDirectOption(selector: String): Boolean =
        selector.startsWith(PREFIX_VIDEO) ||
            selector.startsWith(PREFIX_AUDIO_M4A) ||
            selector.startsWith(PREFIX_AUDIO_MP3) ||
            selector.startsWith(PREFIX_FILE)

    fun isInstagramUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.contains("instagram.com/") || u.contains("instagr.am/") || u.contains("ig.me/") || u.contains("ddinstagram.com/")
    }

    private fun unescapeUrl(raw: String): String {
        return raw
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()
    }

    private fun htmlDecode(raw: String): String {
        return raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun webCookiesFor(url: String): String {
        return try {
            CookieManager.getInstance().getCookie(url).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun openFollowingRedirects(
        startUrl: String,
        userAgent: String = MOBILE_UA,
        extraHeaders: Map<String, String> = emptyMap(),
        connectMs: Int = 6500,
        readMs: Int = 8000
    ): Pair<HttpURLConnection, String> {
        var cur = startUrl
        for (hop in 0 until 8) {
            val c = (URL(cur).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectMs
                readTimeout = readMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                val ck = webCookiesFor(cur)
                if (ck.isNotBlank()) setRequestProperty("Cookie", ck)
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Empty redirect")
                cur = URL(URL(cur), loc).toString()
                continue
            }
            return c to cur
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun readLimitedText(c: HttpURLConnection, maxBytes: Int = 550 * 1024): String {
        val buf = ByteArray(16 * 1024)
        val baos = ByteArrayOutputStream()
        c.inputStream.use { inp ->
            var total = 0
            while (total < maxBytes) {
                val r = inp.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (r <= 0) break
                baos.write(buf, 0, r)
                total += r
            }
        }
        return baos.toString("UTF-8")
    }

    private fun extractMeta(html: String, key: String): String {
        val k = Regex.escape(key)
        val p1 = Regex("<meta[^>]+(?:property|name)=[\"']$k[\"'][^>]+content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        p1.find(html)?.groupValues?.get(1)?.let { return htmlDecode(it) }
        val p2 = Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']$k[\"']", RegexOption.IGNORE_CASE)
        p2.find(html)?.groupValues?.get(1)?.let { return htmlDecode(it) }
        return ""
    }

    private fun extractHtmlTitle(html: String): String {
        val og = extractMeta(html, "og:title")
        if (og.isNotBlank()) return og
        val tw = extractMeta(html, "twitter:title")
        if (tw.isNotBlank()) return tw
        val m = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
        return m?.groupValues?.get(1)?.let { htmlDecode(it) }.orEmpty()
    }

    private fun probeContentLength(urlStr: String, ua: String = MOBILE_UA): Long {
        var c: HttpURLConnection? = null
        return try {
            val pair = openFollowingRedirects(urlStr, userAgent = ua, connectMs = 3000, readMs = 3000)
            c = pair.first
            c.contentLengthLong.coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        } finally {
            c?.disconnect()
        }
    }

    private fun buildVideoAndAudioOptions(videoUrl: String, approxBytes: Long, extHint: String = "mp4"): List<DownloadOption> {
        val cleanExt = extHint.lowercase(Locale.US).ifBlank { "mp4" }
        val szLabel = if (approxBytes > 1024L) " • ${MediaDownloadManager.formatSize(approxBytes)}" else ""
        return listOf(
            DownloadOption(
                label = "Video HD (${cleanExt.uppercase(Locale.US)})",
                subLabel = "Fast Direct Turbo Download$szLabel",
                isAudio = false,
                formatSelector = "$PREFIX_VIDEO$videoUrl",
                audioCodec = null,
                audioQuality = null,
                mimeType = "video/$cleanExt",
                ext = cleanExt,
                approxBytes = approxBytes,
                height = 1080
            ),
            DownloadOption(
                label = "Audio (M4A • HQ)",
                subLabel = "Extract high-quality audio + cover",
                isAudio = true,
                formatSelector = "$PREFIX_AUDIO_M4A$videoUrl",
                audioCodec = "m4a",
                audioQuality = "0",
                mimeType = "audio/mp4",
                ext = "m4a",
                approxBytes = if (approxBytes > 0L) (approxBytes / 5L).coerceAtLeast(100_000L) else 0L,
                height = 0
            ),
            DownloadOption(
                label = "Audio (MP3 • 320k)",
                subLabel = "Universal MP3 with album poster",
                isAudio = true,
                formatSelector = "$PREFIX_AUDIO_MP3$videoUrl",
                audioCodec = "mp3",
                audioQuality = "0",
                mimeType = "audio/mpeg",
                ext = "mp3",
                approxBytes = if (approxBytes > 0L) (approxBytes / 4L).coerceAtLeast(100_000L) else 0L,
                height = 0
            )
        )
    }

    private fun buildDirectFileOptions(fileUrl: String, contentType: String, fileName: String, approxBytes: Long): List<DownloadOption> {
        val ct = contentType.substringBefore(';').trim().lowercase(Locale.US)
        val extFromName = fileName.substringAfterLast('.', "").lowercase(Locale.US).take(6)
        val extFromUrl = Uri.parse(fileUrl).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase(Locale.US).take(6)
        val ext = when {
            extFromName.matches(Regex("[a-z0-9]{2,5}")) -> extFromName
            extFromUrl.matches(Regex("[a-z0-9]{2,5}")) -> extFromUrl
            ct.contains("mp4") -> "mp4"
            ct.contains("webm") -> "webm"
            ct.contains("mpeg") || ct.contains("mp3") -> "mp3"
            ct.contains("m4a") || ct.contains("aac") -> "m4a"
            ct.contains("ogg") -> "ogg"
            ct.contains("jpeg") || ct.contains("jpg") -> "jpg"
            ct.contains("png") -> "png"
            ct.contains("webp") -> "webp"
            ct.contains("pdf") -> "pdf"
            ct.contains("android.package-archive") -> "apk"
            ct.contains("zip") -> "zip"
            else -> "bin"
        }
        val sz = if (approxBytes > 1024L) " • ${MediaDownloadManager.formatSize(approxBytes)}" else ""
        if (ct.startsWith("video/") || ext in listOf("mp4", "webm", "mkv", "mov")) {
            return buildVideoAndAudioOptions(fileUrl, approxBytes, if (ext == "mov") "mp4" else ext)
        }
        if (ct.startsWith("audio/") || ext in listOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac")) {
            val out = mutableListOf(
                DownloadOption(
                    label = "Audio (${ext.uppercase(Locale.US)})",
                    subLabel = "Direct Turbo Audio$sz",
                    isAudio = true,
                    formatSelector = "$PREFIX_FILE$fileUrl",
                    audioCodec = ext,
                    audioQuality = "0",
                    mimeType = if (ct.startsWith("audio/")) ct else "audio/*",
                    ext = ext,
                    approxBytes = approxBytes,
                    height = 0
                )
            )
            if (ext != "mp3") {
                out.add(
                    DownloadOption(
                        label = "Convert to MP3",
                        subLabel = "Universal MP3 audio format",
                        isAudio = true,
                        formatSelector = "$PREFIX_AUDIO_MP3$fileUrl",
                        audioCodec = "mp3",
                        audioQuality = "0",
                        mimeType = "audio/mpeg",
                        ext = "mp3",
                        approxBytes = approxBytes,
                        height = 0
                    )
                )
            }
            return out
        }
        return listOf(
            DownloadOption(
                label = "Download File (${ext.uppercase(Locale.US)})",
                subLabel = "Direct 4-Thread Turbo File$sz",
                isAudio = false,
                formatSelector = "$PREFIX_FILE$fileUrl",
                audioCodec = null,
                audioQuality = null,
                mimeType = ct.ifBlank { "*/*" },
                ext = ext,
                approxBytes = approxBytes,
                height = 0
            )
        )
    }

    private fun extractIgShortcode(url: String): String {
        val m = Regex("/(?:reel|reels|p|tv)/([A-Za-z0-9_-]{5,32})", RegexOption.IGNORE_CASE).find(url)
        return m?.groupValues?.get(1).orEmpty()
    }

    private fun resolveInstagram(rawUrl: String, hintTitle: String, hintArtist: String, hintThumb: String): ResolvedMediaInfo? {
        var canonical = rawUrl
        var code = extractIgShortcode(canonical)

        // Step 1: Resolve /share/reel/... or ig.me short links via native redirect
        if (code.isBlank()) {
            var c: HttpURLConnection? = null
            try {
                val pair = openFollowingRedirects(rawUrl, userAgent = MOBILE_UA, connectMs = 6000, readMs = 6000)
                c = pair.first
                canonical = pair.second
                code = extractIgShortcode(canonical)
            } catch (_: Throwable) {
            } finally {
                c?.disconnect()
            }
        }

        var foundVideo = ""
        var foundThumb = hintThumb
        var foundTitle = hintTitle
        var foundArtist = hintArtist.ifBlank { "Instagram" }
        var foundImage = ""

        fun scanIgBody(body: String) {
            if (body.isBlank()) return
            if (foundVideo.isBlank()) {
                val patterns = listOf(
                    Regex("\"video_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\\\\\"video_url\\\\\"\\s*:\\s*\\\\\"(https?:[^\\\\\"]+)\\\\\""),
                    Regex("\"contentUrl\"\\s*:\\s*\"(https?:[^\"]+\\.mp4[^\"]*)\""),
                    Regex("data-video-url=[\"'](https?:[^\"']+)[\"']", RegexOption.IGNORE_CASE),
                    Regex("<video[^>]+src=[\"'](https?:[^\"']+)[\"']", RegexOption.IGNORE_CASE),
                    Regex("(https?:\\\\?/\\\\?/[^\"'\\s<>]+?cdninstagram\\.com[^\"'\\s<>]+?\\.mp4[^\"'\\s<>]*)")
                )
                for (rx in patterns) {
                    val m = rx.find(body)
                    if (m != null) {
                        val cand = unescapeUrl(m.groupValues[1])
                        if (cand.startsWith("http") && !cand.contains("static.cdninstagram.com/rsrc")) {
                            foundVideo = cand
                            break
                        }
                    }
                }
            }
            if (foundVideo.isBlank()) {
                val ogv = extractMeta(body, "og:video:secure_url").ifBlank { extractMeta(body, "og:video") }
                if (ogv.startsWith("http")) foundVideo = unescapeUrl(ogv)
            }
            if (foundThumb.isBlank()) {
                val ogt = extractMeta(body, "og:image")
                if (ogt.startsWith("http")) foundThumb = unescapeUrl(ogt)
                else {
                    val m = Regex("\"(?:display_url|thumbnail_src)\"\\s*:\\s*\"(https?:[^\"]+)\"").find(body)
                    if (m != null) foundThumb = unescapeUrl(m.groupValues[1])
                }
            }
            if (foundImage.isBlank() && foundThumb.startsWith("http")) {
                foundImage = foundThumb
            }
            if (foundTitle.isBlank() || foundTitle.equals("Instagram Reel", true)) {
                val cap = Regex("\"caption\"\\s*:\\s*\\{\\s*\"text\"\\s*:\\s*\"([^\"]{3,160})\"").find(body)?.groupValues?.get(1)
                    ?: extractHtmlTitle(body)
                val clean = htmlDecode(cap.orEmpty()).replace(Regex("\\s*on Instagram:?\\s*"), " ").trim()
                if (clean.length >= 3 && !clean.equals("Instagram", true)) {
                    foundTitle = clean.take(110)
                }
            }
            if (foundArtist == "Instagram") {
                val usr = Regex("\"username\"\\s*:\\s*\"([A-Za-z0-9._]{2,40})\"").find(body)?.groupValues?.get(1)
                if (!usr.isNullOrBlank()) foundArtist = "@$usr"
            }
        }

        // Strategy 1: Instagram Public Embed Captioned Page (reliable without login)
        if (code.isNotBlank()) {
            val embedUrls = listOf(
                "https://www.instagram.com/reel/$code/embed/captioned/",
                "https://www.instagram.com/p/$code/embed/captioned/"
            )
            for (eu in embedUrls) {
                if (foundVideo.isNotBlank()) break
                var c: HttpURLConnection? = null
                try {
                    val pair = openFollowingRedirects(eu, userAgent = DESKTOP_UA, extraHeaders = mapOf("Referer" to "https://www.instagram.com/"))
                    c = pair.first
                    if (c.responseCode in 200..299) {
                        scanIgBody(readLimitedText(c))
                    }
                } catch (_: Throwable) {
                } finally {
                    c?.disconnect()
                }
            }
        }

        // Strategy 2: Instagram Public Web GraphQL POST
        if (foundVideo.isBlank() && code.isNotBlank()) {
            var c: HttpURLConnection? = null
            try {
                val varsJson = "{\"shortcode\":\"$code\"}"
                val postBody = "variables=" + URLEncoder.encode(varsJson, "UTF-8") + "&doc_id=10015901848480474"
                c = (URL("https://www.instagram.com/api/graphql").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", DESKTOP_UA)
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("X-IG-App-ID", "936619743392459")
                    setRequestProperty("X-FB-LSD", "AVqbxe3J_YA")
                    setRequestProperty("Origin", "https://www.instagram.com")
                    setRequestProperty("Referer", "https://www.instagram.com/reel/$code/")
                    val ck = webCookiesFor("https://www.instagram.com/")
                    if (ck.isNotBlank()) setRequestProperty("Cookie", ck)
                }
                c.outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
                if (c.responseCode in 200..299) {
                    val raw = readLimitedText(c)
                    scanIgBody(raw)
                    if (foundVideo.isBlank()) {
                        try {
                            val media = JSONObject(raw).optJSONObject("data")?.optJSONObject("xdt_shortcode_media")
                            val vu = media?.optString("video_url").orEmpty()
                            if (vu.startsWith("http")) foundVideo = unescapeUrl(vu)
                            val du = media?.optString("display_url").orEmpty()
                            if (foundThumb.isBlank() && du.startsWith("http")) foundThumb = unescapeUrl(du)
                        } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {
            } finally {
                c?.disconnect()
            }
        }

        // Strategy 3: Direct canonical page HTML scan
        if (foundVideo.isBlank()) {
            var c: HttpURLConnection? = null
            try {
                val target = if (code.isNotBlank()) "https://www.instagram.com/reel/$code/" else canonical
                val pair = openFollowingRedirects(target, userAgent = MOBILE_UA)
                c = pair.first
                if (c.responseCode in 200..299) {
                    scanIgBody(readLimitedText(c))
                }
            } catch (_: Throwable) {
            } finally {
                c?.disconnect()
            }
        }

        val finalTitle = foundTitle.ifBlank { if (code.isNotBlank()) "Instagram Reel $code" else "Instagram Reel" }
        if (foundVideo.startsWith("http")) {
            val bytes = probeContentLength(foundVideo)
            return ResolvedMediaInfo(
                url = canonical,
                title = finalTitle,
                artist = foundArtist,
                thumbUrl = foundThumb,
                options = buildVideoAndAudioOptions(foundVideo, bytes, "mp4")
            )
        }
        if (foundImage.startsWith("http") && !canonical.contains("/reel/", true)) {
            val bytes = probeContentLength(foundImage)
            return ResolvedMediaInfo(
                url = canonical,
                title = finalTitle,
                artist = foundArtist,
                thumbUrl = foundThumb,
                options = buildDirectFileOptions(foundImage, "image/jpeg", "$finalTitle.jpg", bytes)
            )
        }
        return null
    }

    fun resolve(
        rawUrl: String,
        hintTitle: String = "",
        hintArtist: String = "",
        hintThumb: String = ""
    ): ResolvedMediaInfo? {
        if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) return null

        // 1. Instagram specialized multi-strategy native resolver
        if (isInstagramUrl(rawUrl)) {
            resolveInstagram(rawUrl, hintTitle, hintArtist, hintThumb)?.let { return it }
            return null
        }

        // 2. Universal resolver for ANY app or website link
        var c: HttpURLConnection? = null
        return try {
            val pair = openFollowingRedirects(rawUrl, userAgent = MOBILE_UA)
            c = pair.first
            val finalUrl = pair.second
            if (isInstagramUrl(finalUrl)) {
                c.disconnect()
                c = null
                return resolveInstagram(finalUrl, hintTitle, hintArtist, hintThumb)
            }
            val code = c.responseCode
            if (code !in 200..299) return null

            val ct = c.contentType.orEmpty().lowercase(Locale.US)
            val cd = c.getHeaderField("Content-Disposition").orEmpty()
            val len = c.contentLengthLong.coerceAtLeast(0L)
            val dispName = Regex("filename\\*?=(?:UTF-8''|\")?([^\";\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(cd)?.groupValues?.get(1)?.trim('"')?.trim().orEmpty()
            val urlName = Uri.parse(finalUrl).lastPathSegment.orEmpty().substringBefore('?')

            // Direct media or downloadable file (MP4, MP3, APK, PDF, ZIP, JPG, etc.)
            if (!ct.contains("text/html") && !ct.contains("application/xhtml") && !ct.contains("application/json")) {
                val title = hintTitle.ifBlank {
                    dispName.substringBeforeLast('.').ifBlank {
                        urlName.substringBeforeLast('.').ifBlank { UriHostHelper.hostLabel(finalUrl) }
                    }
                }
                val opts = buildDirectFileOptions(finalUrl, ct, dispName.ifBlank { urlName }, len)
                return ResolvedMediaInfo(finalUrl, title, hintArtist.ifBlank { UriHostHelper.hostLabel(finalUrl) }, hintThumb, opts)
            }

            // HTML webpage — extract embedded Video / Audio / Image natively
            val html = readLimitedText(c)
            val title = hintTitle.ifBlank { extractHtmlTitle(html) }.ifBlank { UriHostHelper.hostLabel(finalUrl) }.take(110)
            val thumb = hintThumb.ifBlank { extractMeta(html, "og:image").ifBlank { extractMeta(html, "twitter:image") } }
            val artist = hintArtist.ifBlank { UriHostHelper.hostLabel(finalUrl) }

            var videoUrl = extractMeta(html, "og:video:secure_url")
                .ifBlank { extractMeta(html, "og:video") }
                .ifBlank { extractMeta(html, "twitter:player:stream") }

            if (videoUrl.isBlank() || (!videoUrl.contains(".mp4", true) && !videoUrl.contains("video", true))) {
                val patterns = listOf(
                    Regex("\"playable_url_quality_hd\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"playable_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"browser_native_hd_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"browser_native_sd_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"fallback_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"video_url\"\\s*:\\s*\"(https?:[^\"]+)\""),
                    Regex("\"contentUrl\"\\s*:\\s*\"(https?:[^\"]+\\.(?:mp4|webm|m4v)[^\"]*)\"", RegexOption.IGNORE_CASE),
                    Regex("<(?:video|source)[^>]+src=[\"'](https?:[^\"']+\\.(?:mp4|webm|m4v)[^\"']*)[\"']", RegexOption.IGNORE_CASE),
                    Regex("(https?:\\\\?/\\\\?/[^\"'\\s<>]+?\\.(?:mp4|webm)(?:\\?[^\"'\\s<>]*)?)", RegexOption.IGNORE_CASE)
                )
                for (rx in patterns) {
                    val m = rx.find(html)
                    if (m != null) {
                        val cand = unescapeUrl(m.groupValues[1])
                        if (cand.startsWith("http")) {
                            videoUrl = cand
                            break
                        }
                    }
                }
            } else {
                videoUrl = unescapeUrl(videoUrl)
            }

            if (videoUrl.startsWith("http") && !videoUrl.endsWith(".html", true) && !videoUrl.endsWith(".htm", true)) {
                val vBytes = probeContentLength(videoUrl)
                val vExt = if (videoUrl.contains(".webm", true)) "webm" else "mp4"
                return ResolvedMediaInfo(finalUrl, title, artist, thumb, buildVideoAndAudioOptions(videoUrl, vBytes, vExt))
            }

            // Check embedded audio (.mp3 / .m4a)
            val audioUrl = extractMeta(html, "og:audio").ifBlank {
                Regex("<(?:audio|source)[^>]+src=[\"'](https?:[^\"']+\\.(?:mp3|m4a|aac|ogg|wav)[^\"']*)[\"']", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1).orEmpty()
            }.let { unescapeUrl(it) }
            if (audioUrl.startsWith("http")) {
                val aBytes = probeContentLength(audioUrl)
                return ResolvedMediaInfo(finalUrl, title, artist, thumb, buildDirectFileOptions(audioUrl, "audio/mpeg", audioUrl, aBytes))
            }

            null
        } catch (_: Throwable) {
            null
        } finally {
            c?.disconnect()
        }
    }

    fun downloadUniversalFast(
        ctx: Context,
        sourceUrl: String,
        title: String,
        artist: String,
        thumbUrl: String,
        opt: DownloadOption,
        jobDir: File,
        cancelFlag: AtomicBoolean,
        pauseFlag: AtomicBoolean,
        onProgress: (pct: Int, dlBytes: Long, totalBytes: Long, speedBps: Long, etaSec: Long, stage: String) -> Unit
    ): File? {
        if (cancelFlag.get() || pauseFlag.get()) return null
        val sel = opt.formatSelector

        var directUrl: String
        var mode: String // "video", "m4a", "mp3", "file"
        var resolvedThumb = thumbUrl

        when {
            sel.startsWith(PREFIX_VIDEO) -> { directUrl = sel.removePrefix(PREFIX_VIDEO); mode = "video" }
            sel.startsWith(PREFIX_AUDIO_M4A) -> { directUrl = sel.removePrefix(PREFIX_AUDIO_M4A); mode = "m4a" }
            sel.startsWith(PREFIX_AUDIO_MP3) -> { directUrl = sel.removePrefix(PREFIX_AUDIO_MP3); mode = "mp3" }
            sel.startsWith(PREFIX_FILE) -> { directUrl = sel.removePrefix(PREFIX_FILE); mode = "file" }
            else -> {
                onProgress(2, 0L, 0L, 0L, 0L, "Resolving link natively...")
                val info = resolve(sourceUrl, title, artist, thumbUrl) ?: return null
                if (resolvedThumb.isBlank()) resolvedThumb = info.thumbUrl
                val match = if (opt.isAudio) {
                    info.options.firstOrNull { it.isAudio && it.ext.equals(opt.ext, true) }
                        ?: info.options.firstOrNull { it.isAudio }
                        ?: info.options.firstOrNull()
                } else {
                    info.options.firstOrNull { !it.isAudio } ?: info.options.firstOrNull()
                } ?: return null
                val msel = match.formatSelector
                when {
                    msel.startsWith(PREFIX_VIDEO) -> { directUrl = msel.removePrefix(PREFIX_VIDEO); mode = "video" }
                    msel.startsWith(PREFIX_AUDIO_M4A) -> { directUrl = msel.removePrefix(PREFIX_AUDIO_M4A); mode = "m4a" }
                    msel.startsWith(PREFIX_AUDIO_MP3) -> { directUrl = msel.removePrefix(PREFIX_AUDIO_MP3); mode = "mp3" }
                    msel.startsWith(PREFIX_FILE) -> { directUrl = msel.removePrefix(PREFIX_FILE); mode = "file" }
                    else -> return null
                }
            }
        }

        if (!directUrl.startsWith("http")) return null

        val rawExt = when (mode) {
            "video" -> opt.ext.ifBlank { "mp4" }
            "m4a", "mp3" -> "mp4"
            else -> opt.ext.ifBlank { "bin" }
        }
        val rawDest = File(jobDir, "universal_raw.$rawExt")
        val err = IdmTurboDownloader.downloadTurbo(
            urlStr = directUrl,
            dest = rawDest,
            userAgent = MOBILE_UA,
            threads = 4,
            cancelFlag = cancelFlag,
            pauseFlag = pauseFlag
        ) { p, dlB, totB, spd, eta ->
            val capped = if (mode == "m4a" || mode == "mp3") (p * 90) / 100 else p
            onProgress(capped, dlB, totB, spd, eta, "Turbo Direct")
        }

        if (err != null || !rawDest.exists() || rawDest.length() < 1024L || cancelFlag.get() || pauseFlag.get()) {
            return null
        }

        if (mode == "m4a" || mode == "mp3") {
            val wantMp3 = (mode == "mp3")
            onProgress(94, rawDest.length(), rawDest.length(), 0L, 0L, if (wantMp3) "Extracting MP3..." else "Extracting Audio...")
            val finalAudio = File(jobDir, if (wantMp3) "universal_out.mp3" else "universal_out.m4a")
            val ok = FastNativeDownloader.tryEmbedCoverFast(
                ctx = ctx,
                inputAudio = rawDest,
                thumbUrl = resolvedThumb,
                title = title,
                artist = artist,
                wantMp3 = wantMp3,
                outputFile = finalAudio
            )
            if (ok && finalAudio.exists() && finalAudio.length() > 1024L) {
                try { rawDest.delete() } catch (_: Throwable) {}
                return finalAudio
            }
            return if (!wantMp3) rawDest else null
        }

        return rawDest
    }
}
