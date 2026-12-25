package com.example.playtube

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
        rootContainer.addView(swipeRefresh)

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
                                playerWebView.evaluateJavascript("try{sessionStorage.setItem('pt_need_resume','1');}catch(e){}", null)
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
        playerContainer.visibility = View.VISIBLE
        playerContainer.bringToFront()
        playerWebView.onResume()
        playerWebView.loadUrl(fullUrl)
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (customFullscreenView != null) exitFullscreen()
        browseWebView.evaluateJavascript("(function(){document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(e){}});})();", null)
        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true
        val popW = dp(216)
        val popH = dp(122)
        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        playerContainer.x = (rootContainer.width - popW - dp(10)).toFloat().coerceAtLeast(0f)
        playerContainer.y = (rootContainer.height - popH - dp(68)).toFloat().coerceAtLeast(0f)
        playerContainer.invalidateOutline()

        btnPopupPlayPause.text = if (wasPlaying) "⏸" else "▶"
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
            (function injectRoundedIcons() {
                if (!document.head || document.getElementById('pt-rounded-icons')) return;
                var rs = document.createElement('style');
                rs.id = 'pt-rounded-icons';
                rs.textContent = 'ytm-profile-icon, .profile-icon-img, ytm-channel-thumbnail-with-link-renderer img, .yt-spec-avatar-shape__avatar-size-medium { border-radius: 50% !important; overflow: hidden !important; } ytm-mobile-topbar-renderer button, ytm-pivot-bar-item-renderer, .icon-button, ytm-slim-video-action-bar-renderer button, .yt-spec-button-shape-next { border-radius: 999px !important; } ytm-chip-cloud-chip-renderer .chip-container, ytm-comment-teaser-renderer { border-radius: 16px !important; } ';
                document.head.appendChild(rs);
            })();

                if (!document.head || document.getElementById('pt-browse-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-browse-css';
                s.textContent =
                    'ytm-pivot-bar-item-renderer:last-child, ytm-topbar-menu-button-renderer, ytm-app-banner, .open-app-button, a[href*="accounts.google.com"], ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-ad-slot-renderer, ad-slot-renderer { display: none !important; } ' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer { background: rgba(255, 255, 255, 0.42) !important; backdrop-filter: blur(10px) !important; -webkit-backdrop-filter: blur(10px) !important; border-color: rgba(0, 0, 0, 0.08) !important; } ' +
                    'ytm-chip-cloud-chip-renderer .chip-container { border-radius: 12px !important; background: rgba(0, 0, 0, 0.06) !important; border: 1px solid rgba(0, 0, 0, 0.08) !important; } ' +
                    '@media (prefers-color-scheme: dark) { ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer { background: rgba(18, 18, 24, 0.42) !important; border-color: rgba(255, 255, 255, 0.14) !important; } ytm-chip-cloud-chip-renderer .chip-container { background: rgba(255, 255, 255, 0.10) !important; border: 1px solid rgba(255, 255, 255, 0.14) !important; } } ' +
                    'html[dark] ytm-mobile-topbar-renderer, html[dark] .mobile-topbar-header, html[dark] ytm-pivot-bar-renderer { background: rgba(18, 18, 24, 0.42) !important; border-color: rgba(255, 255, 255, 0.14) !important; } ' +
                    'ytm-media-item .media-item-thumbnail-container, ytm-thumbnail-overlay-time-status-renderer, .video-thumbnail-container-large { border-radius: 14px !important; overflow: hidden !important; }';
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


            (function() {
                if (window.__ptSwipeSearch) return;
                window.__ptSwipeSearch = true;
                var KEY = 'pt_del_q';
                var ROW_SEL = 'li.sbsb_c, ytm-search-suggestion-renderer, yt-search-suggestion-renderer, [role="option"], .sbsb_b > li, [class*="search-suggestion"], [class*="searchbox-suggestion"], [class*="SearchboxComponentSuggestion"], [class*="SuggestionComponent"], .suggestion-item';
                var REM_SEL = 'button[aria-label*="Remove"], button[aria-label*="Delete"], button[aria-label*="remove"], button[aria-label*="delete"], button[aria-label*="દૂર"], button[aria-label*="હટાવો"], button[aria-label*="हटा"], .sbsb_i, a.sbsb_i, button[class*="remove"], button[class*="delete"]';
                var BAD_SEL = 'ytm-media-item, ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-compact-video-renderer, ytm-reel-item-renderer';
                function norm(s) {
                    return String(s || '').replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim().toLowerCase();
                }
                function getDel() {
                    try { return JSON.parse(localStorage.getItem(KEY) || '[]'); } catch(e) { return []; }
                }
                function scrubStore(q) {
                    if (!q) return;
                    [localStorage, sessionStorage].forEach(function(st) {
                        try {
                            Object.keys(st).forEach(function(k) {
                                if (k === KEY || k.indexOf('pt_') === 0) return;
                                var v = st.getItem(k);
                                if (!v || v.toLowerCase().indexOf(q) === -1) return;
                                try {
                                    var parsed = JSON.parse(v);
                                    if (Array.isArray(parsed)) {
                                        var flt = parsed.filter(function(x) {
                                            var txt = typeof x === 'string' ? x : (x && (x.query || x.text || x.q || x[0]) ? (x.query || x.text || x.q || x[0]) : JSON.stringify(x));
                                            return norm(txt) !== q;
                                        });
                                        if (flt.length !== parsed.length) st.setItem(k, JSON.stringify(flt));
                                    } else if (parsed && typeof parsed === 'object' && k.toLowerCase().indexOf('search') !== -1) {
                                        st.removeItem(k);
                                    }
                                } catch(e2) {
                                    if (k.toLowerCase().indexOf('search') !== -1 || k.toLowerCase().indexOf('history') !== -1) st.removeItem(k);
                                }
                            });
                        } catch(e) {}
                    });
                }
                function addDel(q) {
                    q = norm(q);
                    if (!q) return;
                    try {
                        var a = getDel();
                        if (a.indexOf(q) === -1) {
                            a.push(q);
                            if (a.length > 500) a = a.slice(-500);
                            localStorage.setItem(KEY, JSON.stringify(a));
                        }
                    } catch(e) {}
                    scrubStore(q);
                }
                getDel().forEach(scrubStore);
                function filterSuggestData(data) {
                    try {
                        var del = getDel();
                        if (!del.length || !Array.isArray(data) || !Array.isArray(data[1])) return data;
                        data[1] = data[1].filter(function(item) {
                            var raw = Array.isArray(item) ? item[0] : (typeof item === 'string' ? item : '');
                            var t = norm(raw);
                            return !t || del.indexOf(t) === -1;
                        });
                    } catch(e) {}
                    return data;
                }
                function wrapJsonpCb(src) {
                    try {
                        if (!src || src.indexOf('/complete/search') === -1) return;
                        var m = src.match(/[?&](?:callback|jsonp)=([^&]+)/i);
                        if (!m) return;
                        var path = decodeURIComponent(m[1]).split('.');
                        var obj = window;
                        for (var i = 0; i < path.length - 1; i++) {
                            if (!obj || !obj[path[i]]) return;
                            obj = obj[path[i]];
                        }
                        var fnName = path[path.length - 1];
                        var origFn = obj && obj[fnName];
                        if (typeof origFn === 'function' && !origFn.__ptWrapped) {
                            var wrapped = function(data) { return origFn.call(this, filterSuggestData(data)); };
                            wrapped.__ptWrapped = true;
                            obj[fnName] = wrapped;
                        }
                    } catch(e) {}
                }
                ['appendChild', 'insertBefore'].forEach(function(mName) {
                    var orig = Node.prototype[mName];
                    if (!orig) return;
                    Node.prototype[mName] = function(node) {
                        try { if (node && node.tagName === 'SCRIPT' && node.src) wrapJsonpCb(node.src); } catch(e) {}
                        return orig.apply(this, arguments);
                    };
                });
                if (window.fetch) {
                    var origF = window.fetch;
                    window.fetch = function() {
                        var u = (arguments[0] && arguments[0].url) ? arguments[0].url : String(arguments[0] || '');
                        if (u.indexOf('/complete/search') !== -1) {
                            return origF.apply(this, arguments).then(function(res) {
                                return res.clone().text().then(function(txt) {
                                    var si = txt.indexOf('['), ei = txt.lastIndexOf(']');
                                    if (si !== -1 && ei > si) {
                                        var out = txt.slice(0, si) + JSON.stringify(filterSuggestData(JSON.parse(txt.slice(si, ei + 1)))) + txt.slice(ei + 1);
                                        return new Response(out, { status: res.status, statusText: res.statusText, headers: res.headers });
                                    }
                                    return res;
                                }).catch(function() { return res; });
                            });
                        }
                        return origF.apply(this, arguments);
                    };
                }
                if (window.XMLHttpRequest) {
                    var oxo = XMLHttpRequest.prototype.open;
                    XMLHttpRequest.prototype.open = function(m, u) { this.__ptSu = String(u || ''); return oxo.apply(this, arguments); };
                    var desc = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'responseText');
                    if (desc && desc.get) {
                        Object.defineProperty(XMLHttpRequest.prototype, 'responseText', {
                            get: function() {
                                var txt = desc.get.call(this);
                                try {
                                    if (this.__ptSu && this.__ptSu.indexOf('/complete/search') !== -1 && txt) {
                                        var si = txt.indexOf('['), ei = txt.lastIndexOf(']');
                                        if (si !== -1 && ei > si) return txt.slice(0, si) + JSON.stringify(filterSuggestData(JSON.parse(txt.slice(si, ei + 1)))) + txt.slice(ei + 1);
                                    }
                                } catch(e) {}
                                return txt;
                            }, configurable: true
                        });
                    }
                }
                function getQ(row) {
                    try {
                        var cl = row.cloneNode(true);
                        cl.querySelectorAll(REM_SEL + ', button').forEach(function(x){ x.remove(); });
                        var t = norm(cl.textContent);
                        if (t) return t;
                    } catch(e) {}
                    return norm(row.innerText || row.textContent);
                }
                function getRow(t) {
                    if (t && t.nodeType === 3) t = t.parentElement;
                    if (!t || !t.closest || t.closest('input,' + BAD_SEL + ',' + REM_SEL)) return null;
                    var r = t.closest(ROW_SEL);
                    if (r) return r;
                    var inp = document.querySelector('input[name="search_query"], input.searchbox-input, input[type="search"]');
                    if (!inp || inp.offsetParent === null) return null;
                    var box = t.closest('.sbsb_a, .sbsb_b, [role="listbox"], ytm-searchbox-suggestions-renderer, .searchbox-suggestions, [class*="suggestions"], [class*="Suggestions"]');
                    if (!box) return null;
                    var el = t;
                    while (el && el.parentElement && el.parentElement !== box) el = el.parentElement;
                    if (el && el.tagName !== 'UL' && el.tagName !== 'OL' && el.offsetHeight > 24 && el.offsetHeight < 110 && !el.querySelector('li, [role="option"]')) return el;
                    return null;
                }
                function hideDeleted() {
                    var a = getDel();
                    if (!a.length) return;
                    var rows = document.querySelectorAll(ROW_SEL);
                    for (var i = 0; i < rows.length; i++) {
                        var r = rows[i];
                        if (r.closest && r.closest(BAD_SEL)) continue;
                        var q = getQ(r);
                        if (q && a.indexOf(q) !== -1) {
                            r.setAttribute('data-pt-hidden', '1');
                            r.style.setProperty('display', 'none', 'important');
                        } else if (r.getAttribute('data-pt-hidden') === '1') {
                            r.removeAttribute('data-pt-hidden');
                            r.style.removeProperty('display');
                            r.style.transform = ''; r.style.opacity = '';
                            r.style.backgroundColor = ''; r.style.transition = '';
                        }
                    }
                }
                var mo = new MutationObserver(function() {
                    var inp = document.querySelector('input[name="search_query"], input.searchbox-input, input[type="search"]');
                    if (inp && inp.offsetParent !== null) hideDeleted();
                });
                if (document.documentElement) mo.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
                document.addEventListener('focusin', hideDeleted, true);
                var act = null, sx = 0, sy = 0, dx = 0, swp = false;
                document.addEventListener('touchstart', function(e) {
                    if (!e.touches || e.touches.length !== 1) return;
                    act = getRow(e.target);
                    if (!act) return;
                    sx = e.touches[0].clientX; sy = e.touches[0].clientY;
                    dx = 0; swp = false;
                }, { passive: true, capture: true });
                document.addEventListener('touchmove', function(e) {
                    if (!act || !e.touches || e.touches.length !== 1) return;
                    dx = e.touches[0].clientX - sx;
                    var dy = e.touches[0].clientY - sy;
                    if (!swp) {
                        if (Math.abs(dy) > 12 && Math.abs(dy) > Math.abs(dx)) { act = null; return; }
                        if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.2) swp = true;
                        else return;
                    }
                    if (e.cancelable) e.preventDefault();
                    var p = Math.min(1, Math.abs(dx) / 140);
                    act.style.transition = 'none';
                    act.style.transform = 'translateX(' + dx + 'px)';
                    act.style.opacity = String(1 - p * 0.55);
                    act.style.backgroundColor = 'rgba(220,38,38,' + (p * 0.35).toFixed(2) + ')';
                }, { passive: false, capture: true });
                function finish() {
                    if (!act) return;
                    var r = act; act = null;
                    if (!swp) return;
                    swp = false;
                    var th = Math.min(90, Math.max(60, (r.offsetWidth || 300) * 0.28));
                    if (Math.abs(dx) >= th) {
                        window.__ptBlockClickUntil = Date.now() + 450;
                        addDel(getQ(r));
                        r.style.transition = 'transform 0.2s ease, opacity 0.2s ease';
                        r.style.transform = 'translateX(' + (dx > 0 ? '110%' : '-110%') + ')';
                        r.style.opacity = '0';
                        setTimeout(function() {
                            var rb = r.querySelector(REM_SEL);
                            if (rb) {
                                var pb = window.__ptBlockClickUntil;
                                window.__ptBlockClickUntil = 0;
                                try { rb.click(); } catch(e) {}
                                window.__ptBlockClickUntil = pb;
                            }
                            r.setAttribute('data-pt-hidden', '1');
                            r.style.transform = ''; r.style.opacity = '';
                            r.style.backgroundColor = ''; r.style.transition = '';
                            r.style.setProperty('display', 'none', 'important');
                        }, 190);
                    } else {
                        r.style.transition = 'transform 0.18s ease, opacity 0.18s ease';
                        r.style.transform = ''; r.style.opacity = ''; r.style.backgroundColor = '';
                    }
                }
                document.addEventListener('touchend', finish, { passive: true, capture: true });
                document.addEventListener('touchcancel', finish, { passive: true, capture: true });
                document.addEventListener('click', function(e) {
                    if (window.__ptBlockClickUntil && Date.now() < window.__ptBlockClickUntil) {
                        e.preventDefault(); e.stopPropagation(); e.stopImmediatePropagation();
                    }
                }, true);
            })();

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
            (function injectRoundedIcons() {
                if (!document.head || document.getElementById('pt-rounded-icons')) return;
                var rs = document.createElement('style');
                rs.id = 'pt-rounded-icons';
                rs.textContent = 'ytm-profile-icon, .profile-icon-img, ytm-channel-thumbnail-with-link-renderer img, .yt-spec-avatar-shape__avatar-size-medium { border-radius: 50% !important; overflow: hidden !important; } ytm-mobile-topbar-renderer button, ytm-pivot-bar-item-renderer, .icon-button, ytm-slim-video-action-bar-renderer button, .yt-spec-button-shape-next { border-radius: 999px !important; } ytm-chip-cloud-chip-renderer .chip-container, ytm-comment-teaser-renderer { border-radius: 16px !important; } ';
                document.head.appendChild(rs);
            })();

                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module, .ytp-unmute, button.ytp-unmute, .ytp-unmute-inner, .ytm-mute-button, button[aria-label*="Unmute"] { display: none !important; height: 0 !important; }' +
                    'body, ytm-app, .page-container, ytm-watch, #player-container-id, .player-container { top: 0 !important; margin-top: 0 !important; padding-top: 0 !important; }' +
                    'ytm-video-with-context-renderer .media-item-thumbnail-container { border-radius: 12px !important; overflow: hidden !important; }' +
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
                try {
                    window._lact = Date.now();
                    var dlgs = document.querySelectorAll('ytm-confirm-dialog-renderer, tp-yt-paper-dialog, .yt-confirm-dialog-renderer');
                    for (var d = 0; d < dlgs.length; d++) {
                        var txt = (dlgs[d].innerText || '').toLowerCase();
                        if (txt.indexOf('continue') !== -1 || txt.indexOf('paused') !== -1 || txt.indexOf('watching') !== -1) {
                            var okBtn = dlgs[d].querySelector('button[aria-label*="Yes"], button[aria-label*="Continue"], .yt-spec-button-shape-next--filled, button');
                            if (okBtn) okBtn.click();
                            var vv = document.querySelector('video');
                            if (vv && vv.paused && !vv.ended) vv.play().catch(function(){});
                        }
                    }
                    var v5 = document.querySelector('video');
                    if (v5 && !v5.paused && !v5.ended) {
                        if (!window.__pt5hStart) window.__pt5hStart = Date.now();
                        if (Date.now() - window.__pt5hStart >= 18000000) {
                            window.__pt5hStart = 0;
                            v5.pause();
                        }
                    } else {
                        window.__pt5hStart = 0;
                    }
                } catch(e) {}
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
                            if (location.pathname === '/watch' && vid) {
                                try {
                                    if (sessionStorage.getItem('pt_need_resume') === '1' && sessionStorage.getItem('pt_resume_vid') === vid) {
                                        var savedT = parseFloat(sessionStorage.getItem('pt_resume_time') || '0');
                                        if (savedT > 2 && v.readyState >= 1) {
                                            sessionStorage.removeItem('pt_need_resume');
                                            if (Math.abs(v.currentTime - savedT) > 2) {
                                                v.currentTime = savedT;
                                            }
                                            if (v.paused && !v.ended) v.play().catch(function(){});
                                        }
                                    } else if (v.currentTime > 2) {
                                        sessionStorage.setItem('pt_resume_vid', vid);
                                        sessionStorage.setItem('pt_resume_time', String(v.currentTime));
                                    }
                                } catch(e) {}
                            }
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
