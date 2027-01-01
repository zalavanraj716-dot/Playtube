package com.example.playtube
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

data class DialTvDevice(
    val name: String,
    val host: String,
    val appUrl: String,
    val detail: String
)

object TvCastManager {
    private const val PREF = "playtube_tv_cast"
    private const val KEY_LAST_IP = "last_tv_ip"
    private const val KEY_LOUNGE_SCREEN_ID = "yt_lounge_screen_id"
    private const val KEY_LOUNGE_SCREEN_NAME = "yt_lounge_screen_name"
    private val exec = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun castIcon(sizePx: Int, color: Int): Drawable = object : Drawable() {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        override fun getIntrinsicWidth() = sizePx
        override fun getIntrinsicHeight() = sizePx
        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
            val ox = b.left + (b.width() - s) * 0.5f
            val oy = b.top + (b.height() - s) * 0.5f
            strokePaint.strokeWidth = (s * 0.085f).coerceAtLeast(1.8f)

            // Outer TV frame (top, right, bottom-right, top-left)
            val l = ox + s * 0.10f
            val t = oy + s * 0.17f
            val r = ox + s * 0.90f
            val bt = oy + s * 0.83f
            val rad = s * 0.09f
            canvas.drawRoundRect(RectF(l, t, r, bt), rad, rad, strokePaint)

            // Clear bottom-left corner visually using arcs inside TV
            val cx = l + s * 0.08f
            val cy = bt - s * 0.08f
            canvas.drawCircle(cx, cy, s * 0.055f, fillPaint)
            val r1 = s * 0.20f
            val r2 = s * 0.34f
            canvas.drawArc(RectF(cx - r1, cy - r1, cx + r1, cy + r1), 270f, 90f, false, strokePaint)
            canvas.drawArc(RectF(cx - r2, cy - r2, cx + r2, cy + r2), 270f, 90f, false, strokePaint)
        }
        override fun setAlpha(alpha: Int) { strokePaint.alpha = alpha; fillPaint.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { strokePaint.colorFilter = cf; fillPaint.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun show(ctx: Context, videoId: String, videoTitle: String, posSec: Long) {
        if (ctx is android.app.Activity && (ctx.isFinishing || ctx.isDestroyed)) return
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

        // Header
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val hdrCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = "Cast to TV"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            addView(TextView(ctx).apply {
                text = if (videoTitle.isNotBlank()) videoTitle else "Connect to TV YouTube on same Wi-Fi"
                textSize = 11.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(p.textSecondary)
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

        // Live Wi-Fi TV Discovery Box
        val scanBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = NeumorphStyle.inset(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(11)
            }
        }
        val scanHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scanSpinner = ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) }
        }
        val scanTitle = TextView(ctx).apply {
            text = "Searching Wi-Fi for Smart TVs..."
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accent)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnRescan = TextView(ctx).apply {
            text = "Scan"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accent)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = NeumorphStyle.raised(dp(10).toFloat(), p.isDark)
            AppTheme.attachBounce(this)
        }
        scanHeader.addView(scanSpinner); scanHeader.addView(scanTitle); scanHeader.addView(btnRescan)
        val devicesList = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }
        val scanHint = TextView(ctx).apply {
            text = "Keep YouTube open on your TV & connect both to same Wi-Fi."
            textSize = 11f
            setTextColor(p.textSecondary)
        }
        devicesList.addView(scanHint)
        scanBox.addView(scanHeader); scanBox.addView(devicesList)
        root.addView(scanBox)

        fun makeOptionRow(title: String, subtitle: String, tag: String, icon: Drawable, onClick: () -> Unit): LinearLayout {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), dp(10), dp(12), dp(10))
                background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
                AppTheme.attachBounce(this)
                setOnClickListener { onClick() }
            }
            val iconBox = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(icon)
                background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(NeumorphStyle.accentTintBg(p.isDark))
                }
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(10) }
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                addView(TextView(ctx).apply {
                    text = title; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                })
                addView(TextView(ctx).apply {
                    text = subtitle; textSize = 11f; setTextColor(p.textSecondary)
                })
            }
            val tagTv = TextView(ctx).apply {
                text = tag; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(accent)
            }
            row.addView(iconBox); row.addView(col); row.addView(tagTv)
            return row
        }

        fun launchDialCast(dev: DialTvDevice) {
            Toast.makeText(ctx, "Sending to ${dev.name}...", Toast.LENGTH_SHORT).show()
            castToDialTv(dev.appUrl, videoId, posSec) { ok, msg ->
                Toast.makeText(ctx, if (ok) "Playing on ${dev.name} ✓" else msg, Toast.LENGTH_LONG).show()
                if (ok && dialog.isShowing) dialog.dismiss()
            }
        }

        fun runScan() {
            scanSpinner.visibility = View.VISIBLE
            scanTitle.text = "Searching Wi-Fi for Smart TVs..."
            devicesList.removeAllViews()
            devicesList.addView(scanHint)
            discoverDialTvs(ctx) { found ->
                if (!dialog.isShowing) return@discoverDialTvs
                scanSpinner.visibility = View.GONE
                devicesList.removeAllViews()
                if (found.isEmpty()) {
                    scanTitle.text = "No TV auto-detected on Wi-Fi"
                    devicesList.addView(TextView(ctx).apply {
                        text = "Tip: Open YouTube on TV, or use TV IP / Link with TV Code / Wireless Cast below."
                        textSize = 11f
                        setTextColor(p.textSecondary)
                    })
                } else {
                    scanTitle.text = "Found ${found.size} TV${if (found.size > 1) "s" else ""} on Wi-Fi ✓"
                    for (dev in found) {
                        val row = makeOptionRow(
                            title = dev.name,
                            subtitle = "${dev.host} • ${dev.detail}",
                            tag = "Cast",
                            icon = castIcon(dp(18), accent)
                        ) { launchDialCast(dev) }
                        devicesList.addView(row)
                    }
                }
            }
        }
        btnRescan.setOnClickListener { runScan() }

        // Option 1: Direct TV IP Connect (works even if router blocks multicast!)
        val lastIp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LAST_IP, "").orEmpty()
        root.addView(makeOptionRow(
            title = "Connect via TV IP Address",
            subtitle = if (lastIp.isNotBlank()) "Last TV IP: $lastIp (Direct YouTube DIAL)" else "Enter TV Wi-Fi IP to cast YouTube directly",
            tag = "IP",
            icon = castIcon(dp(18), accent)
        ) {
            val input = EditText(ctx).apply {
                hint = "e.g. 192.168.1.5"
                setText(lastIp)
                inputType = InputType.TYPE_CLASS_TEXT
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            AlertDialog.Builder(ctx)
                .setTitle("Cast to TV IP")
                .setMessage("Enter your Smart TV's Wi-Fi IP address (YouTube must be installed/open on TV):")
                .setView(input)
                .setPositiveButton("Cast Now") { _, _ ->
                    val ip = input.text.toString().trim()
                    if (ip.isBlank()) return@setPositiveButton
                    ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_LAST_IP, ip).apply()
                    Toast.makeText(ctx, "Connecting to $ip...", Toast.LENGTH_SHORT).show()
                    probeAndCastByIp(ip, videoId, posSec) { ok, msg ->
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        if (ok && dialog.isShowing) dialog.dismiss()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show().also { NeumorphStyle.applyPopupBlur(ctx, it.window) }
        })

        // Saved YouTube TV (Direct 1-Tap Lounge Cast!)
        val savedScreenId = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LOUNGE_SCREEN_ID, "").orEmpty()
        val savedScreenName = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LOUNGE_SCREEN_NAME, "Paired YouTube TV").orEmpty()
        if (savedScreenId.isNotBlank()) {
            root.addView(makeOptionRow(
                title = "Cast to $savedScreenName",
                subtitle = "1-Tap Direct Cast to TV YouTube App",
                tag = "Play",
                icon = castIcon(dp(18), accent)
            ) {
                Toast.makeText(ctx, "Casting to $savedScreenName...", Toast.LENGTH_SHORT).show()
                castViaYoutubeLounge(savedScreenId, videoId, posSec) { ok, msg ->
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    if (ok && dialog.isShowing) dialog.dismiss()
                }
            })
        }

        // Option 2: Link with TV Code (Direct In-App YouTube TV Lounge Pairing!)
        root.addView(makeOptionRow(
            title = "Link with TV Code (YouTube TV)",
            subtitle = "On TV YouTube: Settings → Link with TV code",
            tag = "Pair",
            icon = AppIcons.settings(dp(17), accent)
        ) {
            val codeInput = EditText(ctx).apply {
                hint = "Enter 12-digit TV code (e.g. 123 456 789 012)"
                inputType = InputType.TYPE_CLASS_PHONE
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            AlertDialog.Builder(ctx)
                .setTitle("Link with TV YouTube")
                .setMessage("Open YouTube on your TV → Settings → Link with TV code, then type the code here:")
                .setView(codeInput)
                .setPositiveButton("Connect & Cast") { _, _ ->
                    val cleanCode = codeInput.text.toString().replace(Regex("[^0-9]"), "")
                    if (cleanCode.length < 9) {
                        Toast.makeText(ctx, "Enter valid 12-digit TV code", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    Toast.makeText(ctx, "Pairing with TV YouTube...", Toast.LENGTH_SHORT).show()
                    pairAndCastLoungeCode(ctx, cleanCode, videoId, posSec) { ok, msg ->
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        if (ok && dialog.isShowing) dialog.dismiss()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show().also { NeumorphStyle.applyPopupBlur(ctx, it.window) }
        })

        // Option 3: Wireless Screencast / Smart View
        root.addView(makeOptionRow(
            title = "Wireless Screen Cast (Smart View)",
            subtitle = "Mirror phone screen directly to your TV",
            tag = "Cast",
            icon = AudioOutputSheet.icon(dp(17), accent)
        ) {
            val opened = try {
                ctx.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Throwable) {
                try {
                    ctx.startActivity(Intent("android.settings.WIFI_DISPLAY_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                } catch (_: Throwable) {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    } catch (_: Throwable) { false }
                }
            }
            if (!opened) Toast.makeText(ctx, "Open Smart View / Cast from Quick Panel", Toast.LENGTH_SHORT).show()
            else dialog.dismiss()
        })

        // Option 4: Open in YouTube App (for native Cast SDK)
        if (videoId.length == 11) {
            root.addView(makeOptionRow(
                title = "Open in YouTube App to Cast",
                subtitle = "Hands off video at ${posSec / 60}:${String.format(Locale.US, "%02d", posSec % 60)} to YouTube Cast",
                tag = "YT",
                icon = UiIcons.fullscreen(dp(17), accent)
            ) {
                val uri = Uri.parse("https://youtu.be/$videoId?t=$posSec")
                val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage("com.google.android.youtube")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    ctx.startActivity(ytIntent)
                    dialog.dismiss()
                } catch (_: Throwable) {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        dialog.dismiss()
                    } catch (_: Throwable) {
                        Toast.makeText(ctx, "YouTube app not installed", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }

        root.translationY = dp(36).toFloat(); root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.showSafe()
        root.animate().translationY(0f).alpha(1f).setDuration(210L).setInterpolator(DecelerateInterpolator(2.0f)).start()

        runScan()
    }

    private fun discoverDialTvs(ctx: Context, onDone: (List<DialTvDevice>) -> Unit) {
        val appCtx = ctx.applicationContext
        val savedIp = appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LAST_IP, "").orEmpty().trim()
        exec.execute {
            val foundMap = LinkedHashMap<String, DialTvDevice>()
            var lock: WifiManager.MulticastLock? = null
            try {
                val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                lock = wm?.createMulticastLock("playtube_dial_scan")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
            } catch (_: Throwable) {}

            val locations = LinkedHashSet<String>()
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket().apply { soTimeout = 1800; broadcast = true }
                val group = InetAddress.getByName("239.255.255.250")
                val queries = listOf(
                    "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n",
                    "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
                )
                for (q in queries) {
                    val bytes = q.toByteArray(Charsets.UTF_8)
                    sock.send(DatagramPacket(bytes, bytes.size, group, 1900))
                }
                val deadline = System.currentTimeMillis() + 2100L
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                        val resp = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        for (ln in resp.lines()) {
                            if (ln.lowercase(Locale.US).startsWith("location:")) {
                                val loc = ln.substringAfter(":").trim()
                                if (loc.startsWith("http")) locations.add(loc)
                            }
                        }
                    } catch (_: Throwable) {
                        break
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try { sock?.close() } catch (_: Throwable) {}
                try { if (lock?.isHeld == true) lock.release() } catch (_: Throwable) {}
            }

            for (loc in locations) {
                inspectDialLocation(loc)?.let { dev ->
                    foundMap[dev.host] = dev
                }
            }

            // Also probe saved TV IP directly if not already found
            if (savedIp.isNotBlank() && !foundMap.containsKey(savedIp)) {
                probeIpForDial(savedIp)?.let { foundMap[it.host] = it }
            }

            val list = foundMap.values.toList()
            mainHandler.post { onDone(list) }
        }
    }

    private fun inspectDialLocation(locationUrl: String): DialTvDevice? {
        var conn: HttpURLConnection? = null
        return try {
            val u = URL(locationUrl)
            conn = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1800
                readTimeout = 2000
                setRequestProperty("User-Agent", "PlayTube-Cast/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val appUrlHdr = conn.getHeaderField("Application-URL") ?: conn.getHeaderField("APPLICATION-URL")
            val xml = conn.inputStream.bufferedReader().use { it.readText() }
            val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()
                ?: Regex("<modelName>(.*?)</modelName>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()
                ?: "Smart TV (${u.host})"
            val appUrl = if (!appUrlHdr.isNullOrBlank()) {
                appUrlHdr.trim()
            } else {
                "http://${u.host}:8008/apps/"
            }
            DialTvDevice(name = name, host = u.host, appUrl = appUrl, detail = "YouTube DIAL Ready")
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun probeIpForDial(ip: String): DialTvDevice? {
        val ports = intArrayOf(8008, 56789, 8080, 7676, 9080)
        for (port in ports) {
            var conn: HttpURLConnection? = null
            try {
                val base = "http://$ip:$port/apps"
                conn = (URL("$base/YouTube").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1100
                    readTimeout = 1300
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                if (code in 200..299 || code == 404 || code == 405) {
                    return DialTvDevice("Smart TV ($ip)", ip, "$base/", "Port $port")
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun probeAndCastByIp(ip: String, videoId: String, posSec: Long, onDone: (Boolean, String) -> Unit) {
        exec.execute {
            val dev = probeIpForDial(ip)
            if (dev == null) {
                mainHandler.post {
                    onDone(false, "TV YouTube DIAL not reachable at $ip. Open YouTube on TV or use Link with TV Code.")
                }
                return@execute
            }
            castToDialTv(dev.appUrl, videoId, posSec, onDone)
        }
    }

    private fun castToDialTv(appUrl: String, videoId: String, posSec: Long, onDone: (Boolean, String) -> Unit) {
        exec.execute {
            var conn: HttpURLConnection? = null
            try {
                val endpoint = appUrl.trimEnd('/') + "/YouTube"
                val payload = if (videoId.length == 11) "v=$videoId&t=${posSec.coerceAtLeast(0L)}" else ""
                conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 4500
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                    setRequestProperty("Origin", "https://www.youtube.com")
                }
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code in 200..299) {
                    mainHandler.post { onDone(true, "Casting started ✓") }
                } else {
                    mainHandler.post { onDone(false, "TV rejected cast (HTTP $code). Try Link with TV Code.") }
                }
            } catch (t: Throwable) {
                mainHandler.post { onDone(false, "Cast failed (${t.javaClass.simpleName}). Check same Wi-Fi.") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun pairAndCastLoungeCode(ctx: Context, code: String, videoId: String, posSec: Long, onDone: (Boolean, String) -> Unit) {
        val appCtx = ctx.applicationContext
        exec.execute {
            var conn: HttpURLConnection? = null
            try {
                val u = URL("https://www.youtube.com/api/lounge/pairing/get_screen?pairing_code=${URLEncoder.encode(code, "UTF-8")}")
                conn = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000; readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                }
                if (conn.responseCode !in 200..299) {
                    mainHandler.post { onDone(false, "Invalid or expired TV code (HTTP ${conn.responseCode})") }
                    return@execute
                }
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(raw)
                val screen = root.optJSONObject("screen")
                val screenId = screen?.optString("screenId").orEmpty()
                val screenName = screen?.optString("name").orEmpty().ifBlank { "YouTube TV" }
                val loungeToken = screen?.optString("loungeToken").orEmpty()
                if (screenId.isBlank()) {
                    mainHandler.post { onDone(false, "TV code not recognized — refresh code on TV YouTube") }
                    return@execute
                }
                appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putString(KEY_LOUNGE_SCREEN_ID, screenId)
                    .putString(KEY_LOUNGE_SCREEN_NAME, screenName)
                    .apply()
                if (loungeToken.isNotBlank()) {
                    sendLoungePlay(loungeToken, videoId, posSec, screenName, onDone)
                } else {
                    castViaYoutubeLounge(screenId, videoId, posSec, onDone)
                }
            } catch (t: Throwable) {
                mainHandler.post { onDone(false, "TV pairing error (${t.javaClass.simpleName})") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun castViaYoutubeLounge(screenId: String, videoId: String, posSec: Long, onDone: (Boolean, String) -> Unit) {
        exec.execute {
            var conn: HttpURLConnection? = null
            try {
                val u = URL("https://www.youtube.com/api/lounge/pairing/get_lounge_token_batch")
                conn = (u.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true
                    connectTimeout = 5000; readTimeout = 6000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                }
                val body = "screen_ids=${URLEncoder.encode(screenId, "UTF-8")}"
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) {
                    mainHandler.post { onDone(false, "TV session expired — re-link TV code") }
                    return@execute
                }
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(raw).optJSONArray("screens")
                val obj = if (arr != null && arr.length() > 0) arr.optJSONObject(0) else null
                val token = obj?.optString("loungeToken").orEmpty()
                if (token.isBlank()) {
                    mainHandler.post { onDone(false, "Could not get TV token — open YouTube on TV") }
                    return@execute
                }
                sendLoungePlay(token, videoId, posSec, "TV YouTube", onDone)
            } catch (t: Throwable) {
                mainHandler.post { onDone(false, "TV cast error (${t.javaClass.simpleName})") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun sendLoungePlay(loungeToken: String, videoId: String, posSec: Long, tvName: String, onDone: (Boolean, String) -> Unit) {
        var c1: HttpURLConnection? = null
        var c2: HttpURLConnection? = null
        try {
            val baseParams = "device=REMOTE_CONTROL&id=playtube_remote_1&name=PlayTube&mdx-version=3&loungeIdToken=${URLEncoder.encode(loungeToken, "UTF-8")}&VER=8&v=2&RID=1337&CVER=1"
            c1 = (URL("https://www.youtube.com/api/lounge/bc/bind?$baseParams").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 5000; readTimeout = 6000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            c1.outputStream.use { it.write("count=0".toByteArray(Charsets.UTF_8)) }
            val resp1 = c1.inputStream.bufferedReader().use { it.readText() }
            val sid = Regex("\\[\"c\",\"([^\"]+)\"").find(resp1)?.groupValues?.get(1).orEmpty()
            val gsid = Regex("\\[\"S\",\"([^\"]+)\"").find(resp1)?.groupValues?.get(1).orEmpty()
            if (sid.isBlank()) {
                mainHandler.post { onDone(false, "Open YouTube app on TV first, then tap Cast again") }
                return
            }
            val bindUrl = "https://www.youtube.com/api/lounge/bc/bind?$baseParams&SID=${URLEncoder.encode(sid, "UTF-8")}" +
                (if (gsid.isNotBlank()) "&gsessionid=${URLEncoder.encode(gsid, "UTF-8")}" else "") + "&AID=0&ofs=1"
            c2 = (URL(bindUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 5000; readTimeout = 6000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            val cmd = "count=1&ofs=0&req0__sc=setPlaylist&req0_videoId=${URLEncoder.encode(videoId, "UTF-8")}&req0_currentTime=${posSec.coerceAtLeast(0L)}"
            c2.outputStream.use { it.write(cmd.toByteArray(Charsets.UTF_8)) }
            val code = c2.responseCode
            if (code in 200..299) {
                mainHandler.post { onDone(true, "Playing on $tvName ✓") }
            } else {
                mainHandler.post { onDone(false, "TV rejected video (HTTP $code)") }
            }
        } catch (t: Throwable) {
            mainHandler.post { onDone(false, "Lounge cast failed (${t.javaClass.simpleName})") }
        } finally {
            c1?.disconnect(); c2?.disconnect()
        }
    }
}
