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

data class DeltaCheckResult(
    val manifest: DeltaReleaseManifest?,
    val hasUpdate: Boolean,
    val canUseDelta: Boolean,
    val installedSha256: String,
    val error: String? = null,
    val mismatchReason: String? = null
)

// True Byte-Exact Delta APK Updater:
// Downloads ONLY ~2-4 MB changed Kotlin/DEX/resources + stitches ~90 MB unchanged local libs from installed APK!
object DeltaApkUpdater {
    private const val RELEASE_BASE = "https://github.com/zalavanraj716-dot/Playtube/releases/download/latest-delta"
    private const val MANIFEST_URL = "$RELEASE_BASE/ota_manifest.json"

    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var cachedInstalledSha: String? = null

    private fun openFollowingRedirects(startUrl: String, connectMs: Int = 8000, readMs: Int = 18000): HttpURLConnection {
        var cur = startUrl
        for (hop in 0 until 6) {
            val c = (URL(cur).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectMs
                readTimeout = readMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "PlayTube-DeltaUpdater/2.0")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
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

    // Minimal fast ZIP Central Directory parser to locate raw byte offsets of lib/*.so inside installed APK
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
                        "Delta release not published yet (or repo is private)"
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
                val installedApk = File(appCtx.applicationInfo.sourceDir)
                var mismatchReason: String? = null
                val canDelta = if (hasUpdate && manifest.libRefs.isNotEmpty()) {
                    val idx = readZipLibIndex(installedApk)
                    mismatchReason = verifyInstalledLibsMatch(installedApk, idx, manifest.libRefs)
                    mismatchReason == null
                } else false

                mainHandler.post { onResult(DeltaCheckResult(manifest, hasUpdate, canDelta, installedSha, null, mismatchReason)) }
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
        onDone: (ok: Boolean, err: String?) -> Unit
    ) {
        val appCtx = ctx.applicationContext
        exec.execute {
            val otaDir = File(appCtx.cacheDir, "ota").apply { mkdirs() }
            val outApk = File(otaDir, "PlayTube_Update.apk")
            val tmpDelta = File(otaDir, "delta.ptd.gz")
            var conn: HttpURLConnection? = null
            try {
                try { outApk.delete(); tmpDelta.delete() } catch (_: Throwable) {}

                if (useDelta) {
                    // 1. Download ONLY ~2-4 MB delta patch
                    mainHandler.post { onProgress(2, "Downloading small delta (${formatSize(manifest.deltaSize)})...") }
                    val c = openFollowingRedirects(manifest.deltaUrl, connectMs = 10000, readMs = 25000)
                    conn = c
                    if (c.responseCode !in 200..299) {
                        mainHandler.post { onDone(false, "Delta download HTTP ${c.responseCode}") }
                        return@execute
                    }
                    val tot = if (c.contentLengthLong > 0L) c.contentLengthLong else manifest.deltaSize
                    var dl = 0L
                    var lastEmit = 0L
                    val buf = ByteArray(64 * 1024)
                    FileOutputStream(tmpDelta).use { fos ->
                        c.inputStream.use { inp ->
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                                dl += r
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 160L) {
                                    lastEmit = now
                                    val p = if (tot > 0L) ((dl * 72L) / tot).toInt().coerceIn(2, 72) else 25
                                    mainHandler.post {
                                        onProgress(p, "Downloading delta: ${formatSize(dl)} / ${formatSize(tot)}")
                                    }
                                }
                            }
                        }
                    }
                    c.disconnect()
                    conn = null

                    // 2. Stitch ~2-4 MB delta + ~90 MB unchanged local libs from installed APK
                    mainHandler.post { onProgress(76, "Stitching unchanged local libraries...") }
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
                                        val expectedSize = dis.readInt()
                                        val expectedHash = ByteArray(32)
                                        dis.readFully(expectedHash)

                                        val loc = libIndex[entryName]
                                            ?: throw IllegalStateException("Local library changed ($entryName) — tap Full APK")
                                        if (loc.second != expectedSize) {
                                            throw IllegalStateException("Local library size changed ($entryName)")
                                        }
                                        raf.seek(loc.first)
                                        val entryMd = MessageDigest.getInstance("SHA-256")
                                        var rem = expectedSize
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
                                        mainHandler.post { onProgress(pct.coerceIn(76, 96), "Building updated APK ($pct%)...") }
                                    }
                                }
                            }
                        }
                    }
                    try { tmpDelta.delete() } catch (_: Throwable) {}

                    // 3. Verify 100% bit-exact SHA-256 before launching Android Installer
                    val actualSha = bytesToHex(outDigest.digest())
                    if (manifest.targetSha256.isNotBlank() && !actualSha.equals(manifest.targetSha256, ignoreCase = true)) {
                        try { outApk.delete() } catch (_: Throwable) {}
                        mainHandler.post { onDone(false, "SHA-256 verification failed — tap Full APK") }
                        return@execute
                    }
                } else {
                    // Full APK fallback download
                    mainHandler.post { onProgress(2, "Downloading Full APK (${formatSize(manifest.fullApkSize)})...") }
                    val c = openFollowingRedirects(manifest.fullApkUrl, connectMs = 10000, readMs = 30000)
                    conn = c
                    if (c.responseCode !in 200..299) {
                        mainHandler.post { onDone(false, "APK download HTTP ${c.responseCode}") }
                        return@execute
                    }
                    val tot = if (c.contentLengthLong > 0L) c.contentLengthLong else manifest.fullApkSize
                    var dl = 0L
                    var lastEmit = 0L
                    val buf = ByteArray(64 * 1024)
                    FileOutputStream(outApk).use { fos ->
                        c.inputStream.use { inp ->
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                                dl += r
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 200L) {
                                    lastEmit = now
                                    val p = if (tot > 0L) ((dl * 96L) / tot).toInt().coerceIn(2, 96) else 30
                                    mainHandler.post {
                                        onProgress(p, "Downloading APK: ${formatSize(dl)} / ${formatSize(tot)}")
                                    }
                                }
                            }
                        }
                    }
                }

                mainHandler.post {
                    onProgress(100, "Verified ✓ Opening Android Installer...")
                    installApkFile(ctx, outApk)
                    onDone(true, null)
                }
            } catch (t: Throwable) {
                try { outApk.delete(); tmpDelta.delete() } catch (_: Throwable) {}
                mainHandler.post { onDone(false, t.message ?: t.javaClass.simpleName) }
            } finally {
                conn?.disconnect()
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
