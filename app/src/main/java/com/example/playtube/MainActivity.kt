package com.example.playtube
import java.net.URLEncoder
import android.widget.LinearLayout
import android.widget.EditText
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.content.Context

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var browseWebView: WebView

    private lateinit var playerContainer: FrameLayout
    private lateinit var playerWebView: WebView
    private lateinit var popupOverlay: FrameLayout
    private lateinit var btnPopupPlayPause: TextView
    private lateinit var watchNativePanel: LinearLayout
    private lateinit var nativeVideoTitle: TextView
    private lateinit var nativeChannelName: TextView
    private lateinit var btnNativePlayPause: TextView
    private lateinit var popupProgressFill: View

    private lateinit var fullscreenContainer: FrameLayout
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var browseUrl: String = "https://m.youtube.com/"
    private var isPlayerVisible: Boolean = false
    private var isPopupMode: Boolean = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        window.statusBarColor = Color.parseColor("#0F0F0F")
        window.navigationBarColor = Color.parseColor("#0F0F0F")

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Home / Browse WebView
        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setColorSchemeColors(Color.RED, Color.WHITE)
            setProgressBackgroundColorSchemeColor(Color.parseColor("#202020"))
        }

        browseWebView = createConfiguredWebView().apply {
            settings.mediaPlaybackRequiresUserGesture = true
            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                updateSwipeRefreshEnabled(scrollY)
            }
            addJavascriptInterface(object {
                @JavascriptInterface
                fun openVideo(url: String) {
                    runOnUiThread { openVideoInPlayer(url) }
                }
            }, "BrowseBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    if (isAdOrTrackerUrl(u)) return emptyResponse()
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    if (isBlockedUrl(u)) return true
                    if (u.contains("/watch")) {
                        openVideoInPlayer(u)
                        return true
                    }
                    return false
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank()) {
                        if (url.contains("/watch")) {
                            openVideoInPlayer(url)
                            if (view?.canGoBack() == true) view.goBack()
                            return
                        }
                        browseUrl = url
                        updateSwipeRefreshEnabled(browseWebView.scrollY)
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank()) browseUrl = url
                    view?.evaluateJavascript(buildBrowseJs(), null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank()) browseUrl = url
                    swipeRefresh.isRefreshing = false
                    updateSwipeRefreshEnabled(browseWebView.scrollY)
                    view?.evaluateJavascript(buildBrowseJs(), null)
                }
            }
        }

        swipeRefresh.addView(browseWebView)
        swipeRefresh.setOnRefreshListener {
            if (isHomeUrl(browseUrl)) browseWebView.reload() else swipeRefresh.isRefreshing = false
        }
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val pageBg = Color.parseColor(if (isDark) "#000000" else "#F7F8FA")
        val glassBg = Color.parseColor(if (isDark) "#DC16161E" else "#E8FFFFFF")
        val glassBorder = Color.parseColor(if (isDark) "#28FFFFFF" else "#1A000000")
        val searchBg = Color.parseColor(if (isDark) "#24FFFFFF" else "#12000000")
        val activePillBg = Color.parseColor(if (isDark) "#2AFFFFFF" else "#14000000")
        val textPrimary = Color.parseColor(if (isDark) "#FFFFFF" else "#111116")
        val textMuted = Color.parseColor(if (isDark) "#9A9AA6" else "#6E6E78")

        rootContainer.setBackgroundColor(pageBg)
        browseWebView.setBackgroundColor(pageBg)
        window.statusBarColor = pageBg
        window.navigationBarColor = pageBg
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        rootContainer.addView(swipeRefresh)

        // iPhone-Style Floating Frosted Glass Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (isDark) intArrayOf(Color.parseColor("#CC262634"), Color.parseColor("#B812121A"))
                else intArrayOf(Color.parseColor("#E6FFFFFF"), Color.parseColor("#CCF0F2F8"))
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor(if (isDark) "#40FFFFFF" else "#55FFFFFF"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(50),
                Gravity.TOP
            ).apply {
                setMargins(dp(12), dp(8), dp(12), 0)
            }
        }

        val brandTv = TextView(this).apply {
            text = "▶ PlayTube"
            textSize = 15.5f
            setTextColor(Color.parseColor("#FF2D55"))
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), 0, dp(10), 0)
            setOnClickListener {
                browseWebView.onResume()
                browseWebView.loadUrl("https://m.youtube.com/")
            }
        }

        val searchInput = EditText(this).apply {
            hint = "Search videos..."
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 13.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(14), dp(4), dp(14), dp(4))
            background = GradientDrawable().apply {
                setColor(searchBg)
                cornerRadius = dp(18).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    val q = v.text.toString().trim()
                    if (q.isNotEmpty()) {
                        val enc = URLEncoder.encode(q, "UTF-8")
                        browseWebView.onResume()
                        browseWebView.loadUrl("https://m.youtube.com/results?search_query=$enc")
                    }
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(v.windowToken, 0)
                    v.clearFocus()
                    true
                } else false
            }
        }
        topBar.addView(brandTv)
        topBar.addView(searchInput)
        rootContainer.addView(topBar)

        // iPhone-Style Floating Pill Bottom Bar (Home, Shorts, Explore)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            elevation = dp(10).toFloat()
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (isDark) intArrayOf(Color.parseColor("#CC262634"), Color.parseColor("#B812121A"))
                else intArrayOf(Color.parseColor("#E6FFFFFF"), Color.parseColor("#CCF0F2F8"))
            ).apply {
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.parseColor(if (isDark) "#40FFFFFF" else "#55FFFFFF"))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(54),
                Gravity.BOTTOM
            ).apply {
                setMargins(dp(22), 0, dp(22), dp(12))
            }
        }

        val navTabs = mutableListOf<TextView>()
        fun setActiveTab(selected: TextView) {
            for (t in navTabs) {
                val active = (t == selected)
                t.setTextColor(if (active) textPrimary else textMuted)
                t.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                t.background = if (active) GradientDrawable().apply {
                    setColor(activePillBg)
                    cornerRadius = dp(22).toFloat()
                } else null
            }
        }

        fun makeIosTab(label: String, url: String): TextView = TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                setActiveTab(this)
                if (isPlayerVisible && !isPopupMode) enterInAppPopup()
                browseWebView.onResume()
                browseWebView.loadUrl(url)
            }
            navTabs.add(this)
        }

        val tabHome = makeIosTab("Home", "https://m.youtube.com/")
        val tabShorts = makeIosTab("Shorts", "https://m.youtube.com/shorts")
        val tabExplore = makeIosTab("Explore", "https://m.youtube.com/feed/explore")
        bottomBar.addView(tabHome)
        bottomBar.addView(tabShorts)
        bottomBar.addView(tabExplore)
        setActiveTab(tabHome)
        rootContainer.addView(bottomBar)

        // 2. Player Container (Watch Mode <-> YouTube-Style Rounded Floating Popup)
        playerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = if (isPopupMode) dp(16).toFloat() else 0f
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        playerWebView = createConfiguredWebView().apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onVideoState(
                    videoId: String,
                    title: String,
                    channel: String,
                    playing: Boolean,
                    posMs: Long,
                    durMs: Long
                ) {
                    PlayBridge.update(videoId, title, channel, playing, posMs, durMs)
                    runOnUiThread {
                        btnPopupPlayPause.text = if (playing) "⏸" else "▶"
                        btnNativePlayPause.text = if (playing) "⏸" else "▶"
                        nativeVideoTitle.text = title
                        nativeChannelName.text = channel
                        updatePopupProgress(posMs, durMs)
                        if (playing && isPlayerVisible) {
                            startBackgroundService()
                        }
                    }
                }
            }, "PlayTubeBridge")

            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap {
                    return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (isPopupMode) {
                        expandFromPopup()
                    }
                    if (customFullscreenView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customFullscreenView = view
                    customViewCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    fullscreenContainer.removeAllViews()
                    fullscreenContainer.addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    fullscreenContainer.visibility = View.VISIBLE
                    fullscreenContainer.bringToFront()
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                    keepVideoPlayingAfterRotate()
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    if (isAdOrTrackerUrl(u)) return emptyResponse()
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    return isBlockedUrl(u)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    view?.evaluateJavascript(buildPlayerJs(), null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(buildPlayerJs(), null)
                }
            }

            // Swipe down on top video area -> Open YouTube-Style In-App Popup
            var downY = 0f
            var downX = 0f
            var trackSwipe = false
            setOnTouchListener { _, ev ->
                if (!isPopupMode && customFullscreenView == null) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY
                            downX = ev.rawX
                            trackSwipe = ev.y < dp(260)
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (trackSwipe) {
                                val dy = ev.rawY - downY
                                val dx = abs(ev.rawX - downX)
                                if (dy > dp(75) && dy > dx * 1.4f) {
                                    trackSwipe = false
                                    enterInAppPopup()
                                    return@setOnTouchListener true
                                }
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> trackSwipe = false
                    }
                }
                false
            }
        }
        playerContainer.addView(playerWebView)

        // YouTube-Style Transparent Popup Overlay (Drag anywhere to move, Tap to expand)
        popupOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun makeCircleBtn(iconText: String, gravity: Int, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = iconText
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                this.gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#99000000"))
                }
                layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), gravity).apply {
                    setMargins(dp(8), dp(8), dp(8), dp(8))
                }
                setOnClickListener { onClick() }
            }
        }

        btnPopupPlayPause = makeCircleBtn("⏸", Gravity.TOP or Gravity.START) {
            executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
        }
        val btnClose = makeCircleBtn("✕", Gravity.TOP or Gravity.END) {
            closePlayer()
        }

        // Bottom Red Progress Bar inside Popup
        val progressTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#55FFFFFF"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.BOTTOM
            )
        }
        popupProgressFill = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF0000"))
            pivotX = 0f
            scaleX = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        progressTrack.addView(popupProgressFill)

        popupOverlay.addView(btnPopupPlayPause)
        popupOverlay.addView(btnClose)
        popupOverlay.addView(progressTrack)

        // Drag anywhere on popup to move, single tap to expand
        var dX = 0f
        var dY = 0f
        var startRawX = 0f
        var startRawY = 0f
        var moved = false
        popupOverlay.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = playerContainer.x - ev.rawX
                    dY = playerContainer.y - ev.rawY
                    startRawX = ev.rawX
                    startRawY = ev.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - startRawX) > dp(6) || abs(ev.rawY - startRawY) > dp(6)) {
                        moved = true
                    }
                    val maxX = (rootContainer.width - playerContainer.width).toFloat().coerceAtLeast(0f)
                    val maxY = (rootContainer.height - playerContainer.height).toFloat().coerceAtLeast(0f)
                    playerContainer.x = (ev.rawX + dX).coerceIn(dp(6).toFloat(), (maxX - dp(6)).coerceAtLeast(0f))
                    playerContainer.y = (ev.rawY + dY).coerceIn(dp(6).toFloat(), (maxY - dp(6)).coerceAtLeast(0f))
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) expandFromPopup()
                }
            }
            true
        }

        // Native Liquid Glass Watch Panel (sits below the 16:9 URL video frame)
        val videoH = (resources.displayMetrics.widthPixels * 9) / 16
        val panelDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val panelTxt = Color.parseColor(if (panelDark) "#FFFFFF" else "#111116")
        val panelSub = Color.parseColor(if (panelDark) "#A8A8B8" else "#5A5A68")

        fun makeLiquidCardBg(radiusDp: Int): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (panelDark) intArrayOf(Color.parseColor("#CC222230"), Color.parseColor("#B812121A"))
            else intArrayOf(Color.parseColor("#EBFFFFFF"), Color.parseColor("#D6EDF0F7"))
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(if (panelDark) "#38FFFFFF" else "#22000000"))
        }

        watchNativePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(if (panelDark) "#08080C" else "#F4F6FA"))
            setPadding(dp(16), dp(18), dp(16), dp(20))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                topMargin = videoH
            }
        }

        // Liquid Glass Info Card (Title + Channel)
        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeLiquidCardBg(22)
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        nativeVideoTitle = TextView(this).apply {
            text = "Loading video..."
            textSize = 17f
            setTextColor(panelTxt)
            setTypeface(null, Typeface.BOLD)
            maxLines = 3
        }
        nativeChannelName = TextView(this).apply {
            text = "PlayTube"
            textSize = 13.5f
            setTextColor(panelSub)
            setPadding(0, dp(6), 0, 0)
        }
        infoCard.addView(nativeVideoTitle)
        infoCard.addView(nativeChannelName)

        // Liquid Glass Controls Row (Prev, -10s, Play/Pause, +10s, Next)
        val controlsCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = makeLiquidCardBg(26)
            elevation = dp(8).toFloat()
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            }
        }
        fun makeGlassBtn(label: String, isPrimary: Boolean = false, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = if (isPrimary) 18f else 14f
            gravity = Gravity.CENTER
            setTextColor(if (isPrimary) Color.WHITE else panelTxt)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(if (isPrimary) Color.parseColor("#FF2D55") else Color.parseColor(if (panelDark) "#22FFFFFF" else "#12000000"))
                cornerRadius = dp(20).toFloat()
                setStroke(1, Color.parseColor(if (panelDark) "#30FFFFFF" else "#18000000"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener { onClick() }
        }

        btnNativePlayPause = makeGlassBtn("⏸", true) {
            executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
        }
        controlsCard.addView(makeGlassBtn("⏮") { executeMediaCommand("PREV", 0L) })
        controlsCard.addView(makeGlassBtn("-10s") { executeMediaCommand("REW", 0L) })
        controlsCard.addView(btnNativePlayPause)
        controlsCard.addView(makeGlassBtn("+10s") { executeMediaCommand("FWD", 0L) })
        controlsCard.addView(makeGlassBtn("⏭") { executeMediaCommand("NEXT", 0L) })

        // Quick Actions Row (Popup + Stop/Close)
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
        }
        actionsRow.addView(makeGlassBtn("⬇ Mini Popup") { enterInAppPopup() })
        actionsRow.addView(makeGlassBtn("⏹ Stop & Close") { closePlayer() })

        watchNativePanel.addView(infoCard)
        watchNativePanel.addView(controlsCard)
        watchNativePanel.addView(actionsRow)
        playerContainer.addView(watchNativePanel)
        playerContainer.addView(popupOverlay)
        rootContainer.addView(playerContainer)

        // 3. Dedicated Fullscreen Container (prevents black screen in Landscape)
        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            elevation = dp(24).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootContainer.addView(fullscreenContainer)

        setContentView(rootContainer)

        PlayBridge.commandListener = { cmd, argMs ->
            runOnUiThread { executeMediaCommand(cmd, argMs) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
                    isPlayerVisible && !isPopupMode -> {
                        val curUrl = playerWebView.url.orEmpty()
                        if (curUrl.contains("/shorts/")) {
                            if (playerWebView.canGoBack()) {
                                playerWebView.goBack()
                            } else {
                                closePlayer()
                            }
                        } else {
                            enterInAppPopup()
                        }
                    }
                    browseWebView.canGoBack() -> browseWebView.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        browseWebView.loadUrl("https://m.youtube.com/")
    }

    private fun updatePopupProgress(posMs: Long, durMs: Long) {
        if (!isPopupMode || durMs <= 0L) return
        val frac = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
        popupProgressFill.pivotX = 0f
        popupProgressFill.scaleX = frac
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPlayerVisible) {
            keepVideoPlayingAfterRotate()
        }
    }

    private fun keepVideoPlayingAfterRotate() {
        val js = "(function(){window.__ptKeepPlayingUntil=Date.now()+3500;var v=document.querySelector('video');if(v&&!v.ended){try{v.muted=false;v.playbackRate=1.0;}catch(e){}if(v.paused){v.play().catch(function(){});}}})();"
        playerWebView.evaluateJavascript(js, null)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 220L)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 650L)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(): WebView {
        return object : WebView(this) {
            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(View.VISIBLE)
            }
        }.apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(false)
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        }
    }

    private fun openVideoInPlayer(url: String) {
        if (customFullscreenView != null) exitFullscreen()
        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        isPlayerVisible = true
        expandFromPopup()
        watchNativePanel.visibility = if (fullUrl.contains("/shorts/")) View.GONE else View.VISIBLE
        playerContainer.visibility = View.VISIBLE
        playerContainer.bringToFront()
        browseWebView.onPause()
        playerWebView.onResume()
        playerWebView.loadUrl(fullUrl)
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (customFullscreenView != null) exitFullscreen()
        browseWebView.evaluateJavascript("(function(){document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(e){}});})();", null)
        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true
        browseWebView.onResume()
        val popW = dp(216)
        val popH = dp(122)
        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        playerContainer.x = (rootContainer.width - popW - dp(10)).toFloat().coerceAtLeast(0f)
        playerContainer.y = (rootContainer.height - popH - dp(68)).toFloat().coerceAtLeast(0f)
        playerContainer.invalidateOutline()

        btnPopupPlayPause.text = if (wasPlaying) "⏸" else "▶"
        watchNativePanel.visibility = View.GONE
        popupOverlay.visibility = View.VISIBLE
        popupOverlay.bringToFront()
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)

        playerWebView.evaluateJavascript(
            "(function(){window.__ptPopupLockUntil=Date.now()+2500;document.documentElement.classList.add('pt-popup-mode');window.scrollTo(0,0);})();",
            null
        )
        if (wasPlaying) {
            playerWebView.postDelayed({
                playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&v.paused&&!v.ended)v.play().catch(function(){});})();", null)
            }, 350L)
        }
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun expandFromPopup() {
        isPopupMode = false
        popupOverlay.visibility = View.GONE
        watchNativePanel.visibility = if (playerWebView.url.orEmpty().contains("/shorts/")) View.GONE else View.VISIBLE
        playerContainer.x = 0f
        playerContainer.y = 0f
        playerContainer.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        playerContainer.invalidateOutline()
        val resetJs = "(function(){document.documentElement.classList.remove('pt-popup-mode');var v=document.querySelector('video');if(v){v.style.width='100%';v.style.height='100%';v.style.left='0px';v.style.top='0px';}window.scrollTo(0,0);window.dispatchEvent(new Event('resize'));})();"
        playerWebView.evaluateJavascript(resetJs, null)
        playerContainer.requestLayout()
        playerWebView.requestLayout()
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(resetJs, null) }, 160L)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript("(function(){window.dispatchEvent(new Event('resize'));})();", null) }, 400L)
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun closePlayer() {
        if (customFullscreenView != null) exitFullscreen()
        isPlayerVisible = false
        isPopupMode = false
        popupOverlay.visibility = View.GONE
        playerContainer.visibility = View.GONE
        browseWebView.onResume()
        playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})();", null)
        playerWebView.loadUrl("about:blank")
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
        try {
            stopService(Intent(this, BackgroundPlayService::class.java))
        } catch (_: Exception) {}
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "STOP" -> closePlayer()
            "PLAY" -> playerWebView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.play().catch(function(){});}})();",
                null
            )
            "PAUSE" -> playerWebView.evaluateJavascript(
                "(function(){window.__ptKeepPlayingUntil=0;window.__ptPopupLockUntil=0;var v=document.querySelector('video');if(v){v.pause();}})();",
                null
            )
            "NEXT" -> playerWebView.evaluateJavascript(
                "(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();",
                null
            )
            "PREV" -> playerWebView.evaluateJavascript(
                "(function(){var b=document.querySelector('.ytp-prev-button, button[aria-label*=\"Previous\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v){v.currentTime=0;}}})();",
                null
            )
            "SEEK" -> {
                val sec = argMs / 1000.0
                playerWebView.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=$sec;}})();",
                    null
                )
            }
            "FWD" -> playerWebView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})();",
                null
            )
            "REW" -> playerWebView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10);}})();",
                null
            )
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    private fun isHomeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val clean = url.substringBefore("#").substringBefore("?").trimEnd('/')
        return clean == "https://m.youtube.com" || clean == "https://www.youtube.com"
    }

    private fun updateSwipeRefreshEnabled(scrollY: Int) {
        val browsingVisible = !isPlayerVisible || isPopupMode
        swipeRefresh.isEnabled = (browsingVisible && isHomeUrl(browseUrl) && scrollY == 0 && customFullscreenView == null)
    }

    private fun startBackgroundService() {
        try {
            val i = Intent(this, BackgroundPlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, i)
            } else {
                startService(i)
            }
        } catch (_: Exception) {}
    }

    private fun exitFullscreen() {
        fullscreenContainer.removeAllViews()
        fullscreenContainer.visibility = View.GONE
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        playerWebView.postDelayed({
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }, 400L)
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        keepVideoPlayingAfterRotate()
    }

    private fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun isBlockedUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.startsWith("intent://") || u.startsWith("vnd.youtube") ||
            u.startsWith("market://") || u.contains("accounts.google.com") || u.contains("/servicelogin")
    }

    private fun isAdOrTrackerUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.contains("doubleclick.net") ||
            u.contains("googlesyndication.com") ||
            u.contains("googleadservices.com") ||
            u.contains("adservice.google.") ||
            u.contains("google-analytics.com") ||
            u.contains("googletagmanager.com") ||
            u.contains("play.google.com/log") ||
            u.contains("/youtubei/v1/log_event") ||
            u.contains("/pagead/") ||
            u.contains("/api/stats/ads") ||
            u.contains("/youtubei/v1/player/ad_break") ||
            u.contains("/get_midroll_info") ||
            u.contains("/api/stats/qoe") ||
            u.contains("/csi_204") ||
            u.contains("/ptracking")
    }

    private fun buildBrowseJs(): String = """
        (function() {
            if (window.__ptBrowseHooked) return;
            window.__ptBrowseHooked = true;

            function injectCss() {
                if (!document.head || document.getElementById('pt-browse-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-browse-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; font-family: -apple-system, BlinkMacSystemFont, "SF Pro Display", Roboto, sans-serif !important; } ' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer, ytm-pivot-bar-item-renderer, ytm-topbar-menu-button-renderer, ytm-app-banner, .open-app-button, a[href*="accounts.google.com"], ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-ad-slot-renderer, ad-slot-renderer { display: none !important; height: 0 !important; } ' +
                    'body, ytm-app, .page-container { padding-top: 62px !important; padding-bottom: 80px !important; margin-top: 0 !important; } ' +
                    'ytm-media-item .media-item-thumbnail-container, .video-thumbnail-container-large { border-radius: 16px !important; overflow: hidden !important; margin: 0 10px !important; } ' +
                    'ytm-media-item .details { padding: 8px 12px 14px 12px !important; } ' +
                    'h3.media-item-headline, .media-item-headline { font-weight: 600 !important; letter-spacing: -0.2px !important; line-height: 1.3 !important; } ' +
                    'ytm-chip-cloud-chip-renderer .chip-container { border-radius: 14px !important; font-weight: 500 !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            setInterval(function() {
                injectCss();
                if (location.pathname.indexOf('/shorts/') === 0) return;
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) {
                    if (!vids[i].paused) try { vids[i].pause(); } catch(e) {}
                }
            }, 1200);

            document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a[href*="/watch"]') : null;
                if (a && a.getAttribute('href') && window.BrowseBridge) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    BrowseBridge.openVideo(a.getAttribute('href'));
                }
            }, true);
        })();
    """.trimIndent()

    private fun buildPlayerJs(): String = """
        (function() {
            if (window.__ptPlayerHooked) return;
            window.__ptPlayerHooked = true;

            try {
                var exp = Date.now() + 31536000000;
                localStorage.setItem('yt-player-quality', JSON.stringify({ data: 'tiny', expiration: exp, creation: Date.now() }));
            } catch(e) {}

            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            // Block YouTube auto-pause & resize glitches during Back -> Popup transition
            try {
                var origPause = HTMLMediaElement.prototype.pause;
                HTMLMediaElement.prototype.pause = function() {
                    if (window.__ptPopupLockUntil && Date.now() < window.__ptPopupLockUntil) {
                        return;
                    }
                    return origPause.apply(this, arguments);
                };
                window.addEventListener('resize', function(e) {
                    if (document.documentElement.classList.contains('pt-popup-mode')) {
                        e.stopImmediatePropagation();
                    }
                }, true);
            } catch(e) {}

            // 3-Layer Ad-Stripper (Response.prototype.json + JSON.parse + XHR + fetch)
            function stripAds(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    if (obj.adPlacements) obj.adPlacements = [];
                    if (obj.playerAds) obj.playerAds = [];
                    if (obj.adSlots) obj.adSlots = [];
                    if (obj.adBreakParams) delete obj.adBreakParams;
                    if (obj.adBreakHeartbeatParams) delete obj.adBreakHeartbeatParams;
                    if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                        stripAds(obj.playerResponse);
                    }
                } catch(e) {}
                return obj;
            }
            if (window.ytInitialPlayerResponse) stripAds(window.ytInitialPlayerResponse);

            var origParse = JSON.parse;
            JSON.parse = function() {
                var res = origParse.apply(this, arguments);
                if (res && typeof res === 'object' && (res.adPlacements || res.playerAds || res.adSlots || res.playerResponse)) {
                    stripAds(res);
                }
                return res;
            };

            if (window.Response && Response.prototype && Response.prototype.json) {
                var origResJson = Response.prototype.json;
                Response.prototype.json = function() {
                    return origResJson.apply(this, arguments).then(function(data) {
                        if (data && typeof data === 'object') stripAds(data);
                        return data;
                    });
                };
            }

            if (window.XMLHttpRequest) {
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this.__ptUrl = String(url || '');
                    return origOpen.apply(this, arguments);
                };
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function() {
                    if (this.__ptUrl && (this.__ptUrl.indexOf('/player/ad_break') !== -1 || this.__ptUrl.indexOf('/get_midroll_info') !== -1)) {
                        try { this.abort(); } catch(e) {}
                        return;
                    }
                    return origSend.apply(this, arguments);
                };
            }

            var origFetch = window.fetch;
            if (origFetch) {
                window.fetch = function() {
                    var url = (arguments[0] && arguments[0].url) ? arguments[0].url : String(arguments[0] || '');
                    if (url.indexOf('/youtubei/v1/player') !== -1 || url.indexOf('/youtubei/v1/next') !== -1) {
                        return origFetch.apply(this, arguments).then(function(res) {
                            return res.clone().json().then(function(data) {
                                stripAds(data);
                                return new Response(JSON.stringify(data), {
                                    status: res.status, statusText: res.statusText, headers: res.headers
                                });
                            }).catch(function() { return res; });
                        });
                    }
                    return origFetch.apply(this, arguments);
                };
            }

            function injectCss() {
                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module, .ytp-unmute, button.ytp-unmute, .ytp-unmute-inner, .ytm-mute-button, button[aria-label*="Unmute"] { display: none !important; height: 0 !important; }' +
                    'body, ytm-app, .page-container, ytm-watch, #player-container-id, .player-container { top: 0 !important; margin-top: 0 !important; padding-top: 0 !important; }' +
                    'ytm-watch .watch-below-the-player, ytm-single-column-watch-next-results-renderer, ytm-slim-video-metadata-section-renderer { display: none !important; } ' +
                    'h2.slim-video-information-title, .slim-video-information-title { font-weight: 700 !important; letter-spacing: -0.3px !important; line-height: 1.3 !important; }' +
                    'ytm-slim-video-action-bar-renderer button, .slim-video-action-bar-actions button { border-radius: 20px !important; }' +
                    'ytm-comment-teaser-renderer, ytm-comments-entry-point-header-renderer { border-radius: 16px !important; }' +
                    'ytm-video-with-context-renderer .media-item-thumbnail-container { border-radius: 14px !important; overflow: hidden !important; }' +
                    'html.pt-popup-mode, html.pt-popup-mode body, html.pt-popup-mode ytm-app { overflow: hidden !important; background: #000 !important; width: 100vw !important; height: 100vh !important; }' +
                    'html.pt-popup-mode .watch-below-the-player, html.pt-popup-mode ytm-single-column-watch-next-results-renderer, html.pt-popup-mode #player-control-overlay, html.pt-popup-mode .player-controls-content, html.pt-popup-mode .player-controls-background, html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode .ytp-chrome-bottom, html.pt-popup-mode .ytp-spinner { display: none !important; opacity: 0 !important; }' +
                    'html.pt-popup-mode #player-container-id, html.pt-popup-mode #player, html.pt-popup-mode .html5-video-player, html.pt-popup-mode .html5-video-container { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; z-index: 9999 !important; background: #000 !important; }' +
                    'html.pt-popup-mode video { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; }';
                document.head.appendChild(s);
            }
            injectCss();

            var lastAppliedVid = '';
            function apply144pOnce(p, vid) {
                if (!p || !vid || lastAppliedVid === vid) return;
                try {
                    if (typeof p.setPlaybackQuality === 'function') {
                        p.setPlaybackQuality('tiny');
                    }
                    lastAppliedVid = vid;
                } catch(e) {}
            }

            var wasAd = false;
            function handleAdsAndUnmute() {
                if (location.pathname.indexOf('/shorts/') === 0) return;
                var p = document.querySelector('#movie_player, .html5-video-player');
                var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                var v = document.querySelector('video');
                if (isAd) {
                    wasAd = true;
                    var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[class*="skip"]');
                    if (skip) try { skip.click(); } catch(e) {}
                    if (v && isFinite(v.duration) && v.duration > 0.2) {
                        v.muted = true;
                        try { v.currentTime = v.duration; v.playbackRate = 16.0; } catch(e) {}
                    }
                } else if (v) {
                    if (wasAd) {
                        wasAd = false;
                        try {
                            v.playbackRate = 1.0;
                            v.muted = false;
                            if (p && typeof p.unMute === 'function') p.unMute();
                            if (v.paused && !v.ended) v.play().catch(function(){});
                        } catch(e) {}
                    } else {
                        if (v.playbackRate !== 1.0) {
                            try { v.playbackRate = 1.0; } catch(e) {}
                        }
                        if (v.muted) {
                            try {
                                v.muted = false;
                                if (p && typeof p.unMute === 'function') p.unMute();
                            } catch(e) {}
                        }
                    }
                }
            }

            function hookVideo(v) {
                if (!v || v.__ptFast) return;
                v.__ptFast = true;
                v.addEventListener('pause', function() {
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && !v.ended && Date.now() < (window.__ptKeepPlayingUntil || 0)) {
                        setTimeout(function() {
                            if (v.paused && !v.ended) {
                                v.muted = false;
                                v.play().catch(function(){});
                            }
                        }, 150);
                    }
                });
                v.addEventListener('loadedmetadata', function() {
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!isAd) {
                        apply144pOnce(p, vid);
                        if (v.paused && !v.ended) {
                            v.muted = false;
                            v.play().catch(function(){});
                        }
                    }
                });
            }

            var lastSync = 0;
            setInterval(function() {
                injectCss();
                handleAdsAndUnmute();
                var p = document.querySelector('#movie_player, .html5-video-player');
                var v = document.querySelector('video');
                if (v) {
                    hookVideo(v);
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (p && vid) apply144pOnce(p, vid);

                    if (window.PlayTubeBridge) {
                        var now = Date.now();
                        var playing = !v.paused && !v.ended;
                        if (window.__ptLastVid !== vid || window.__ptLastPlaying !== playing || (now - lastSync > 1000)) {
                            window.__ptLastVid = vid;
                            window.__ptLastPlaying = playing;
                            lastSync = now;
                            var tEl = document.querySelector('h2.slim-video-information-title, .slim-video-information-title, h1');
                            var cEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
                            var title = tEl ? tEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                            var ch = cEl ? cEl.innerText.trim() : 'YouTube';
                            var posMs = Math.floor((v.currentTime || 0) * 1000);
                            var durMs = Math.floor((isFinite(v.duration) ? v.duration : 0) * 1000);
                            PlayTubeBridge.onVideoState(vid, title || 'PlayTube', ch || 'YouTube', playing, posMs, durMs);
                        }
                    }
                }
            }, 800);
        })();
    """.trimIndent()

    override fun onDestroy() {
        PlayBridge.commandListener = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
