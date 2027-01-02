package com.example.playtube
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class NativeStreamCandidate(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val ext: String,
    val height: Int,
    val bitrate: Int,
    val contentLength: Long,
    val isAudio: Boolean,
    val isProgressive: Boolean,
    val isAvc: Boolean,
    val isAac: Boolean
)

data class NativeResolvedMedia(
    val videoId: String,
    val title: String,
    val author: String,
    val thumbUrl: String,
    val streams: List<NativeStreamCandidate>,
    val userAgent: String,
    val fetchedAtMs: Long
)

// Instant Native Kotlin YouTube Downloader:
// Priority 0: Live WebView-captured googlevideo URLs (0.3s start while video plays!)
// Priority 1: Fast multi-client Innertube (4.5s timeout, fail-fast on 403) + Smart 4-Thread IDM + Native MediaMuxer!
object FastNativeDownloader {
    private val cache = LruCache<String, NativeResolvedMedia>(24)
    private const val WEB_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private data class ClientProfile(
        val name: String,
        val version: String,
        val clientId: String,
        val userAgent: String,
        val extraFields: Map<String, Any> = emptyMap()
    )

    private val profiles = listOf(
        ClientProfile(
            name = "ANDROID_VR",
            version = "1.60.19",
            clientId = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            extraFields = mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "osName" to "Android", "osVersion" to "12L", "androidSdkVersion" to 32)
        ),
        ClientProfile(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            clientId = "85",
            userAgent = WEB_UA,
            extraFields = mapOf("clientScreen" to "EMBED")
        ),
        ClientProfile(
            name = "WEB_EMBEDDED_PLAYER",
            version = "1.20261015.01.00",
            clientId = "56",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
            extraFields = mapOf("clientScreen" to "EMBED")
        ),
        ClientProfile(
            name = "ANDROID",
            version = "19.44.38",
            clientId = "3",
            userAgent = "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip",
            extraFields = mapOf("osName" to "Android", "osVersion" to "14", "androidSdkVersion" to 34)
        ),
        ClientProfile(
            name = "IOS",
            version = "19.45.4",
            clientId = "5",
            userAgent = "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)",
            extraFields = mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.1.0.22B83")
        )
    )

    private val prefetchExec = Executors.newSingleThreadExecutor()
    private val inFlightPrefetch = java.util.Collections.synchronizedSet(HashSet<String>())

    fun prefetchYouTubeAsync(videoId: String) {
        if (videoId.length != 11) return
        cache.get(videoId)?.let { c ->
            if (System.currentTimeMillis() - c.fetchedAtMs < 8 * 60 * 1000L && c.streams.isNotEmpty()) return
        }
        if (!inFlightPrefetch.add(videoId)) return
        prefetchExec.execute {
            try {
                resolveYouTube(videoId, forceRefresh = false)
            } catch (_: Throwable) {
            } finally {
                inFlightPrefetch.remove(videoId)
            }
        }
    }

    fun resolveYouTube(videoId: String, forceRefresh: Boolean = false): NativeResolvedMedia? {
        if (videoId.length != 11) return null
        if (!forceRefresh) {
            cache.get(videoId)?.let { cached ->
                if (System.currentTimeMillis() - cached.fetchedAtMs < 10 * 60 * 1000L && cached.streams.isNotEmpty()) {
                    return cached
                }
            }
        }
        val hotProfiles = TempPatchManager.getHotClientProfiles().map { hp ->
            ClientProfile(name = hp.name, version = hp.version, clientId = hp.clientId, userAgent = hp.userAgent)
        }
        // Deduplicate by client name so we never waste seconds querying the same client twice
        val seenNames = HashSet<String>()
        val uniqueProfiles = (hotProfiles + profiles).filter { seenNames.add(it.name) }

        // Parallel race top 3 clients simultaneously — first valid stream wins (~0.5-1.2s!)
        val fastBatch = uniqueProfiles.take(3)
        if (fastBatch.isNotEmpty()) {
            val winner = AtomicReference<NativeResolvedMedia?>(null)
            val latch = CountDownLatch(fastBatch.size)
            val racePool = Executors.newFixedThreadPool(fastBatch.size)
            try {
                for (prof in fastBatch) {
                    racePool.execute {
                        try {
                            if (winner.get() == null) {
                                val res = queryInnertube(videoId, prof)
                                if (res != null && res.streams.isNotEmpty()) {
                                    winner.compareAndSet(null, res)
                                }
                            }
                        } catch (_: Throwable) {
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                val deadline = System.currentTimeMillis() + 3400L
                while (winner.get() == null && latch.count > 0 && System.currentTimeMillis() < deadline) {
                    latch.await(120L, TimeUnit.MILLISECONDS)
                }
            } finally {
                racePool.shutdownNow()
            }
            winner.get()?.let { res ->
                cache.put(videoId, res)
                return res
            }
        }

        // Fallback remaining profiles sequentially
        for (prof in uniqueProfiles.drop(3)) {
            val res = queryInnertube(videoId, prof)
            if (res != null && res.streams.isNotEmpty()) {
                cache.put(videoId, res)
                return res
            }
        }
        return null
    }

    private fun queryInnertube(videoId: String, prof: ClientProfile): NativeResolvedMedia? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 2600
                readTimeout = 3200
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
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
                prof.extraFields.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().put("client", clientObj))
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }
            c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) return null
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val sd = root.optJSONObject("streamingData") ?: return null
            val vd = root.optJSONObject("videoDetails")
            val title = vd?.optString("title").orEmpty().ifBlank { "YouTube Video" }
            val author = vd?.optString("author").orEmpty().ifBlank { "YouTube" }
            val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

            val list = mutableListOf<NativeStreamCandidate>()
            fun collect(arr: JSONArray?, progressive: Boolean) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url")
                    if (!u.startsWith("http")) continue
                    val mimeRaw = o.optString("mimeType")
                    val mimeBase = mimeRaw.substringBefore(';').trim().lowercase(Locale.US)
                    val isAudio = mimeBase.startsWith("audio/")
                    val isAvc = mimeRaw.contains("avc1", true) || mimeBase == "video/mp4"
                    val isAac = mimeRaw.contains("mp4a", true) || mimeBase == "audio/mp4"
                    val ext = when {
                        mimeBase.contains("mp4") -> if (isAudio) "m4a" else "mp4"
                        mimeBase.contains("webm") -> "webm"
                        else -> if (isAudio) "m4a" else "mp4"
                    }
                    val len = o.optString("contentLength").toLongOrNull() ?: o.optLong("contentLength", 0L)
                    list.add(
                        NativeStreamCandidate(
                            itag = o.optInt("itag", 0),
                            url = u,
                            mimeType = mimeBase,
                            ext = ext,
                            height = o.optInt("height", 0),
                            bitrate = o.optInt("bitrate", o.optInt("averageBitrate", 0)),
                            contentLength = len.coerceAtLeast(0L),
                            isAudio = isAudio,
                            isProgressive = progressive,
                            isAvc = isAvc,
                            isAac = isAac
                        )
                    )
                }
            }
            collect(sd.optJSONArray("formats"), progressive = true)
            collect(sd.optJSONArray("adaptiveFormats"), progressive = false)
            if (list.isEmpty()) null else NativeResolvedMedia(videoId, title, author, thumb, list, prof.userAgent, System.currentTimeMillis())
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    // Extract clean full-file googlevideo URL from WebView's live captured playback URLs (strips &range=...)
    private fun stripRangeParam(url: String): String {
        return url
            .replace(Regex("([?&])range=[^&]*&?"), "$1")
            .replace(Regex("([?&])rn=[^&]*&?"), "$1")
            .replace(Regex("([?&])rbuf=[^&]*&?"), "$1")
            .trimEnd('&', '?')
    }

    private fun pickCapturedAudioUrl(capturedWebUrls: List<String>): String? {
        val candidates = capturedWebUrls.filter { u ->
            u.contains("googlevideo.com/videoplayback", true) &&
                (u.contains("mime=audio", true) || u.contains("mime%3Daudio", true)) && !u.contains("ump=1", true) && !u.contains("srfvp=1", true)
        }
        val m4a = candidates.firstOrNull { it.contains("audio%2Fmp4", true) || it.contains("audio/mp4", true) || it.contains("itag=140", true) }
        return (m4a ?: candidates.firstOrNull())?.let { stripRangeParam(it) }
    }

    private fun pickCapturedVideoUrl(capturedWebUrls: List<String>): String? {
        val candidates = capturedWebUrls.filter { u ->
            u.contains("googlevideo.com/videoplayback", true) &&
                (u.contains("mime=video", true) || u.contains("mime%3Dvideo", true)) && !u.contains("ump=1", true) && !u.contains("srfvp=1", true)
        }
        val mp4 = candidates.firstOrNull { it.contains("video%2Fmp4", true) || it.contains("video/mp4", true) }
        return (mp4 ?: candidates.firstOrNull())?.let { stripRangeParam(it) }
    }

    private fun hasValidMediaHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4096L) return false
        return try {
            val h = ByteArray(16)
            val n = file.inputStream().use { it.read(h) }
            if (n < 8) return false
            val isMp4 = (h[4] == 'f'.code.toByte() && h[5] == 't'.code.toByte() && h[6] == 'y'.code.toByte() && h[7] == 'p'.code.toByte())
            val isId3 = (h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte())
            val isOgg = (h[0] == 'O'.code.toByte() && h[1] == 'g'.code.toByte() && h[2] == 'g'.code.toByte() && h[3] == 'S'.code.toByte())
            val isEbml = (h[0] == 0x1A.toByte() && h[1] == 0x45.toByte() && h[2] == 0xDF.toByte() && h[3] == 0xA3.toByte())
            val isMp3Sync = ((h[0].toInt() and 0xFF) == 0xFF && ((h[1].toInt() and 0xE0) == 0xE0))
            isMp4 || isId3 || isOgg || isEbml || isMp3Sync
        } catch (_: Throwable) {
            false
        }
    }

    fun muxMp4AudioVideo(videoFile: File, audioFile: File, outFile: File): Boolean {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)

            var vTrack = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until vExt.trackCount) {
                val fmt = vExt.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    vTrack = i; vFormat = fmt; break
                }
            }
            var aTrack = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until aExt.trackCount) {
                val fmt = aExt.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    aTrack = i; aFormat = fmt; break
                }
            }
            if (vTrack < 0 || aTrack < 0 || vFormat == null || aFormat == null) return false

            vExt.selectTrack(vTrack)
            aExt.selectTrack(aTrack)

            try { outFile.delete() } catch (_: Throwable) {}
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outV = muxer.addTrack(vFormat)
            val outA = muxer.addTrack(aFormat)
            muxer.start()

            val maxV = try { vFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) } catch (_: Throwable) { 0 }
            val bufSize = maxOf(1024 * 1024, maxV).coerceAtMost(4 * 1024 * 1024)
            var buf = ByteBuffer.allocate(bufSize)
            val info = MediaCodec.BufferInfo()

            fun pump(ext: MediaExtractor, outTrack: Int) {
                var lastPts = -1L
                while (true) {
                    buf.clear()
                    val size = try {
                        ext.readSampleData(buf, 0)
                    } catch (_: IllegalArgumentException) {
                        val grown = (buf.capacity() * 2).coerceAtMost(8 * 1024 * 1024)
                        if (grown <= buf.capacity()) break
                        buf = ByteBuffer.allocate(grown)
                        ext.readSampleData(buf, 0)
                    }
                    if (size < 0) break
                    val pts = ext.sampleTime
                    if (pts < 0L) { ext.advance(); continue }
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = if (pts <= lastPts) lastPts + 1L else pts
                    lastPts = info.presentationTimeUs
                    val sFlags = ext.sampleFlags
                    var mFlags = 0
                    if ((sFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) mFlags = mFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    if ((sFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) mFlags = mFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    info.flags = mFlags
                    muxer.writeSampleData(outTrack, buf, info)
                    ext.advance()
                }
            }

            pump(vExt, outV)
            pump(aExt, outA)
            muxer.stop()
            outFile.exists() && outFile.length() > 4096L
        } catch (_: Throwable) {
            try { outFile.delete() } catch (_: Throwable) {}
            false
        } finally {
            try { muxer?.release() } catch (_: Throwable) {}
            try { vExt.release() } catch (_: Throwable) {}
            try { aExt.release() } catch (_: Throwable) {}
        }
    }

    private fun findFfmpegBinary(ctx: Context): Pair<File, File?>? {
        val pkgDir = File(ctx.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr")
        val bin1 = File(pkgDir, "bin/ffmpeg")
        if (bin1.exists() && bin1.length() > 1024L) {
            try { bin1.setExecutable(true) } catch (_: Throwable) {}
            return bin1 to File(pkgDir, "lib")
        }
        val bin2 = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (bin2.exists() && bin2.length() > 1024L) {
            return bin2 to File(ctx.applicationInfo.nativeLibraryDir)
        }
        return null
    }

    private fun downloadThumbFast(thumbUrl: String, dest: File): Boolean {
        if (!thumbUrl.startsWith("http")) return false
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(thumbUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000; readTimeout = 3000; instanceFollowRedirects = true
            }
            conn = c
            if (c.responseCode !in 200..299) return false
            dest.outputStream().use { out -> c.inputStream.use { it.copyTo(out) } }
            dest.exists() && dest.length() > 1024L
        } catch (_: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    fun tryEmbedCoverFast(
        ctx: Context,
        inputAudio: File,
        thumbUrl: String,
        title: String,
        artist: String,
        wantMp3: Boolean,
        outputFile: File
    ): Boolean {
        val found = findFfmpegBinary(ctx) ?: return false
        val (ffBin, libDir) = found
        val coverFile = File(inputAudio.parentFile, "cover_thumb.jpg")
        val hasCover = downloadThumbFast(thumbUrl, coverFile)

        return try {
            try { outputFile.delete() } catch (_: Throwable) {}
            val args = mutableListOf(ffBin.absolutePath, "-y", "-i", inputAudio.absolutePath)
            if (hasCover) args.addAll(listOf("-i", coverFile.absolutePath))
            if (wantMp3) {
                if (hasCover) {
                    args.addAll(listOf("-map", "0:a", "-map", "1:v", "-c:a", "libmp3lame", "-q:a", "2", "-c:v", "mjpeg", "-id3v2_version", "3", "-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)"))
                } else {
                    args.addAll(listOf("-map", "0:a", "-c:a", "libmp3lame", "-q:a", "2", "-id3v2_version", "3"))
                }
                args.addAll(listOf("-threads", "4"))
            } else {
                if (hasCover) {
                    args.addAll(listOf("-map", "0:a", "-map", "1:v", "-c:a", "copy", "-c:v", "mjpeg", "-disposition:v:0", "attached_pic"))
                } else {
                    args.addAll(listOf("-map", "0:a", "-c:a", "copy"))
                }
            }
            args.addAll(listOf("-metadata", "title=$title", "-metadata", "artist=$artist", outputFile.absolutePath))

            val pb = ProcessBuilder(args).redirectErrorStream(true)
            if (libDir != null && libDir.exists()) {
                val curLd = pb.environment()["LD_LIBRARY_PATH"].orEmpty()
                pb.environment()["LD_LIBRARY_PATH"] = if (curLd.isBlank()) libDir.absolutePath else "${libDir.absolutePath}:$curLd"
            }
            val proc = pb.start()
            Thread { try { proc.inputStream.bufferedReader().readText() } catch (_: Throwable) {} }.start()
            val finished = proc.waitFor(24, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return false
            }
            proc.exitValue() == 0 && outputFile.exists() && outputFile.length() > 4096L
        } catch (_: Throwable) {
            false
        } finally {
            try { coverFile.delete() } catch (_: Throwable) {}
        }
    }

    fun downloadYouTubeFast(
        ctx: Context,
        videoId: String,
        title: String,
        artist: String,
        thumbUrl: String,
        opt: DownloadOption,
        jobDir: File,
        cancelFlag: AtomicBoolean,
        pauseFlag: AtomicBoolean,
        capturedWebUrls: List<String> = emptyList(),
        onProgress: (pct: Int, dlBytes: Long, totalBytes: Long, speedBps: Long, etaSec: Long, stage: String) -> Unit
    ): File? {
        if (videoId.length != 11 || cancelFlag.get() || pauseFlag.get()) return null
        val bestThumb = thumbUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

        // PRIORITY 0: Live WebView-captured audio stream (0.3s instant start while video is playing!)
        if (opt.isAudio && capturedWebUrls.isNotEmpty()) {
            val capAud = pickCapturedAudioUrl(capturedWebUrls)
            if (capAud != null) {
                val rawAud = File(jobDir, "turbo_cap_audio.m4a")
                val err = IdmTurboDownloader.downloadTurbo(
                    urlStr = capAud,
                    dest = rawAud,
                    userAgent = WEB_UA,
                    threads = 4,
                    cancelFlag = cancelFlag,
                    pauseFlag = pauseFlag
                ) { p, dlB, totB, spd, eta ->
                    onProgress((p * 92) / 100, dlB, totB, spd, eta, "Turbo Audio")
                }
                if (err == null && hasValidMediaHeader(rawAud) && !cancelFlag.get() && !pauseFlag.get()) {
                    val wantMp3 = opt.audioCodec.equals("mp3", true) || opt.ext.equals("mp3", true)
                    onProgress(95, rawAud.length(), rawAud.length(), 0L, 0L, if (wantMp3) "Embedding Poster (MP3)..." else "Embedding Poster...")
                    val finalAudio = File(jobDir, if (wantMp3) "turbo_out.mp3" else "turbo_out.m4a")
                    val embedded = tryEmbedCoverFast(ctx, rawAud, bestThumb, title, artist, wantMp3, finalAudio)
                    if (embedded) {
                        try { rawAud.delete() } catch (_: Throwable) {}
                        return finalAudio
                    }
                    if (!wantMp3) return rawAud
                }
            }
        }

        var resolved = resolveYouTube(videoId) ?: return null

        // 1. AUDIO FAST PATH (6-Thread IDM + Instant 403 Client Failover + Fast Poster Embed!)
        if (opt.isAudio) {
            val rawM4a = File(jobDir, "turbo_audio.m4a")
            var dlOk = false
            for (pass in 0..1) {
                val chosen = resolved.streams.filter { it.isAudio && it.isAac }.maxByOrNull { it.bitrate }
                    ?: resolved.streams.filter { it.isAudio }.maxByOrNull { it.bitrate } ?: break
                val err = IdmTurboDownloader.downloadTurbo(
                    urlStr = chosen.url, dest = rawM4a, userAgent = resolved.userAgent,
                    threads = 6, cancelFlag = cancelFlag, pauseFlag = pauseFlag
                ) { p, dlB, totB, spd, eta -> onProgress((p * 92) / 100, dlB, totB, spd, eta, "Turbo Audio") }
                if (err == null && rawM4a.exists() && rawM4a.length() >= 4096L) { dlOk = true; break }
                if (cancelFlag.get() || pauseFlag.get() || pass > 0) break
                resolved = resolveYouTube(videoId, forceRefresh = true) ?: break
            }
            if (!dlOk) return null
            if (cancelFlag.get() || pauseFlag.get()) return null

            val wantMp3 = opt.audioCodec.equals("mp3", true) || opt.ext.equals("mp3", true)
            onProgress(95, rawM4a.length(), rawM4a.length(), 0L, 0L, if (wantMp3) "Converting MP3 + Poster..." else "Embedding Album Poster...")
            val finalAudio = File(jobDir, if (wantMp3) "turbo_out.mp3" else "turbo_out.m4a")
            val embedded = tryEmbedCoverFast(ctx, rawM4a, bestThumb, title, artist, wantMp3, finalAudio)
            if (embedded) {
                try { rawM4a.delete() } catch (_: Throwable) {}
                return finalAudio
            }
            return if (!wantMp3) rawM4a else null
        }

        // 2. VIDEO FAST PATH
        val targetH = if (opt.height > 0) opt.height else 720
        val progMatch = resolved.streams
            .filter { it.isProgressive && !it.isAudio && it.ext == "mp4" && it.height in (targetH - 80)..(targetH + 80) }
            .maxByOrNull { it.height }
        if (progMatch != null) {
            val outMp4 = File(jobDir, "turbo_video.mp4")
            val err = IdmTurboDownloader.downloadTurbo(
                urlStr = progMatch.url,
                dest = outMp4,
                userAgent = resolved.userAgent,
                threads = 6,
                cancelFlag = cancelFlag,
                pauseFlag = pauseFlag
            ) { p, dlB, totB, spd, eta ->
                onProgress(p, dlB, totB, spd, eta, "Turbo Video")
            }
            return if (err == null && outMp4.exists() && outMp4.length() > 4096L) outMp4 else null
        }

        // 2B) Adaptive HD H.264 + AAC Parallel Download + 0.4s Native MediaMuxer
        val avcVideos = resolved.streams.filter { !it.isAudio && !it.isProgressive && it.isAvc && it.height > 0 }
        val chosenV = avcVideos.filter { it.height <= targetH }.maxWithOrNull(compareBy<NativeStreamCandidate> { it.height }.thenBy { it.bitrate })
            ?: avcVideos.minByOrNull { it.height }
            ?: return null
        val chosenA = resolved.streams.filter { it.isAudio && it.isAac }.maxByOrNull { it.bitrate } ?: return null

        val vFile = File(jobDir, "turbo_v.mp4")
        val aFile = File(jobDir, "turbo_a.m4a")
        val pool = Executors.newFixedThreadPool(2)
        val vDl = AtomicLong(0L); val vTot = AtomicLong(chosenV.contentLength)
        val aDl = AtomicLong(0L); val aTot = AtomicLong(chosenA.contentLength)
        val startMs = System.currentTimeMillis()
        val lastEmit = AtomicLong(0L)

        fun reportCombined() {
            val now = System.currentTimeMillis()
            val prev = lastEmit.get()
            if (now - prev < 260L || !lastEmit.compareAndSet(prev, now)) return
            val dl = vDl.get() + aDl.get()
            val tot = vTot.get() + aTot.get()
            val elapsed = ((now - startMs) / 1000.0).coerceAtLeast(0.15)
            val spd = (dl / elapsed).toLong()
            val pct = if (tot > 0L) ((dl * 94L) / tot).toInt().coerceIn(0, 94) else 0
            val eta = if (tot > 0L && spd > 0L) ((tot - dl).coerceAtLeast(0L) / spd) else 0L
            onProgress(pct, dl, tot, spd, eta, "Turbo ${chosenV.height}p")
        }

        val fV = pool.submit<String?> {
            IdmTurboDownloader.downloadTurbo(chosenV.url, vFile, resolved.userAgent, threads = 6, cancelFlag = cancelFlag, pauseFlag = pauseFlag) { _, dlB, totB, _, _ ->
                vDl.set(dlB); if (totB > 0L) vTot.set(totB); reportCombined()
            }
        }
        val fA = pool.submit<String?> {
            IdmTurboDownloader.downloadTurbo(chosenA.url, aFile, resolved.userAgent, threads = 2, cancelFlag = cancelFlag, pauseFlag = pauseFlag) { _, dlB, totB, _, _ ->
                aDl.set(dlB); if (totB > 0L) aTot.set(totB); reportCombined()
            }
        }
        val (errV, errA) = try {
            val ev = try { fV.get() } catch (_: Throwable) { "Video error" }
            val ea = try { fA.get() } catch (_: Throwable) { "Audio error" }
            ev to ea
        } finally {
            pool.shutdownNow()
        }

        if (cancelFlag.get() || pauseFlag.get()) return null
        if (errV != null || errA != null || !vFile.exists() || !aFile.exists()) return null

        onProgress(96, vFile.length() + aFile.length(), vFile.length() + aFile.length(), 0L, 0L, "Fast Muxing HD Video...")
        val merged = File(jobDir, "turbo_merged.mp4")
        val ok = muxMp4AudioVideo(vFile, aFile, merged)
        try { vFile.delete(); aFile.delete() } catch (_: Throwable) {}
        return if (ok) merged else null
    }
}
