package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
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
    private lateinit var popupControlsBar: LinearLayout
    private lateinit var btnPopupPlayPause: TextView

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

        // 2. Player Container (Full Watch Mode <-> Movable In-App Popup Mode)
        playerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            elevation = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        playerWebView = createConfiguredWebView().apply {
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
                        if (playing) {
                            startBackgroundService()
                            CookieManager.getInstance().flush()
                        }
                    }
                }
            }, "PlayTubeBridge")

            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (isPopupMode) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    if (customFullscreenView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customFullscreenView = view
                    customViewCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    rootContainer.addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    view.bringToFront()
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
                    CookieManager.getInstance().flush()
                }
            }

            // Swipe down on the top video area -> Open In-App Popup (never landscape)
            var downY = 0f
            var downX = 0f
            var trackSwipe = false
            setOnTouchListener { _, ev ->
                if (!isPopupMode && customFullscreenView == null) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY
                            downX = ev.rawX
                            trackSwipe = ev.y < dp(280)
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (trackSwipe) {
                                val dy = ev.rawY - downY
                                val dx = abs(ev.rawX - downX)
                                if (dy > dp(55) && dy > dx * 1.3f) {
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

        // Minimal Popup Top Bar: Drag anywhere to move, Tap to expand, ONLY "✕" button on right
        popupControlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#B3141414"))
            setPadding(dp(6), dp(2), dp(6), dp(2))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(30),
                Gravity.TOP
            )
        }

        btnPopupPlayPause = TextView(this).apply {
            text = if (PlayBridge.isPlaying) "⏸" else "▶"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(0), dp(10), dp(0))
            setOnClickListener {
                executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
            }
        }
        popupControlsBar.addView(btnPopupPlayPause)

        val btnClose = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(0), dp(8), dp(0))
            setOnClickListener { closePlayer() }
        }
        popupControlsBar.addView(btnClose)

        // Drag to move popup, quick tap on bar to expand back to full watch screen
        var dX = 0f
        var dY = 0f
        var startRawX = 0f
        var startRawY = 0f
        var moved = false
        popupControlsBar.setOnTouchListener { _, ev ->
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
                    val newX = (ev.rawX + dX).coerceIn(0f, (rootContainer.width - playerContainer.width).toFloat().coerceAtLeast(0f))
                    val newY = (ev.rawY + dY).coerceIn(0f, (rootContainer.height - playerContainer.height).toFloat().coerceAtLeast(0f))
                    playerContainer.x = newX
                    playerContainer.y = newY
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) expandFromPopup()
                }
            }
            true
        }

        playerContainer.addView(popupControlsBar)
        rootContainer.addView(playerContainer)
        setContentView(rootContainer)

        PlayBridge.commandListener = { cmd, argMs ->
            runOnUiThread { executeMediaCommand(cmd, argMs) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
                    isPlayerVisible && !isPopupMode -> enterInAppPopup()
                    browseWebView.canGoBack() -> browseWebView.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        browseWebView.loadUrl("https://m.youtube.com/")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPlayerVisible) {
            keepVideoPlayingAfterRotate()
        }
    }

    private fun keepVideoPlayingAfterRotate() {
        playerWebView.onResume()
        val js = "(function(){window.__ptKeepPlayingUntil=Date.now()+3500;var v=document.querySelector('video');if(v&&!v.ended){try{v.muted=false;v.volume=1.0;v.playbackRate=1.0;}catch(e){}if(v.paused){v.play().catch(function(){});}}})();"
        playerWebView.evaluateJavascript(js, null)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 180L)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 600L)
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
        isPopupMode = true
        val popW = dp(240)
        val popH = dp(166)
        val lp = FrameLayout.LayoutParams(popW, popH)
        playerContainer.layoutParams = lp
        playerContainer.x = (rootContainer.width - popW - dp(12)).toFloat().coerceAtLeast(0f)
        playerContainer.y = (rootContainer.height - popH - dp(72)).toFloat().coerceAtLeast(0f)
        playerContainer.background = GradientDrawable().apply {
            setColor(Color.BLACK)
            setStroke(dp(2), Color.WHITE)
            cornerRadius = dp(10).toFloat()
        }
        playerContainer.setPadding(dp(2), dp(2), dp(2), dp(2))
        (playerWebView.layoutParams as FrameLayout.LayoutParams).topMargin = dp(30)
        playerWebView.requestLayout()
        btnPopupPlayPause.text = if (PlayBridge.isPlaying) "⏸" else "▶"
        popupControlsBar.visibility = View.VISIBLE
        popupControlsBar.bringToFront()
        playerWebView.evaluateJavascript("document.documentElement.classList.add('pt-popup-mode');", null)
        keepVideoPlayingAfterRotate()
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun expandFromPopup() {
        isPopupMode = false
        popupControlsBar.visibility = View.GONE
        playerContainer.x = 0f
        playerContainer.y = 0f
        playerContainer.setPadding(0, 0, 0, 0)
        playerContainer.setBackgroundColor(Color.BLACK)
        playerContainer.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        (playerWebView.layoutParams as FrameLayout.LayoutParams).topMargin = 0
        playerWebView.requestLayout()
        playerWebView.evaluateJavascript("document.documentElement.classList.remove('pt-popup-mode');window.scrollTo(0,0);", null)
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun closePlayer() {
        isPlayerVisible = false
        isPopupMode = false
        popupControlsBar.visibility = View.GONE
        playerContainer.visibility = View.GONE
        playerWebView.loadUrl("about:blank")
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
        updateSwipeRefreshEnabled(browseWebView.scrollY)
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "PLAY" -> playerWebView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.volume=1.0;v.play().catch(function(){});}})();",
                null
            )
            "PAUSE" -> playerWebView.evaluateJavascript(
                "(function(){window.__ptKeepPlayingUntil=0;var v=document.querySelector('video');if(v){v.pause();}})();",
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
        customFullscreenView?.let { rootContainer.removeView(it) }
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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
                    'ytm-pivot-bar-item-renderer:last-child, ytm-topbar-menu-button-renderer, ytm-app-banner, .open-app-button, a[href*="accounts.google.com"], ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-ad-slot-renderer, ad-slot-renderer { display: none !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            setInterval(injectCss, 1000);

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

            // 1. Force 144p (tiny) default video quality in localStorage (audio stays high via DASH)
            try {
                var exp = Date.now() + 31536000000;
                localStorage.setItem('yt-player-quality', JSON.stringify({ data: 'tiny', expiration: exp, creation: Date.now() }));
            } catch(e) {}

            // 2. Keep background playback alive
            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            // 3. Fast Ad Strip from Player JSON
            function stripAds(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    if (obj.adPlacements) obj.adPlacements = [];
                    if (obj.playerAds) obj.playerAds = [];
                    if (obj.adSlots) obj.adSlots = [];
                    if (obj.adBreakHeartbeatParams) delete obj.adBreakHeartbeatParams;
                } catch(e) {}
                return obj;
            }
            if (window.ytInitialPlayerResponse) stripAds(window.ytInitialPlayerResponse);

            var origFetch = window.fetch;
            if (origFetch) {
                window.fetch = function() {
                    var url = (arguments[0] && arguments[0].url) ? arguments[0].url : String(arguments[0] || '');
                    if (url.indexOf('/youtubei/v1/player') !== -1) {
                        return origFetch.apply(this, arguments).then(function(res) {
                            return res.clone().json().then(function(data) {
                                stripAds(data);
                                return new Response(JSON.stringify(data), { status: res.status, statusText: res.statusText, headers: res.headers });
                            }).catch(function() { return res; });
                        });
                    }
                    return origFetch.apply(this, arguments);
                };
            }

            // 4. Clean CSS (no top gap, no ads, no mute button, clean popup)
            function injectCss() {
                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module, .ytp-unmute, button.ytp-unmute, .ytp-unmute-inner, .ytm-mute-button, button[aria-label*="Unmute"] { display: none !important; height: 0 !important; }' +
                    'body, ytm-app, .page-container, ytm-watch, #player-container-id, .player-container { top: 0 !important; margin-top: 0 !important; padding-top: 0 !important; }' +
                    'html.pt-popup-mode body, html.pt-popup-mode ytm-app { overflow: hidden !important; background: #000 !important; }' +
                    'html.pt-popup-mode .watch-below-the-player, html.pt-popup-mode ytm-single-column-watch-next-results-renderer { display: none !important; }' +
                    'html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode button[aria-label*="Caption"], html.pt-popup-mode button[aria-label*="Setting"], html.pt-popup-mode .ytm-closed-captioning-button, html.pt-popup-mode .player-settings-icon { display: none !important; }' +
                    'html.pt-popup-mode #player-container-id { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; z-index: 9999 !important; background: #000 !important; }' +
                    'html.pt-popup-mode #player, html.pt-popup-mode .html5-video-player, html.pt-popup-mode video { width: 100% !important; height: 100% !important; object-fit: contain !important; }';
                document.head.appendChild(s);
            }
            injectCss();

            var lastAppliedVid = '';
            function apply144pOnce(p, vid) {
                if (!p || !vid || lastAppliedVid === vid) return;
                try {
                    if (typeof p.setPlaybackQualityRange === 'function') {
                        p.setPlaybackQualityRange('tiny', 'tiny');
                    }
                    if (typeof p.setPlaybackQuality === 'function') {
                        p.setPlaybackQuality('tiny');
                    }
                    lastAppliedVid = vid;
                } catch(e) {}
            }

            var wasAd = false;
            function handleAdsAndUnmute() {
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
                            v.volume = 1.0;
                            if (p && typeof p.unMute === 'function') p.unMute();
                            if (v.paused && !v.ended) v.play().catch(function(){});
                        } catch(e) {}
                    } else {
                        if (v.playbackRate !== 1.0) {
                            try { v.playbackRate = 1.0; } catch(e) {}
                        }
                        if (v.muted || v.volume < 1.0) {
                            try {
                                v.muted = false;
                                v.volume = 1.0;
                                if (p && typeof p.unMute === 'function') p.unMute();
                            } catch(e) {}
                        }
                    }
                }
            }

            function hookVideo(v) {
                if (!v || v.__ptFast) return;
                v.__ptFast = true;
                v.addEventListener('volumechange', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && (v.muted || v.volume < 1.0)) {
                        try {
                            v.muted = false;
                            v.volume = 1.0;
                            if (p && typeof p.unMute === 'function') p.unMute();
                        } catch(e) {}
                    }
                });
                v.addEventListener('pause', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && !v.ended && Date.now() < (window.__ptKeepPlayingUntil || 0)) {
                        setTimeout(function() {
                            if (v.paused && !v.ended) {
                                v.muted = false;
                                v.volume = 1.0;
                                v.play().catch(function(){});
                            }
                        }, 120);
                    }
                });
                v.addEventListener('loadedmetadata', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!isAd) {
                        apply144pOnce(p, vid);
                        if (v.paused && !v.ended) {
                            v.muted = false;
                            v.volume = 1.0;
                            v.play().catch(function(){});
                        }
                    }
                });
            }

            // Lightweight 600ms interval (no heavy MutationObserver choking CPU)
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
                        if (window.__ptLastVid !== vid || window.__ptLastPlaying !== playing || (now - lastSync > 1800)) {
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
            }, 600);
        })();
    """.trimIndent()

    override fun onDestroy() {
        PlayBridge.commandListener = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
