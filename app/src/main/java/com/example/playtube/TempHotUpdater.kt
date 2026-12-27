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

// Lightweight Live Hot-Patch Manager (Downloads ONLY ~1-5 KB ota_patch.json or ~2 MB yt-dlp engine!)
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

    // Safe JS injection payload for live WebView player hot-fixes (returns "" when no override is set)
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
        if (js.isNotEmpty()) {
            sb.append(js)
        }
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
                val txt = c.inputStream.bufferedReader().use { it.readText() }
                txt to null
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
                    val obj = JSONObject(raw)
                    obj.optInt("patchVersion", 0) > installedVersion(appCtx)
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
            } catch (t: Throwable) {
                mainHandler.post { onDone(false, installedVersion(appCtx), 0, "", "Invalid patch format") }
            }
        }
    }

    fun formatKb(bytes: Int): String {
        if (bytes <= 0) return "0 KB"
        return if (bytes < 1024) "$bytes B" else String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    }

    // Crisp minimal bolt-inside-arrow icon matching UiIcons 0.088f stroke weight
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
            // Arrow head at top-right of arc
            val ah = Path().apply {
                moveTo(ox + s * 0.72f, oy + s * 0.16f)
                lineTo(ox + s * 0.83f, oy + s * 0.28f)
                lineTo(ox + s * 0.68f, oy + s * 0.32f)
            }
            c.drawPath(ah, sp)
            // Tiny lightning spark in center signifying fast delta hot-patch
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

// Top Bar Matte Circular Temporary Update Button with live indicator dot
class TempUpdateBadgeButton(ctx: Context) : FrameLayout(ctx) {
    private fun dp(v: Int) = AppTheme.dp(context, v)
    private val iconView: ImageView
    private val dotView: View

    init {
        iconView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dotView = View(ctx).apply {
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

// Clean Cloud Matte Bottom Sheet for Temporary Delta Updates (KB Hot-Patch + ~2 MB Engine + Optional Core APK)
object TempHotUpdater {
    private val exec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun show(ctx: Context, onPatchApplied: () -> Unit = {}) {
        TempPatchManager.init(ctx)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val accent = NeumorphStyle.accentColor(p.isDark)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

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
                text = "Temporary Update"
                textSize = 18f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
            addView(TextView(ctx).apply {
                text = "Updates only changed parts • Saves ~90 MB"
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

        // Recessed Matte Status Card
        val statusCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.inset(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val verNow = TempPatchManager.installedVersion(ctx)
        val bytesNow = TempPatchManager.installedBytes(ctx)
        val statusTitle = TextView(ctx).apply {
            text = if (verNow > 0) "Active Patch: v$verNow (${TempPatchManager.formatKb(bytesNow)})" else "Built-in Version (No temp patch applied yet)"
            textSize = 12.5f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
        }
        val statusDesc = TextView(ctx).apply {
            text = TempPatchManager.installedChangelog(ctx)
            textSize = 11.5f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        }
        val progBar = ProgressBar(ctx).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL }
        }
        statusCard.addView(statusTitle); statusCard.addView(statusDesc); statusCard.addView(progBar)
        root.addView(statusCard)

        // Option 1: Live Delta Hot-Patch (~1-5 KB, instant, NO APK reinstall!)
        fun makeActionCard(title: String, subtitle: String, tag: String, iconDrawable: Drawable, onClick: () -> Unit): LinearLayout {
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
                addView(TextView(ctx).apply {
                    text = title; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                })
                addView(TextView(ctx).apply {
                    text = subtitle; textSize = 11f; setTextColor(p.textSecondary)
                })
            }
            val tagTv = TextView(ctx).apply {
                text = tag; textSize = 11.5f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
            }
            row.addView(iconBox); row.addView(col); row.addView(tagTv)
            return row
        }

        val cardLivePatch = makeActionCard(
            title = "Live Hot-Patch",
            subtitle = "Player fixes, Turbo profiles & UI tweaks",
            tag = "~2 KB",
            iconDrawable = TempPatchManager.updateIcon(dp(18), accent)
        ) {
            progBar.visibility = View.VISIBLE
            statusTitle.text = "Fetching temporary patch..."
            statusDesc.text = "Checking only changed configs from GitHub..."
            TempPatchManager.applyRemotePatch(ctx) { ok, ver, bytes, log, err ->
                if (!dialog.isShowing) return@applyRemotePatch
                progBar.visibility = View.GONE
                if (ok) {
                    statusTitle.text = "Applied Patch v$ver (${TempPatchManager.formatKb(bytes)}) ✓"
                    statusDesc.text = log
                    onPatchApplied()
                    Toast.makeText(ctx, "Temporary update v$ver applied (${TempPatchManager.formatKb(bytes)})!", Toast.LENGTH_SHORT).show()
                } else {
                    statusTitle.text = "Patch check failed ($err)"
                    statusDesc.text = "Check internet or use Download Engine Patch below."
                }
            }
        }

        val cardEnginePatch = makeActionCard(
            title = "Download Engine Patch",
            subtitle = "Fixes YouTube / Instagram speed without APK",
            tag = "~2 MB",
            iconDrawable = ExtraIcons.refresh(dp(18), accent)
        ) {
            progBar.visibility = View.VISIBLE
            statusTitle.text = "Updating download engine..."
            statusDesc.text = "Downloading only ~2 MB extractor patch..."
            YtDlpEngine.updateManualAsync(ctx) { updated ->
                if (!dialog.isShowing) return@updateManualAsync
                progBar.visibility = View.GONE
                statusTitle.text = if (updated) "Engine Updated (~2 MB) ✓" else "Engine Already Up to Date ✓"
                statusDesc.text = if (updated) "Download engine refreshed without reinstalling APK." else "You already have the latest download engine."
                Toast.makeText(ctx, statusTitle.text, Toast.LENGTH_SHORT).show()
            }
        }

        root.addView(cardLivePatch)
        root.addView(cardEnginePatch)

        // Bottom row: Reset Temp Patch | Check Core APK (only when needed)
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
        }
        val btnReset = TextView(ctx).apply {
            text = "Reset Patch"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                TempPatchManager.resetPatch(ctx)
                statusTitle.text = "Temporary patch cleared"
                statusDesc.text = "Reverted cleanly to built-in app defaults."
                onPatchApplied()
                Toast.makeText(ctx, "Temporary patch reset", Toast.LENGTH_SHORT).show()
            }
        }
        val btnCoreApk = TextView(ctx).apply {
            text = "Check Core APK"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f)
            AppTheme.attachBounce(this)
            setOnClickListener {
                progBar.visibility = View.VISIBLE
                statusTitle.text = "Checking Core APK release..."
                exec.execute {
                    var msg = "No newer Core APK release posted yet."
                    var apkUrl = ""
                    var apkName = "PlayTube_Update.apk"
                    var apkSize = 0L
                    var conn: HttpURLConnection? = null
                    try {
                        val c = (URL("https://api.github.com/repos/zalavanraj716-dot/Playtube/releases/latest").openConnection() as HttpURLConnection).apply {
                            connectTimeout = 6000; readTimeout = 6000
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("User-Agent", "PlayTube-TempUpdater")
                        }
                        conn = c
                        if (c.responseCode in 200..299) {
                            val obj = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                            val tag = obj.optString("tag_name").ifBlank { obj.optString("name") }
                            val assets = obj.optJSONArray("assets")
                            if (assets != null) {
                                for (i in 0 until assets.length()) {
                                    val a = assets.optJSONObject(i) ?: continue
                                    val n = a.optString("name")
                                    if (n.endsWith(".apk", true)) {
                                        apkName = n; apkUrl = a.optString("browser_download_url"); apkSize = a.optLong("size", 0L); break
                                    }
                                }
                            }
                            msg = if (apkUrl.isNotBlank()) "Release $tag (${MediaDownloadManager.formatSize(apkSize)}) downloading..." else "Latest release: $tag"
                        }
                    } catch (_: Throwable) {
                        msg = "Could not reach GitHub Releases."
                    } finally {
                        conn?.disconnect()
                    }
                    mainHandler.post {
                        if (!dialog.isShowing) return@post
                        progBar.visibility = View.GONE
                        statusTitle.text = msg
                        if (apkUrl.isNotBlank()) {
                            val opt = DownloadOption(
                                label = "PlayTube Core APK",
                                subLabel = "Turbo IDM • Downloads/PlayTube",
                                isAudio = false,
                                formatSelector = "__DIRECT_IDM__",
                                audioCodec = null,
                                audioQuality = null,
                                mimeType = "application/vnd.android.package-archive",
                                ext = "apk",
                                approxBytes = apkSize,
                                height = 0
                            )
                            MediaDownloadManager.startDownload(ctx, "", apkName.removeSuffix(".apk"), "PlayTube", "", opt, mediaUrl = apkUrl)
                            dialog.dismiss()
                        }
                    }
                }
            }
        }
        bottomRow.addView(btnReset); bottomRow.addView(btnCoreApk)
        root.addView(bottomRow)

        root.translationY = dp(40).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.show()
        root.animate().translationY(0f).alpha(1f).setDuration(220L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}
