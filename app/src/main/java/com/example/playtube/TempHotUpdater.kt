package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

data class HotClientProfile(
    val name: String,
    val version: String,
    val clientId: String,
    val userAgent: String
)

// Lightweight Live Hot-Patch Manager (Downloads ONLY ~1-5 KB ota_patch.json!)
object TempPatchManager {
    private const val PREF = "playtube_temp_hotpatch"
    private const val KEY_JSON = "patch_json"
    private const val KEY_VER = "patch_version"
    private const val KEY_BYTES = "patch_bytes"
    private const val KEY_UPDATED_AT = "patch_updated_at"
    private const val PATCH_URL = "https://raw.githubusercontent.com/zalavanraj716-dot/Playtube/main/ota_patch.json"

    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var cachedObj: JSONObject? = null
    @Volatile private var initialized: Boolean = false

    fun checkRemotePatchInfo(ctx: Context, onResult: (hasNew: Boolean, remoteVer: Int, bytes: Int, log: String) -> Unit) {
        val appCtx = ctx.applicationContext
        val localVer = appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_VER, 0)
        exec.execute {
            var conn: HttpURLConnection? = null
            try {
                val u = URL("$PATCH_URL?t=${System.currentTimeMillis() / 15000L}")
                conn = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000; readTimeout = 7000; useCaches = false
                    setRequestProperty("User-Agent", "PlayTube-PatchCheck/2.0")
                }
                if (conn.responseCode !in 200..299) {
                    mainHandler.post { onResult(false, localVer, 0, "") }
                    return@execute
                }
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val bytes = raw.toByteArray(Charsets.UTF_8).size
                val obj = JSONObject(raw)
                val rVer = obj.optInt("version", 0)
                val log = obj.optString("changelog", "Player & downloader hot-patch")
                mainHandler.post { onResult(rVer > localVer, rVer, bytes, log) }
            } catch (_: Throwable) {
                mainHandler.post { onResult(false, localVer, 0, "") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun init(ctx: Context) {
        if (initialized) return
        initialized = true
        try {
            val raw = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_JSON, null)
            if (!raw.isNullOrBlank()) cachedObj = JSONObject(raw)
        } catch (_: Throwable) {}
    }

    fun installedVersion(ctx: Context): Int =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_VER, 0)

    fun installedBytes(ctx: Context): Int =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_BYTES, 0)

    fun installedChangelog(ctx: Context): String {
        init(ctx)
        return cachedObj?.optString("changelog").orEmpty().ifBlank { "Built-in defaults active" }
    }

    fun getHotClientProfiles(): List<HotClientProfile> {
        val obj = cachedObj ?: return emptyList()
        val arr = obj.optJSONArray("innertubeProfiles") ?: return emptyList()
        val out = mutableListOf<HotClientProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            val ver = o.optString("version").trim()
            val cid = o.optString("clientId").trim()
            val ua = o.optString("userAgent").trim()
            if (name.isNotBlank() && ver.isNotBlank() && cid.isNotBlank() && ua.isNotBlank()) {
                out.add(HotClientProfile(name, ver, cid, ua))
            }
        }
        return out
    }

    fun buildWebHotPatchScript(): String {
        val obj = cachedObj ?: return ""
        val css = obj.optString("playerCss").trim()
        val js = obj.optString("playerJs").trim()
        if (css.isEmpty() && js.isEmpty()) return ""
        val sb = StringBuilder("(function(){try{")
        if (css.isNotEmpty()) {
            sb.append("var s=document.getElementById('pt-hotpatch-css');")
            sb.append("if(!s){s=document.createElement('style');s.id='pt-hotpatch-css';document.head.appendChild(s);}")
            sb.append("s.textContent=").append(JSONObject.quote(css)).append(";")
        }
        if (js.isNotEmpty()) sb.append(js)
        sb.append("}catch(e){}})();")
        return sb.toString()
    }

    fun resetPatch(ctx: Context) {
        cachedObj = null
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun fetchRemoteRaw(): Pair<String?, String?> {
        var conn: HttpURLConnection? = null
        return try {
            val urlWithBust = "$PATCH_URL?t=${System.currentTimeMillis() / 15000L}"
            val c = (URL(urlWithBust).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6500
                useCaches = false
                setRequestProperty("User-Agent", "PlayTube-TempUpdater")
                setRequestProperty("Cache-Control", "no-cache")
            }
            conn = c
            val code = c.responseCode
            if (code in 200..299) {
                c.inputStream.bufferedReader().use { it.readText() } to null
            } else {
                null to "HTTP $code"
            }
        } catch (t: Throwable) {
            null to t.javaClass.simpleName
        } finally {
            conn?.disconnect()
        }
    }

    fun checkPatchSilent(ctx: Context, onResult: (hasNew: Boolean) -> Unit) {
        val appCtx = ctx.applicationContext
        init(appCtx)
        exec.execute {
            val (raw, _) = fetchRemoteRaw()
            val hasNew = try {
                if (!raw.isNullOrBlank()) {
                    JSONObject(raw).optInt("patchVersion", 0) > installedVersion(appCtx)
                } else false
            } catch (_: Throwable) {
                false
            }
            mainHandler.post { onResult(hasNew) }
        }
    }

    fun applyRemotePatch(
        ctx: Context,
        onDone: (ok: Boolean, version: Int, bytes: Int, changelog: String, err: String?) -> Unit
    ) {
        val appCtx = ctx.applicationContext
        init(appCtx)
        exec.execute {
            val (raw, err) = fetchRemoteRaw()
            if (raw.isNullOrBlank()) {
                mainHandler.post { onDone(false, installedVersion(appCtx), 0, "", err ?: "No response") }
                return@execute
            }
            try {
                val obj = JSONObject(raw)
                val ver = obj.optInt("patchVersion", 1)
                val bytes = raw.toByteArray(Charsets.UTF_8).size
                val log = obj.optString("changelog").ifBlank { "Temporary patch v$ver applied" }
                val updatedAt = obj.optString("updatedAt")
                cachedObj = obj
                appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putString(KEY_JSON, raw)
                    .putInt(KEY_VER, ver)
                    .putInt(KEY_BYTES, bytes)
                    .putString(KEY_UPDATED_AT, updatedAt)
                    .apply()
                mainHandler.post { onDone(true, ver, bytes, log, null) }
            } catch (_: Throwable) {
                mainHandler.post { onDone(false, installedVersion(appCtx), 0, "", "Invalid patch format") }
            }
        }
    }

    fun formatKb(bytes: Int): String {
        if (bytes <= 0) return "0 KB"
        return if (bytes < 1024) "$bytes B" else String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    }

    fun updateIcon(sizePx: Int, color: Int): Drawable = object : Drawable() {
        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx
        override fun draw(c: Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
            val ox = b.left + (b.width() - s) / 2f
            val oy = b.top + (b.height() - s) / 2f
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = (s * 0.088f).coerceAtLeast(1.8f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val arc = RectF(ox + s * 0.16f, oy + s * 0.16f, ox + s * 0.84f, oy + s * 0.84f)
            c.drawArc(arc, -42f, 275f, false, sp)
            val ah = Path().apply {
                moveTo(ox + s * 0.72f, oy + s * 0.16f)
                lineTo(ox + s * 0.83f, oy + s * 0.28f)
                lineTo(ox + s * 0.68f, oy + s * 0.32f)
            }
            c.drawPath(ah, sp)
            val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
            val bolt = Path().apply {
                moveTo(ox + s * 0.54f, oy + s * 0.34f)
                lineTo(ox + s * 0.41f, oy + s * 0.53f)
                lineTo(ox + s * 0.50f, oy + s * 0.53f)
                lineTo(ox + s * 0.46f, oy + s * 0.68f)
                lineTo(ox + s * 0.59f, oy + s * 0.49f)
                lineTo(ox + s * 0.50f, oy + s * 0.49f)
                close()
            }
            c.drawPath(bolt, fp)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

// Top Bar Matte Circular Update Button (guaranteed touch-safe & lights up when Delta or Hot-Patch is ready!)
class TempUpdateBadgeButton(ctx: Context) : FrameLayout(ctx) {
    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val iconView: ImageView
    private val dotView: View

    init {
        isClickable = true
        isFocusable = true
        iconView = ImageView(ctx).apply {
            isClickable = false
            isFocusable = false
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dotView = View(ctx).apply {
            isClickable = false
            isFocusable = false
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#5B63F6"))
                setStroke(dp(1), Color.WHITE)
            }
            layoutParams = LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(5); marginEnd = dp(5)
            }
        }
        addView(iconView)
        addView(dotView)
        AppTheme.attachBounce(this)
        applyTheme()
    }

    fun spinIcon() = IconMicroAnim.spin360(iconView)

    fun setHasUpdate(has: Boolean) {
        dotView.visibility = if (has) View.VISIBLE else View.GONE
        if (has) IconMicroAnim.softPop(dotView)
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        background = NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(this, 3f, p.isDark)
        iconView.setImageDrawable(TempPatchManager.updateIcon(dp(18), p.textPrimary))
    }
}

// Clean Cloud Matte Bottom Sheet: Smart Delta APK Update (~2-4 MB!) + Live Hot-Patch (~2 KB) + Engine Patch (~2 MB)
object TempHotUpdater {
    fun show(ctx: Context, onPatchApplied: () -> Unit = {}) {
        if (ctx is android.app.Activity && (ctx.isFinishing || ctx.isDestroyed)) return
        TempPatchManager.init(ctx)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        var latestCheck: DeltaCheckResult? = null
        var busy = false

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = NeumorphStyle.raised(dp(28).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        // Header + Circular Matte Close (×)
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val hdrCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = "Smart Delta Update"
                textSize = 18f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
            addView(TextView(ctx).apply {
                text = "Downloads ONLY changed code • Saves ~90 MB"
                textSize = 11.5f; setTextColor(p.textSecondary)
            })
        }
        val btnClose = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(15), p.textPrimary))
            background = NeumorphStyle.oval(p.isDark)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this)
            setOnClickListener { dialog.dismiss() }
        }
        hdr.addView(hdrCol); hdr.addView(btnClose)
        root.addView(hdr)

        // Recessed Matte Live Status Card
        val statusCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.inset(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val statusTitle = TextView(ctx).apply {
            text = "Checking for small delta update..."
            textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
        }
        val statusDesc = TextView(ctx).apply {
            text = "Comparing your installed app with latest GitHub build..."
            textSize = 11.5f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        }
        val progBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(8) }
        }
        var hasNewLivePatch = false
        var livePatchVer = 0
        var livePatchBytes = 0
        var livePatchLog = ""
        val btnSmartUpdateNow = TextView(ctx).apply {
            text = "Update Now"
            textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(accent)
            }
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            AppTheme.attachBounce(this)
        }
        statusCard.addView(statusTitle); statusCard.addView(statusDesc); statusCard.addView(progBar); statusCard.addView(btnSmartUpdateNow)
        root.addView(statusCard)

        fun makeActionCard(title: String, subtitle: String, tag: String, iconDrawable: Drawable, onClick: () -> Unit): Triple<LinearLayout, TextView, TextView> {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(10), dp(13), dp(10))
                background = NeumorphStyle.raised(dp(17).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
                AppTheme.attachBounce(this)
                setOnClickListener { onClick() }
            }
            val iconBox = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(iconDrawable)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(NeumorphStyle.accentTintBg(p.isDark))
                }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(11) }
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            }
            val tTv = TextView(ctx).apply {
                text = title; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            }
            val sTv = TextView(ctx).apply {
                text = subtitle; textSize = 11f; setTextColor(p.textSecondary)
            }
            col.addView(tTv); col.addView(sTv)
            val tagTv = TextView(ctx).apply {
                text = tag; textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
            }
            row.addView(iconBox); row.addView(col); row.addView(tagTv)
            return Triple(row, sTv, tagTv)
        }

        // Card 1: Smart Delta App Update (~2-4 MB instead of ~95 MB!)
        lateinit var deltaSubTv: TextView
        lateinit var deltaTagTv: TextView
        val (cardDelta, dSub, dTag) = makeActionCard(
            title = "Smart Delta App Update",
            subtitle = "Checks changed Kotlin/UI code only",
            tag = "Check",
            iconDrawable = UiIcons.download(dp(18), accent)
        ) {
            if (busy) return@makeActionCard
            val res = latestCheck
            val m = res?.manifest
            if (m == null) {
                Toast.makeText(ctx, "Still checking or no delta release available yet", Toast.LENGTH_SHORT).show()
                return@makeActionCard
            }
            if (!res.hasUpdate) {
                Toast.makeText(ctx, "You already have Build #${m.buildNumber}!", Toast.LENGTH_SHORT).show()
                return@makeActionCard
            }
            busy = true
            progBar.visibility = View.VISIBLE
            progBar.isIndeterminate = false
            progBar.progress = 2
            val useDelta = res.canUseDelta
            statusTitle.text = if (useDelta) "Downloading Small Delta (${DeltaApkUpdater.formatSize(m.deltaSize)})" else "Native libs changed — Downloading Full APK"
            DeltaApkUpdater.downloadAndInstall(
                ctx = ctx,
                manifest = m,
                useDelta = useDelta,
                onProgress = { pct, msg ->
                    if (!dialog.isShowing) return@downloadAndInstall
                    progBar.progress = pct
                    statusDesc.text = msg
                },
                onDone = { ok, err ->
                    busy = false
                    if (!dialog.isShowing) return@downloadAndInstall
                    progBar.visibility = View.GONE
                    if (ok) {
                        statusTitle.text = "Update Ready ✓"
                        statusDesc.text = "Tap 'Update' in Android's installer popup."
                        onPatchApplied()
                    } else {
                        statusTitle.text = "Delta update failed"
                        statusDesc.text = err ?: "Try Full APK below."
                    }
                }
            )
        }
        deltaSubTv = dSub
        deltaTagTv = dTag

        // Card 2: Instant Live Hot-Patch (~2 KB — no reinstall!)
        val (cardLivePatch, _, _) = makeActionCard(
            title = "Live Hot-Patch",
            subtitle = "Instant player/downloader fixes (no install)",
            tag = "~2 KB",
            iconDrawable = TempPatchManager.updateIcon(dp(18), accent)
        ) {
            if (busy) return@makeActionCard
            busy = true
            progBar.visibility = View.VISIBLE
            progBar.isIndeterminate = true
            statusTitle.text = "Fetching live hot-patch..."
            TempPatchManager.applyRemotePatch(ctx) { ok, ver, bytes, log, err ->
                busy = false
                if (!dialog.isShowing) return@applyRemotePatch
                progBar.visibility = View.GONE
                if (ok) {
                    statusTitle.text = "Hot-Patch v$ver Applied (${TempPatchManager.formatKb(bytes)}) ✓"
                    statusDesc.text = log
                    onPatchApplied()
                    Toast.makeText(ctx, "Hot-Patch v$ver applied!", Toast.LENGTH_SHORT).show()
                } else {
                    statusTitle.text = "Hot-Patch failed ($err)"
                    statusDesc.text = "Check internet or repo visibility."
                }
            }
        }

        // Card 3: Download Engine Patch (~2 MB)
        val (cardEnginePatch, _, _) = makeActionCard(
            title = "Download Engine Patch",
            subtitle = "Refreshes yt-dlp extractor without APK",
            tag = "~2 MB",
            iconDrawable = ExtraIcons.refresh(dp(18), accent)
        ) {
            if (busy) return@makeActionCard
            busy = true
            progBar.visibility = View.VISIBLE
            progBar.isIndeterminate = true
            statusTitle.text = "Updating download engine (~2 MB)..."
            YtDlpEngine.updateManualAsync(ctx) { updated ->
                busy = false
                if (!dialog.isShowing) return@updateManualAsync
                progBar.visibility = View.GONE
                statusTitle.text = if (updated) "Engine Updated (~2 MB) ✓" else "Engine Already Up to Date ✓"
                statusDesc.text = if (updated) "Saved ~90 MB by updating only the extractor." else "Already on latest extractor."
                Toast.makeText(ctx, statusTitle.text, Toast.LENGTH_SHORT).show()
            }
        }

        root.addView(cardDelta)
        root.addView(cardLivePatch)
        root.addView(cardEnginePatch)

        // Bottom row: Reset Patch | Full APK Fallback
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
        }
        val btnReset = TextView(ctx).apply {
            text = "Reset Patch"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.45f).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                TempPatchManager.resetPatch(ctx)
                statusTitle.text = "Temporary hot-patch cleared"
                statusDesc.text = "Reverted to built-in app defaults."
                onPatchApplied()
            }
        }
        val btnFullApk = TextView(ctx).apply {
            text = "Full APK Fallback"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.55f)
            AppTheme.attachBounce(this)
            setOnClickListener {
                if (busy) return@setOnClickListener
                val m = latestCheck?.manifest
                if (m == null) {
                    Toast.makeText(ctx, "No release found yet", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                busy = true
                progBar.visibility = View.VISIBLE
                progBar.isIndeterminate = false
                progBar.progress = 2
                statusTitle.text = "Downloading Full APK (${DeltaApkUpdater.formatSize(m.fullApkSize)})"
                DeltaApkUpdater.downloadAndInstall(
                    ctx = ctx,
                    manifest = m,
                    useDelta = false,
                    onProgress = { pct, msg ->
                        if (!dialog.isShowing) return@downloadAndInstall
                        progBar.progress = pct
                        statusDesc.text = msg
                    },
                    onDone = { ok, err ->
                        busy = false
                        if (!dialog.isShowing) return@downloadAndInstall
                        progBar.visibility = View.GONE
                        statusTitle.text = if (ok) "Full APK Ready ✓" else "Download failed"
                        statusDesc.text = if (ok) "Tap 'Update' in Android's installer." else (err ?: "Check internet")
                    }
                )
            }
        }
        bottomRow.addView(btnReset); bottomRow.addView(btnFullApk)
        root.addView(bottomRow)

        fun refreshUnifiedUpdateUi() {
            if (!dialog.isShowing) return
            val res = latestCheck
            val m = res?.manifest
            if (res == null) return
            progBar.visibility = View.GONE
            if (m == null) {
                if (hasNewLivePatch) {
                    statusTitle.text = "Live Hot-Patch v$livePatchVer Available (${TempPatchManager.formatKb(livePatchBytes)})"
                    statusDesc.text = livePatchLog
                    btnSmartUpdateNow.text = "Install Small Patch (${TempPatchManager.formatKb(livePatchBytes)})"
                    btnSmartUpdateNow.visibility = View.VISIBLE
                } else {
                    statusTitle.text = "Update Check: ${res.error ?: "Not ready"}"
                    statusDesc.text = "Tap Live Hot-Patch or try again shortly."
                    btnSmartUpdateNow.visibility = View.GONE
                }
                deltaTagTv.text = "Wait"
            } else if (!res.hasUpdate) {
                deltaSubTv.text = "Already on latest Build #${m.buildNumber}"
                deltaTagTv.text = "Latest ✓"
                if (hasNewLivePatch) {
                    statusTitle.text = "Small Hot-Patch v$livePatchVer Available!"
                    statusDesc.text = "$livePatchLog (${TempPatchManager.formatKb(livePatchBytes)})"
                    btnSmartUpdateNow.text = "Apply Small Patch (${TempPatchManager.formatKb(livePatchBytes)})"
                    btnSmartUpdateNow.visibility = View.VISIBLE
                } else {
                    statusTitle.text = "Up to Date (Build #${m.buildNumber}) ✓"
                    statusDesc.text = "${m.changelog} • Built ${m.builtAt}"
                    btnSmartUpdateNow.visibility = View.GONE
                }
            } else if (res.canUseDelta) {
                val dSz = DeltaApkUpdater.formatSize(m.deltaSize)
                val fSz = DeltaApkUpdater.formatSize(m.fullApkSize)
                val sv = DeltaApkUpdater.formatSize(m.savedBytes)
                statusTitle.text = "Small Update Available: Build #${m.buildNumber} ($dSz)"
                statusDesc.text = "${m.changelog}\nSaves $sv (vs $fSz full APK)" +
                    if (hasNewLivePatch) "\n+ Live Hot-Patch v$livePatchVer ready" else ""
                deltaSubTv.text = "Small Delta Build #${m.buildNumber} ($dSz)"
                deltaTagTv.text = dSz
                btnSmartUpdateNow.text = "Update Now • Small ($dSz)"
                btnSmartUpdateNow.visibility = View.VISIBLE
            } else {
                val fSz = DeltaApkUpdater.formatSize(m.fullApkSize)
                val why = res.mismatchReason?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                statusTitle.text = "Full Update Available: Build #${m.buildNumber} ($fSz)"
                statusDesc.text = "${m.changelog}\nFull APK needed once$why — next updates will be ~2-5 MB."
                deltaSubTv.text = "Full Update Build #${m.buildNumber} ($fSz)"
                deltaTagTv.text = fSz
                btnSmartUpdateNow.text = "Update Now • Full ($fSz)"
                btnSmartUpdateNow.visibility = View.VISIBLE
            }
        }

        btnSmartUpdateNow.setOnClickListener {
            if (busy) return@setOnClickListener
            val res = latestCheck
            val m = res?.manifest
            if (res != null && res.hasUpdate && m != null) {
                cardDelta.performClick()
            } else if (hasNewLivePatch) {
                cardLivePatch.performClick()
            }
        }

        // Immediately check BOTH App Update (Small Delta / Full) AND ~2 KB Live Hot-Patch
        TempPatchManager.checkRemotePatchInfo(ctx) { hasNew, rVer, bytes, log ->
            hasNewLivePatch = hasNew
            livePatchVer = rVer
            livePatchBytes = bytes
            livePatchLog = log
            refreshUnifiedUpdateUi()
        }
        DeltaApkUpdater.checkUpdate(ctx) { res ->
            latestCheck = res
            refreshUnifiedUpdateUi()
        }

        root.translationY = dp(40).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.show()
        root.animate().translationY(0f).alpha(1f).setDuration(220L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}
