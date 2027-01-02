package com.example.playtube

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

data class DeltaLibRef(
    val name: String,
    val size: Int,
    val sha256: String
)

data class DeltaReleaseManifest(
    val buildNumber: Int,
    val versionCode: Int,
    val versionName: String,
    val builtAt: String,
    val changelog: String,
    val targetSha256: String,
    val fullApkSize: Long,
    val deltaSize: Long,
    val savedBytes: Long,
    val deltaUrl: String,
    val fullApkUrl: String,
    val libRefs: List<DeltaLibRef>
)

data class PartialOtaState(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int,
    val useDelta: Boolean
)

data class DeltaCheckResult(
    val manifest: DeltaReleaseManifest?,
    val hasUpdate: Boolean,
    val canUseDelta: Boolean,
    val installedSha256: String,
    val error: String? = null,
    val mismatchReason: String? = null,
    val isDownloadedReady: Boolean = false,
    val partial: PartialOtaState? = null
)

// True Byte-Exact Delta APK Updater with Real Pause / Resume (HTTP Range) & Cancel
object DeltaApkUpdater {
    private const val RELEASE_BASE = "https://github.com/zalavanraj716-dot/Playtube/releases/download/latest-delta"
    private const val MANIFEST_URL = "$RELEASE_BASE/ota_manifest.json"

    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionGen = AtomicInteger(0)

    @Volatile private var cachedInstalledSha: String? = null
    @Volatile private var pauseRequested = false
    @Volatile private var cancelRequested = false
    @Volatile private var activeConn: HttpURLConnection? = null

    private fun disconnectActiveAsync() {
        val c = activeConn
        activeConn = null
        if (c != null) {
            Thread {
                try { c.disconnect() } catch (_: Throwable) {}
            }.start()
        }
    }

    fun pauseDownload() {
        pauseRequested = true
        disconnectActiveAsync()
    }

    private fun persistentOtaDir(appCtx: Context): File = File(appCtx.filesDir, "ota").apply { mkdirs() }

    fun getAnyReadyApkOffline(ctx: Context): File? {
        return try {
            val appCtx = ctx.applicationContext
            val otaDir = persistentOtaDir(appCtx)
            val apk = File(otaDir, "PlayTube_Update.apk")
            val readyFile = File(otaDir, "ota_ready_sha.txt")
            if (!apk.exists() || apk.length() <= 4096L || !readyFile.exists()) return null
            val savedTag = readyFile.readText().trim()
            val installedSha = getInstalledApkSha256(appCtx)
            if (installedSha.isNotBlank() && savedTag.equals(installedSha, ignoreCase = true)) {
                clearOtaCache(appCtx)
                return null
            }
            apk
        } catch (_: Throwable) { null }
    }

    fun getPartialProgress(ctx: Context, manifest: DeltaReleaseManifest): PartialOtaState? {
        return try {
            val otaDir = persistentOtaDir(ctx.applicationContext)
            val stateFile = File(otaDir, "ota_state.txt")
            if (!stateFile.exists()) return null
            val raw = stateFile.readText().trim()
            val parts = raw.split("|")
            if (parts.size < 2 || !parts[0].equals(manifest.targetSha256, ignoreCase = true)) return null
            val wasDelta = parts[1].equals("true", ignoreCase = true)
            val f = File(otaDir, if (wasDelta) "delta.ptd.gz" else "PlayTube_Update.apk")
            if (!f.exists() || f.length() <= 0L) return null
            val dl = f.length()
            val tot = if (wasDelta) manifest.deltaSize else manifest.fullApkSize
            val maxP = if (wasDelta) 74 else 96
            val pct = if (tot > 0L) ((dl * maxP.toLong()) / tot).toInt().coerceIn(2, maxP) else 10
            PartialOtaState(dl, tot, pct, wasDelta)
        } catch (_: Throwable) { null }
    }

    fun cancelDownload(ctx: Context) {
        cancelRequested = true
        pauseRequested = false
        sessionGen.incrementAndGet()
        disconnectActiveAsync()
        val appCtx = ctx.applicationContext
        exec.execute {
            clearOtaCache(appCtx)
        }
    }

    private fun openFollowingRedirects(
        startUrl: String,
        connectMs: Int = 8000,
        readMs: Int = 18000,
        rangeStart: Long = 0L
    ): HttpURLConnection {
        var cur = startUrl
        for (hop in 0 until 6) {
            val c = (URL(cur).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectMs
                readTimeout = readMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "PlayTube-DeltaUpdater/2.1")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect without Location")
                cur = URL(URL(cur), loc).toString()
                continue
            }
            return c
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun fileSha256(file: File): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            FileInputStream(file).use { inp ->
                while (true) {
                    val r = inp.read(buf)
                    if (r <= 0) break
                    md.update(buf, 0, r)
                }
            }
            bytesToHex(md.digest())
        } catch (_: Throwable) {
            ""
        }
    }

    fun getReadyApk(ctx: Context, manifest: DeltaReleaseManifest): File? {
        return try {
            val otaDir = persistentOtaDir(ctx.applicationContext)
            val apk = File(otaDir, "PlayTube_Update.apk")
            val readyFile = File(otaDir, "ota_ready_sha.txt")
            if (!apk.exists() || apk.length() <= 4096L || !readyFile.exists()) return null
            if (manifest.fullApkSize > 0L && apk.length() != manifest.fullApkSize) return null
            val savedTag = readyFile.readText().trim()
            val expectedTag = manifest.targetSha256.ifBlank { "build:${manifest.buildNumber}" }
            if (savedTag.equals(expectedTag, ignoreCase = true)) apk else null
        } catch (_: Throwable) {
            null
        }
    }

    fun installReadyApk(ctx: Context, manifest: DeltaReleaseManifest): Boolean {
        val ready = getReadyApk(ctx, manifest) ?: return false
        installApkFile(ctx, ready)
        return true
    }

    private fun clearOtaCache(appCtx: Context) {
        try {
            listOf(File(appCtx.filesDir, "ota"), File(appCtx.cacheDir, "ota")).forEach { dir ->
                File(dir, "PlayTube_Update.apk").delete()
                File(dir, "delta.ptd.gz").delete()
                File(dir, "ota_state.txt").delete()
                File(dir, "ota_ready_sha.txt").delete()
            }
        } catch (_: Throwable) {}
    }

    fun getInstalledApkSha256(ctx: Context): String {
        cachedInstalledSha?.let { return it }
        return try {
            val src = File(ctx.applicationInfo.sourceDir)
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            FileInputStream(src).use { inp ->
                while (true) {
                    val r = inp.read(buf)
                    if (r <= 0) break
                    md.update(buf, 0, r)
                }
            }
            bytesToHex(md.digest()).also { cachedInstalledSha = it }
        } catch (_: Throwable) {
            ""
        }
    }

    private fun readZipLibIndex(apkFile: File): Map<String, Pair<Long, Int>> {
        val out = HashMap<String, Pair<Long, Int>>()
        RandomAccessFile(apkFile, "r").use { raf ->
            val fileLen = raf.length()
            val tailLen = minOf(fileLen, 65557L).toInt()
            val tailStart = fileLen - tailLen
            val tail = ByteArray(tailLen)
            raf.seek(tailStart)
            raf.readFully(tail)

            var eocdIdx = -1
            for (i in tailLen - 22 downTo 0) {
                if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                    tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
                ) {
                    eocdIdx = i
                    break
                }
            }
            if (eocdIdx < 0) return out

            val bb = ByteBuffer.wrap(tail, eocdIdx, tailLen - eocdIdx).order(ByteOrder.LITTLE_ENDIAN)
            val cdSize = (bb.getInt(12).toLong() and 0xFFFFFFFFL).toInt()
            val cdOffset = bb.getInt(16).toLong() and 0xFFFFFFFFL
            if (cdSize <= 0 || cdSize > 12 * 1024 * 1024 || cdOffset + cdSize > fileLen) return out

            val cd = ByteArray(cdSize)
            raf.seek(cdOffset)
            raf.readFully(cd)

            val cbb = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN)
            val lh = ByteArray(30)
            var pos = 0
            while (pos + 46 <= cdSize) {
                if (cbb.getInt(pos) != 0x02014b50) break
                val compSize = (cbb.getInt(pos + 20).toLong() and 0xFFFFFFFFL).toInt()
                val nameLen = cbb.getShort(pos + 28).toInt() and 0xFFFF
                val extraLen = cbb.getShort(pos + 30).toInt() and 0xFFFF
                val commentLen = cbb.getShort(pos + 32).toInt() and 0xFFFF
                val localHdrOff = cbb.getInt(pos + 42).toLong() and 0xFFFFFFFFL
                val name = String(cd, pos + 46, nameLen, Charsets.UTF_8)
                pos += 46 + nameLen + extraLen + commentLen

                if ((name.startsWith("lib/") || name.startsWith("assets/")) && compSize > 0) {
                    raf.seek(localHdrOff)
                    raf.readFully(lh)
                    val lbb = ByteBuffer.wrap(lh).order(ByteOrder.LITTLE_ENDIAN)
                    if (lbb.getInt(0) == 0x04034b50) {
                        val lhNameLen = lbb.getShort(26).toInt() and 0xFFFF
                        val lhExtraLen = lbb.getShort(28).toInt() and 0xFFFF
                        val rawStart = localHdrOff + 30L + lhNameLen + lhExtraLen
                        out[name] = rawStart to compSize
                    }
                }
            }
        }
        return out
    }

    private fun verifyInstalledLibsMatch(apkFile: File, index: Map<String, Pair<Long, Int>>, refs: List<DeltaLibRef>): String? {
        if (refs.isEmpty()) return "No delta library refs"
        return try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val buf = ByteArray(64 * 1024)
                for (ref in refs) {
                    val loc = index[ref.name] ?: return "Missing base file: ${ref.name.substringAfterLast('/')}"
                    if (loc.second != ref.size) return "Updated core file: ${ref.name.substringAfterLast('/')}"
                    raf.seek(loc.first)
                    val md = MessageDigest.getInstance("SHA-256")
                    var rem = ref.size
                    while (rem > 0) {
                        val r = raf.read(buf, 0, minOf(buf.size, rem))
                        if (r <= 0) return "Read error on ${ref.name.substringAfterLast('/')}"
                        md.update(buf, 0, r)
                        rem -= r
                    }
                    if (!bytesToHex(md.digest()).equals(ref.sha256, ignoreCase = true)) {
                        return "Core lib updated: ${ref.name.substringAfterLast('/')}"
                    }
                }
            }
            null
        } catch (t: Throwable) {
            t.javaClass.simpleName
        }
    }

    fun checkUpdate(ctx: Context, onResult: (DeltaCheckResult) -> Unit) {
        val appCtx = ctx.applicationContext
        exec.execute {
            var conn: HttpURLConnection? = null
            try {
                val installedSha = getInstalledApkSha256(appCtx)
                val urlWithBust = "$MANIFEST_URL?t=${System.currentTimeMillis() / 15000L}"
                val c = openFollowingRedirects(urlWithBust, connectMs = 7000, readMs = 8000)
                conn = c
                val code = c.responseCode
                if (code !in 200..299) {
                    val hint = if (code == 404) {
                        "Update release not published yet"
                    } else {
                        "Server HTTP $code"
                    }
                    mainHandler.post { onResult(DeltaCheckResult(null, false, false, installedSha, hint)) }
                    return@execute
                }
                val raw = c.inputStream.bufferedReader().use { it.readText() }
                val o = JSONObject(raw)
                val refsArr = o.optJSONArray("libRefs")
                val refs = mutableListOf<DeltaLibRef>()
                if (refsArr != null) {
                    for (i in 0 until refsArr.length()) {
                        val r = refsArr.optJSONObject(i) ?: continue
                        refs.add(DeltaLibRef(r.optString("name"), r.optInt("size"), r.optString("sha256")))
                    }
                }
                val deltaFile = o.optString("deltaFile").ifBlank { "playtube_delta.ptd.gz" }
                val fullFile = o.optString("fullApkFile").ifBlank { "PlayTube-release.apk" }
                val manifest = DeltaReleaseManifest(
                    buildNumber = o.optInt("buildNumber", 0),
                    versionCode = o.optInt("versionCode", 1),
                    versionName = o.optString("versionName").ifBlank { "1.0" },
                    builtAt = o.optString("builtAt"),
                    changelog = o.optString("changelog").ifBlank { "Latest PlayTube improvements" },
                    targetSha256 = o.optString("targetSha256").lowercase(Locale.US),
                    fullApkSize = o.optLong("fullApkSize", 0L),
                    deltaSize = o.optLong("deltaSize", 0L),
                    savedBytes = o.optLong("savedBytes", 0L),
                    deltaUrl = "$RELEASE_BASE/$deltaFile",
                    fullApkUrl = "$RELEASE_BASE/$fullFile",
                    libRefs = refs
                )

                val hasUpdate = manifest.targetSha256.isNotBlank() &&
                    !manifest.targetSha256.equals(installedSha, ignoreCase = true)
                if (!hasUpdate) {
                    clearOtaCache(appCtx)
                }
                val isReady = hasUpdate && (getReadyApk(appCtx, manifest) != null)
                val installedApk = File(appCtx.applicationInfo.sourceDir)
                var mismatchReason: String? = null
                val canDelta = if (hasUpdate && !isReady && manifest.libRefs.isNotEmpty()) {
                    val idx = readZipLibIndex(installedApk)
                    mismatchReason = verifyInstalledLibsMatch(installedApk, idx, manifest.libRefs)
                    mismatchReason == null
                } else false

                val partial = if (hasUpdate && !isReady) getPartialProgress(appCtx, manifest) else null
                mainHandler.post { onResult(DeltaCheckResult(manifest, hasUpdate, canDelta, installedSha, null, mismatchReason, isReady, partial)) }
            } catch (t: Throwable) {
                mainHandler.post {
                    onResult(DeltaCheckResult(null, false, false, "", t.javaClass.simpleName))
                }
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun checkUpdateSilent(ctx: Context, onHasUpdate: (Boolean) -> Unit) {
        checkUpdate(ctx) { res -> onHasUpdate(res.hasUpdate) }
    }

    fun downloadAndInstall(
        ctx: Context,
        manifest: DeltaReleaseManifest,
        useDelta: Boolean,
        onProgress: (pct: Int, status: String) -> Unit,
        onDone: (ok: Boolean, err: String?) -> Unit,
        onPaused: ((pct: Int, downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        val appCtx = ctx.applicationContext
        val myGen = sessionGen.incrementAndGet()
        pauseRequested = false
        cancelRequested = false

        exec.execute {
            if (myGen != sessionGen.get()) return@execute
            val existingReady = getReadyApk(appCtx, manifest)
            if (existingReady != null) {
                mainHandler.post {
                    onProgress(100, "Already downloaded ✓ Opening installer...")
                    installApkFile(ctx, existingReady)
                    onDone(true, null)
                }
                return@execute
            }

            val otaDir = persistentOtaDir(appCtx)
            val outApk = File(otaDir, "PlayTube_Update.apk")
            val tmpDelta = File(otaDir, "delta.ptd.gz")
            val stateFile = File(otaDir, "ota_state.txt")
            val readyFile = File(otaDir, "ota_ready_sha.txt")
            val expectedState = "${manifest.targetSha256}|$useDelta"
            val targetFile = if (useDelta) tmpDelta else outApk
            val expectedSize = if (useDelta) manifest.deltaSize else manifest.fullApkSize
            val maxDlPct = if (useDelta) 74 else 96

            var conn: HttpURLConnection? = null
            var dl = 0L
            var tot = expectedSize

            try {
                val prevState = if (stateFile.exists()) {
                    try { stateFile.readText().trim() } catch (_: Throwable) { "" }
                } else ""

                val canResume = (prevState == expectedState && targetFile.exists() && targetFile.length() > 0L)
                val existingBytes = if (canResume) targetFile.length() else 0L
                if (!canResume) {
                    try { outApk.delete(); tmpDelta.delete(); readyFile.delete() } catch (_: Throwable) {}
                    try { stateFile.writeText(expectedState) } catch (_: Throwable) {}
                }

                dl = existingBytes
                val initPct = if (tot > 0L && dl > 0L) ((dl * maxDlPct.toLong()) / tot).toInt().coerceIn(2, maxDlPct) else 2
                mainHandler.post {
                    if (dl > 0L) {
                        onProgress(initPct, "Resuming: ${formatSize(dl)} / ${formatSize(tot)}")
                    } else {
                        onProgress(2, "Downloading update (${formatSize(expectedSize)})...")
                    }
                }

                val url = if (useDelta) manifest.deltaUrl else manifest.fullApkUrl
                var c = openFollowingRedirects(url, connectMs = 10000, readMs = 28000, rangeStart = existingBytes)
                conn = c
                activeConn = c
                var code = c.responseCode

                var alreadyDone = false
                if (code == 416) {
                    c.disconnect()
                    activeConn = null
                    conn = null
                    if (expectedSize > 0L && existingBytes >= expectedSize) {
                        alreadyDone = true
                    } else {
                        try { targetFile.delete() } catch (_: Throwable) {}
                        dl = 0L
                        c = openFollowingRedirects(url, connectMs = 10000, readMs = 28000, rangeStart = 0L)
                        conn = c
                        activeConn = c
                        code = c.responseCode
                    }
                }

                if (!alreadyDone) {
                    if (code !in 200..299) {
                        mainHandler.post { onDone(false, "Download HTTP $code") }
                        return@execute
                    }
                    val appendMode = (code == 206 && existingBytes > 0L)
                    dl = if (appendMode) existingBytes else 0L
                    tot = when {
                        appendMode && c.contentLengthLong > 0L -> existingBytes + c.contentLengthLong
                        !appendMode && c.contentLengthLong > 0L -> c.contentLengthLong
                        else -> expectedSize
                    }

                    var lastEmit = 0L
                    val buf = ByteArray(64 * 1024)
                    FileOutputStream(targetFile, appendMode).use { fos ->
                        c.inputStream.use { inp ->
                            while (true) {
                                if (cancelRequested || pauseRequested || myGen != sessionGen.get()) break
                                val r = inp.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                                dl += r
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 150L) {
                                    lastEmit = now
                                    val p = if (tot > 0L) ((dl * maxDlPct.toLong()) / tot).toInt().coerceIn(2, maxDlPct) else 25
                                    mainHandler.post {
                                        onProgress(p, "${formatSize(dl)} / ${formatSize(tot)} • $p%")
                                    }
                                }
                            }
                            fos.flush()
                        }
                    }
                    try { c.disconnect() } catch (_: Throwable) {}
                    activeConn = null
                    conn = null
                }

                if (cancelRequested) {
                    clearOtaCache(appCtx)
                    mainHandler.post { onDone(false, "Cancelled") }
                    return@execute
                }
                if (myGen != sessionGen.get()) return@execute
                if (pauseRequested) {
                    val p = if (tot > 0L) ((dl * maxDlPct.toLong()) / tot).toInt().coerceIn(2, maxDlPct) else 25
                    mainHandler.post {
                        if (onPaused != null) onPaused(p, dl, tot) else onDone(false, "Paused")
                    }
                    return@execute
                }

                if (useDelta) {
                    mainHandler.post { onProgress(76, "Preparing update package...") }
                    val installedApk = File(appCtx.applicationInfo.sourceDir)
                    val libIndex = readZipLibIndex(installedApk)
                    val outDigest = MessageDigest.getInstance("SHA-256")

                    RandomAccessFile(installedApk, "r").use { raf ->
                        DataInputStream(BufferedInputStream(GZIPInputStream(BufferedInputStream(FileInputStream(tmpDelta), 65536)), 65536)).use { dis ->
                            val magic = ByteArray(4)
                            dis.readFully(magic)
                            if (String(magic, Charsets.US_ASCII) != "PTD1") {
                                mainHandler.post { onDone(false, "Invalid delta format") }
                                return@execute
                            }
                            val recCount = dis.readInt()
                            DigestOutputStream(FileOutputStream(outApk), outDigest).use { dos ->
                                val ioBuf = ByteArray(64 * 1024)
                                for (i in 0 until recCount) {
                                    if (cancelRequested) {
                                        clearOtaCache(appCtx)
                                        mainHandler.post { onDone(false, "Cancelled") }
                                        return@execute
                                    }
                                    if (myGen != sessionGen.get()) return@execute
                                    val op = dis.readUnsignedByte()
                                    if (op == 1) {
                                        var rem = dis.readInt()
                                        while (rem > 0) {
                                            val chunk = minOf(ioBuf.size, rem)
                                            dis.readFully(ioBuf, 0, chunk)
                                            dos.write(ioBuf, 0, chunk)
                                            rem -= chunk
                                        }
                                    } else if (op == 2) {
                                        val nameLen = dis.readUnsignedShort()
                                        val nameBytes = ByteArray(nameLen)
                                        dis.readFully(nameBytes)
                                        val entryName = String(nameBytes, Charsets.UTF_8)
                                        val expectedEntrySize = dis.readInt()
                                        val expectedHash = ByteArray(32)
                                        dis.readFully(expectedHash)

                                        val loc = libIndex[entryName]
                                            ?: throw IllegalStateException("Local library changed ($entryName)")
                                        if (loc.second != expectedEntrySize) {
                                            throw IllegalStateException("Local library size changed ($entryName)")
                                        }
                                        raf.seek(loc.first)
                                        val entryMd = MessageDigest.getInstance("SHA-256")
                                        var rem = expectedEntrySize
                                        while (rem > 0) {
                                            val r = raf.read(ioBuf, 0, minOf(ioBuf.size, rem))
                                            if (r <= 0) throw IllegalStateException("Unexpected EOF reading local APK")
                                            entryMd.update(ioBuf, 0, r)
                                            dos.write(ioBuf, 0, r)
                                            rem -= r
                                        }
                                        if (!entryMd.digest().contentEquals(expectedHash)) {
                                            throw IllegalStateException("Local library hash mismatch ($entryName)")
                                        }
                                    } else {
                                        throw IllegalStateException("Unknown delta op $op")
                                    }
                                    if (recCount > 0 && i % 2 == 0) {
                                        val pct = 76 + ((i + 1) * 20) / recCount
                                        mainHandler.post { onProgress(pct.coerceIn(76, 96), "Building update ($pct%)...") }
                                    }
                                }
                            }
                        }
                    }
                    try { tmpDelta.delete() } catch (_: Throwable) {}

                    val actualSha = bytesToHex(outDigest.digest())
                    if (manifest.targetSha256.isNotBlank() && !actualSha.equals(manifest.targetSha256, ignoreCase = true)) {
                        try { outApk.delete(); stateFile.delete() } catch (_: Throwable) {}
                        mainHandler.post { onDone(false, "SHA-256 verification failed") }
                        return@execute
                    }
                }

                if (!useDelta && manifest.targetSha256.isNotBlank()) {
                    mainHandler.post { onProgress(98, "Verifying update package...") }
                    val actualFullSha = fileSha256(outApk)
                    if (!actualFullSha.equals(manifest.targetSha256, ignoreCase = true)) {
                        try { outApk.delete(); stateFile.delete(); readyFile.delete() } catch (_: Throwable) {}
                        mainHandler.post { onDone(false, "Downloaded APK verification failed") }
                        return@execute
                    }
                }
                try {
                    readyFile.writeText(manifest.targetSha256.ifBlank { "build:${manifest.buildNumber}" })
                    stateFile.delete()
                } catch (_: Throwable) {}
                mainHandler.post {
                    onProgress(100, "Verified ✓ Opening installer...")
                    installApkFile(ctx, outApk)
                    onDone(true, null)
                }
            } catch (t: Throwable) {
                if (cancelRequested) {
                    clearOtaCache(appCtx)
                    mainHandler.post { onDone(false, "Cancelled") }
                } else if (myGen != sessionGen.get()) {
                    // Superseded by a newer download session; keep partial bytes untouched
                } else {
                    // NEVER wipe partial download on pause, network drop, or app switch! Preserve bytes for instant HTTP Range resume!
                    val savedLen = try { if (targetFile.exists()) targetFile.length() else dl } catch (_: Throwable) { dl }
                    val isHardPatchErr = t is IllegalStateException && (t.message?.contains("Local library", true) == true || t.message?.contains("delta", true) == true)
                    if (!isHardPatchErr && (pauseRequested || savedLen > 0L)) {
                        val p = if (tot > 0L) ((savedLen * maxDlPct.toLong()) / tot).toInt().coerceIn(2, maxDlPct) else 25
                        mainHandler.post {
                            if (onPaused != null) onPaused(p, savedLen, tot) else onDone(false, "Paused")
                        }
                    } else {
                        if (isHardPatchErr) clearOtaCache(appCtx)
                        mainHandler.post { onDone(false, t.message ?: t.javaClass.simpleName) }
                    }
                }
            } finally {
                activeConn = null
                try { conn?.disconnect() } catch (_: Throwable) {}
            }
        }
    }

    fun installApkFile(ctx: Context, apkFile: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                Toast.makeText(ctx, "Allow 'Install unknown apps' for PlayTube once, then tap Update again", Toast.LENGTH_LONG).show()
                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(permIntent)
                return
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
            installApkUri(ctx, uri)
        } catch (t: Throwable) {
            Toast.makeText(ctx, "Installer error: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun installApkUri(ctx: Context, apkUri: Uri) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                Toast.makeText(ctx, "Allow 'Install unknown apps' for PlayTube once", Toast.LENGTH_LONG).show()
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(ctx, "Cannot open APK installer: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        return when {
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
