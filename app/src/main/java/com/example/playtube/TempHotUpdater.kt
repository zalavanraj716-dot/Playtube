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
                val rVer = obj.optInt("patchVersion", obj.optInt("version", 0))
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
                setColor(Color.parseColor("#0A84FF"))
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
    private enum class UiState { CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, PAUSED, READY, ERROR }

    private fun makeMediaGlyph(sizePx: Int, color: Int, isPause: Boolean): Drawable {
        return object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(canvas: Canvas) {
                val w = bounds.width().takeIf { it > 0 }?.toFloat() ?: sizePx.toFloat()
                val h = bounds.height().takeIf { it > 0 }?.toFloat() ?: sizePx.toFloat()
                val ox = bounds.left.toFloat()
                val oy = bounds.top.toFloat()
                if (isPause) {
                    val barW = w * 0.24f
                    val barH = h * 0.68f
                    val top = oy + (h - barH) / 2f
                    val r = barW * 0.42f
                    canvas.drawRoundRect(RectF(ox + w * 0.20f, top, ox + w * 0.20f + barW, top + barH), r, r, paint)
                    canvas.drawRoundRect(RectF(ox + w * 0.56f, top, ox + w * 0.56f + barW, top + barH), r, r, paint)
                } else {
                    val path = Path().apply {
                        moveTo(ox + w * 0.24f, oy + h * 0.16f)
                        lineTo(ox + w * 0.84f, oy + h * 0.50f)
                        lineTo(ox + w * 0.24f, oy + h * 0.84f)
                        close()
                    }
                    canvas.drawPath(path, paint)
                }
            }
            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    fun show(ctx: Context, onPatchApplied: () -> Unit = {}) {
        if (ctx is android.app.Activity && (ctx.isFinishing || ctx.isDestroyed)) return
        TempPatchManager.init(ctx)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        var latestCheck: DeltaCheckResult? = null
        var uiState = UiState.CHECKING
        var forceFullApk = false

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(28).toFloat(), dp(1), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))

        // Clean Header
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val hdrCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hdrTitle = TextView(ctx).apply {
            text = "App Update"
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        }
        val hdrSub = TextView(ctx).apply {
            text = "Checking latest PlayTube build..."
            textSize = 12f
            setTextColor(p.textSecondary)
        }
        hdrCol.addView(hdrTitle)
        hdrCol.addView(hdrSub)

        val btnClose = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(15), p.textPrimary))
            background = NeumorphStyle.oval(p.isDark)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this)
            TouchSoundEngine.tagSound(this, TouchSoundEngine.SoundType.TOGGLE_OFF)
            setOnClickListener { dialog.dismiss() }
        }
        hdr.addView(hdrCol)
        hdr.addView(btnClose)
        root.addView(hdr)

        // Single Clean Status & Progress Card
        val statusCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = NeumorphStyle.inset(dp(18).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val statusTitle = TextView(ctx).apply {
            text = "Checking for updates..."
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accent)
        }
        val statusDesc = TextView(ctx).apply {
            text = "Comparing your installed app with the latest release."
            textSize = 12f
            setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
        }
        val progBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(10)
            ).apply { topMargin = dp(12) }
        }
        statusCard.addView(statusTitle)
        statusCard.addView(statusDesc)
        statusCard.addView(progBar)
        root.addView(statusCard)

        // Clean Control Row: Primary (Update / Pause / Resume) + Optional Cancel
        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val mainBtnIcon = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        }
        val mainBtnLabel = TextView(ctx).apply {
            text = "Checking..."
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val btnMainAction = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(46)
            setPadding(dp(18), dp(11), dp(18), dp(11))
            background = OriginalButtonEngine.accentButton(dp(16).toFloat(), accent, p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(mainBtnIcon)
            addView(mainBtnLabel)
            AppTheme.attachBounce(this)
            TouchSoundEngine.tagSound(this, TouchSoundEngine.SoundType.PLAY_PAUSE)
        }

        val btnCancel = TextView(ctx).apply {
            text = "Cancel"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            minimumHeight = dp(46)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
            AppTheme.attachBounce(this)
            TouchSoundEngine.tagSound(this, TouchSoundEngine.SoundType.TOGGLE_OFF)
        }

        actionRow.addView(btnMainAction)
        actionRow.addView(btnCancel)
        root.addView(actionRow)

        fun renderButtons() {
            if (!dialog.isShowing) return
            val res = latestCheck
            val m = res?.manifest
            val useDelta = (res?.canUseDelta == true) && !forceFullApk
            val sizeLabel = if (m != null) {
                DeltaApkUpdater.formatSize(if (useDelta) m.deltaSize else m.fullApkSize)
            } else ""

            when (uiState) {
                UiState.CHECKING -> {
                    progBar.visibility = View.VISIBLE
                    progBar.isIndeterminate = true
                    btnMainAction.visibility = View.GONE
                    btnCancel.visibility = View.GONE
                }
                UiState.UP_TO_DATE -> {
                    progBar.visibility = View.GONE
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.GONE
                    btnMainAction.background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
                    mainBtnLabel.setTextColor(p.textPrimary)
                    mainBtnIcon.setImageDrawable(ExtraIcons.refresh(dp(16), p.textPrimary))
                    mainBtnLabel.text = "Check Again"
                }
                UiState.AVAILABLE -> {
                    progBar.visibility = View.GONE
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.GONE
                    btnMainAction.background = OriginalButtonEngine.accentButton(dp(16).toFloat(), accent, p.isDark)
                    mainBtnLabel.setTextColor(Color.WHITE)
                    mainBtnIcon.setImageDrawable(UiIcons.download(dp(17), Color.WHITE))
                    mainBtnLabel.text = if (sizeLabel.isNotBlank()) "Update Now ($sizeLabel)" else "Update Now"
                }
                UiState.DOWNLOADING -> {
                    progBar.visibility = View.VISIBLE
                    progBar.isIndeterminate = false
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.VISIBLE
                    btnMainAction.background = OriginalButtonEngine.accentButton(dp(16).toFloat(), accent, p.isDark)
                    mainBtnLabel.setTextColor(Color.WHITE)
                    mainBtnIcon.setImageDrawable(makeMediaGlyph(dp(16), Color.WHITE, isPause = true))
                    mainBtnLabel.text = "Pause"
                }
                UiState.PAUSED -> {
                    progBar.visibility = View.VISIBLE
                    progBar.isIndeterminate = false
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.VISIBLE
                    btnMainAction.background = OriginalButtonEngine.accentButton(dp(16).toFloat(), accent, p.isDark)
                    mainBtnLabel.setTextColor(Color.WHITE)
                    mainBtnIcon.setImageDrawable(makeMediaGlyph(dp(16), Color.WHITE, isPause = false))
                    mainBtnLabel.text = "Resume"
                }
                UiState.READY -> {
                    progBar.visibility = View.GONE
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.GONE
                    btnMainAction.background = OriginalButtonEngine.accentButton(dp(16).toFloat(), Color.parseColor("#34C759"), p.isDark)
                    mainBtnLabel.setTextColor(Color.WHITE)
                    mainBtnIcon.setImageDrawable(UiIcons.download(dp(17), Color.WHITE))
                    mainBtnLabel.text = "Install Now"
                }
                UiState.ERROR -> {
                    progBar.visibility = View.GONE
                    btnMainAction.visibility = View.VISIBLE
                    btnCancel.visibility = View.GONE
                    btnMainAction.background = OriginalButtonEngine.accentButton(dp(16).toFloat(), accent, p.isDark)
                    mainBtnLabel.setTextColor(Color.WHITE)
                    mainBtnIcon.setImageDrawable(ExtraIcons.refresh(dp(16), Color.WHITE))
                    mainBtnLabel.text = "Retry"
                }
            }
        }

        fun runUpdateCheck() {
            uiState = UiState.CHECKING
            forceFullApk = false
            hdrSub.text = "Checking latest PlayTube build..."
            statusTitle.text = "Checking for updates..."
            statusDesc.text = "Comparing your installed app with the latest release."
            renderButtons()

            DeltaApkUpdater.checkUpdate(ctx) { res ->
                latestCheck = res
                if (!dialog.isShowing) return@checkUpdate
                val m = res.manifest
                when {
                    m == null -> {
                        val offlineApk = DeltaApkUpdater.getAnyReadyApkOffline(ctx)
                        if (offlineApk != null) {
                            uiState = UiState.READY
                            hdrSub.text = "Saved offline on device"
                            statusTitle.text = "Downloaded & Ready ✓"
                            statusDesc.text = "Offline mode: Tap 'Install Now' — no internet or re-download needed!"
                        } else {
                            uiState = UiState.ERROR
                            hdrSub.text = "Connection issue"
                            statusTitle.text = "Could not check update"
                            statusDesc.text = res.error ?: "Please check your internet and tap Retry."
                        }
                    }
                    !res.hasUpdate -> {
                        uiState = UiState.UP_TO_DATE
                        hdrSub.text = "Installed: Build #${m.buildNumber}"
                        statusTitle.text = "Up to Date ✓"
                        statusDesc.text = "${m.changelog} • ${m.builtAt}"
                    }
                    res.isDownloadedReady -> {
                        uiState = UiState.READY
                        hdrSub.text = "Build #${m.buildNumber} • Saved on device"
                        statusTitle.text = "Downloaded & Ready ✓"
                        statusDesc.text = "Already downloaded. Tap 'Install Now' — no re-download needed."
                    }
                    res.partial != null -> {
                        val pt = res.partial
                        forceFullApk = !pt.useDelta
                        uiState = UiState.PAUSED
                        progBar.progress = pt.percent
                        hdrSub.text = "Build #${m.buildNumber} • Saved ${DeltaApkUpdater.formatSize(pt.downloadedBytes)}"
                        statusTitle.text = "Resume Saved Download (${pt.percent}%)"
                        statusDesc.text = "${DeltaApkUpdater.formatSize(pt.downloadedBytes)} / ${DeltaApkUpdater.formatSize(pt.totalBytes)} saved — Tap Resume to continue without restarting."
                    }
                    else -> {
                        uiState = UiState.AVAILABLE
                        val sz = DeltaApkUpdater.formatSize(if (res.canUseDelta) m.deltaSize else m.fullApkSize)
                        hdrSub.text = "Build #${m.buildNumber} • $sz"
                        statusTitle.text = "Update Available (Build #${m.buildNumber})"
                        statusDesc.text = m.changelog
                    }
                }
                renderButtons()
            }
        }

        fun startOrResumeDownload() {
            val res = latestCheck ?: return
            val m = res.manifest ?: return
            val useDelta = res.canUseDelta && !forceFullApk
            val sz = DeltaApkUpdater.formatSize(if (useDelta) m.deltaSize else m.fullApkSize)

            uiState = UiState.DOWNLOADING
            statusTitle.text = "Downloading Update ($sz)..."
            if (progBar.progress < 2) progBar.progress = 2
            renderButtons()

            DeltaApkUpdater.downloadAndInstall(
                ctx = ctx,
                manifest = m,
                useDelta = useDelta,
                onProgress = { pct, msg ->
                    if (!dialog.isShowing || uiState != UiState.DOWNLOADING) return@downloadAndInstall
                    progBar.progress = pct
                    statusDesc.text = msg
                },
                onPaused = { pct, dlBytes, totBytes ->
                    if (!dialog.isShowing) return@downloadAndInstall
                    uiState = UiState.PAUSED
                    progBar.progress = pct
                    statusTitle.text = "Download Paused"
                    statusDesc.text = "${DeltaApkUpdater.formatSize(dlBytes)} / ${DeltaApkUpdater.formatSize(totBytes)} • Tap Resume to continue"
                    renderButtons()
                },
                onDone = { ok, err ->
                    if (!dialog.isShowing) return@downloadAndInstall
                    if (ok) {
                        uiState = UiState.READY
                        statusTitle.text = "Downloaded & Ready ✓"
                        statusDesc.text = "Tap 'Update' in Android installer. If it closes, tap 'Install Now' — no re-download!"
                        onPatchApplied()
                        renderButtons()
                    } else if (err == "Cancelled") {
                        uiState = UiState.AVAILABLE
                        progBar.progress = 0
                        statusTitle.text = "Update Available (Build #${m.buildNumber})"
                        statusDesc.text = "Download cancelled. Tap Update Now to start again."
                        renderButtons()
                    } else if (useDelta && !forceFullApk && err != null && (err.contains("Local library", true) || err.contains("delta", true) || err.contains("SHA-256", true))) {
                        // Fallback to Full APK ONLY if delta couldn't patch, never on network disconnect!
                        forceFullApk = true
                        startOrResumeDownload()
                    } else {
                        uiState = UiState.ERROR
                        statusTitle.text = "Update Failed"
                        statusDesc.text = err ?: "Check internet connection and tap Retry."
                        renderButtons()
                    }
                }
            )
        }

        btnMainAction.setOnClickListener {
            when (uiState) {
                UiState.READY -> {
                    val m = latestCheck?.manifest
                    val offlineApk = DeltaApkUpdater.getAnyReadyApkOffline(ctx)
                    if (m != null && DeltaApkUpdater.installReadyApk(ctx, m)) {
                        statusDesc.text = "Opening Android installer... (already downloaded)"
                    } else if (offlineApk != null) {
                        DeltaApkUpdater.installApkFile(ctx, offlineApk)
                        statusDesc.text = "Opening Android installer (saved offline)..."
                    } else {
                        startOrResumeDownload()
                    }
                }
                UiState.AVAILABLE, UiState.PAUSED -> startOrResumeDownload()
                UiState.DOWNLOADING -> {
                    statusTitle.text = "Pausing..."
                    DeltaApkUpdater.pauseDownload()
                }
                UiState.UP_TO_DATE -> runUpdateCheck()
                UiState.ERROR -> {
                    if (latestCheck?.hasUpdate == true && latestCheck?.manifest != null) {
                        startOrResumeDownload()
                    } else {
                        runUpdateCheck()
                    }
                }
                UiState.CHECKING -> Unit
            }
        }

        btnCancel.setOnClickListener {
            DeltaApkUpdater.cancelDownload(ctx)
            val m = latestCheck?.manifest
            uiState = if (m != null) UiState.AVAILABLE else UiState.ERROR
            progBar.progress = 0
            statusTitle.text = if (m != null) "Update Available (Build #${m.buildNumber})" else "Cancelled"
            statusDesc.text = "Download cancelled."
            renderButtons()
        }

        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener {
            if (uiState == UiState.DOWNLOADING) {
                DeltaApkUpdater.pauseDownload()
            }
        }

        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.showSafe()
        runUpdateCheck()
    }
}
