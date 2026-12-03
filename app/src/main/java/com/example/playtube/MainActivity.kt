package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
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
import androidx.activity.OnBackPressedCallback
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.ByteArrayInputStream
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val ACTION_PIP_PREV = "com.example.playtube.PIP_PREV"
        private const val ACTION_PIP_PLAY_PAUSE = "com.example.playtube.PIP_PLAY_PAUSE"
        private const val ACTION_PIP_NEXT = "com.example.playtube.PIP_NEXT"
    }

    private lateinit var rootContainer: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webView: WebView

    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var currentUrl: String = "https://m.youtube.com/"
    private var isInPipMode: Boolean = false

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PREV -> executeMediaCommand("PREV", 0L)
                ACTION_PIP_PLAY_PAUSE -> executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
                ACTION_PIP_NEXT -> executeMediaCommand("NEXT", 0L)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }

        val pipFilter = IntentFilter().apply {
            addAction(ACTION_PIP_PREV)
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_NEXT)
        }
        ContextCompat.registerReceiver(this, pipReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        window.statusBarColor = Color.parseColor("#0F0F0F")
        window.navigationBarColor = Color.parseColor("#0F0F0F")

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setColorSchemeColors(Color.RED, Color.WHITE)
            setProgressBackgroundColorSchemeColor(Color.parseColor("#202020"))
        }

        webView = object : WebView(this) {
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

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                updateSwipeRefreshEnabled(scrollY)
            }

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
                    if (customFullscreenView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customFullscreenView = view
                    customViewCallback = callback
                    swipeRefresh.isEnabled = false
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
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    if (isAdOrTrackerUrl(u)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            204,
                            "No Content",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    val lower = u.lowercase(Locale.US)
                    return lower.startsWith("intent://") ||
                        lower.startsWith("vnd.youtube") ||
                        lower.startsWith("market://") ||
                        lower.contains("accounts.google.com") ||
                        lower.contains("/servicelogin")
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                        updateSwipeRefreshEnabled(webView.scrollY)
                        view?.evaluateJavascript(buildSyncRouteJs(), null)
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                        updateSwipeRefreshEnabled(webView.scrollY)
                    }
                    view?.evaluateJavascript(buildYouTubeEnhanceJs(), null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                    }
                    swipeRefresh.isRefreshing = false
                    updateSwipeRefreshEnabled(webView.scrollY)
                    view?.evaluateJavascript(buildYouTubeEnhanceJs(), null)
                    view?.evaluateJavascript(buildSyncRouteJs(), null)
                    CookieManager.getInstance().flush()
                }
            }
        }

        swipeRefresh.addView(webView)
        swipeRefresh.setOnRefreshListener {
            if (isHomeUrl(currentUrl)) {
                webView.reload()
            } else {
                swipeRefresh.isRefreshing = false
            }
        }

        rootContainer.addView(swipeRefresh)
        setContentView(rootContainer)

        PlayBridge.commandListener = { cmd, argMs ->
            runOnUiThread { executeMediaCommand(cmd, argMs) }
        }

        PlayBridge.pipUpdater = {
            runOnUiThread {
                if (isInPipMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        setPictureInPictureParams(buildPipParams())
                    } catch (_: Exception) {}
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
                    isWatchUrl(currentUrl) && PlayBridge.isPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                        enterVideoPip()
                    }
                    webView.canGoBack() -> webView.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        webView.loadUrl("https://m.youtube.com/")
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "PLAY" -> webView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.play().catch(function(){});}})();",
                null
            )
            "PAUSE" -> webView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.pause();}})();",
                null
            )
            "NEXT" -> webView.evaluateJavascript(
                "(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();",
                null
            )
            "PREV" -> webView.evaluateJavascript(
                "(function(){var b=document.querySelector('.ytp-prev-button, button[aria-label*=\"Previous\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v){v.currentTime=0;}}})();",
                null
            )
            "SEEK" -> {
                val sec = argMs / 1000.0
                webView.evaluateJavascript(
                    "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=$sec;}})();",
                    null
                )
            }
            "FWD" -> webView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})();",
                null
            )
            "REW" -> webView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10);}})();",
                null
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(): PictureInPictureParams {
        val prevPi = PendingIntent.getBroadcast(
            this, 201, Intent(ACTION_PIP_PREV).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPausePi = PendingIntent.getBroadcast(
            this, 202, Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextPi = PendingIntent.getBroadcast(
            this, 203, Intent(ACTION_PIP_NEXT).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseIcon = if (PlayBridge.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseTitle = if (PlayBridge.isPlaying) "Pause" else "Play"

        val actions = listOf(
            RemoteAction(Icon.createWithResource(this, android.R.drawable.ic_media_previous), "Prev", "Previous", prevPi),
            RemoteAction(Icon.createWithResource(this, playPauseIcon), playPauseTitle, playPauseTitle, playPausePi),
            RemoteAction(Icon.createWithResource(this, android.R.drawable.ic_media_next), "Next", "Next", nextPi)
        )

        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actions)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun enterVideoPip() {
        try {
            webView.evaluateJavascript("document.documentElement.classList.add('pt-pip-mode');", null)
            enterPictureInPictureMode(buildPipParams())
        } catch (_: Exception) {}
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isWatchUrl(currentUrl) && PlayBridge.isPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            enterVideoPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        updateSwipeRefreshEnabled(webView.scrollY)
        if (isInPictureInPictureMode) {
            webView.evaluateJavascript(
                "(function(){document.documentElement.classList.add('pt-pip-mode');var v=document.querySelector('video');if(v&&v.paused&&!v.ended){v.play().catch(function(){});}})();",
                null
            )
        } else {
            webView.evaluateJavascript(
                "(function(){document.documentElement.classList.remove('pt-pip-mode');window.scrollTo(0,0);})();",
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

    private fun isWatchUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.contains("/watch")
    }

    private fun updateSwipeRefreshEnabled(scrollY: Int) {
        swipeRefresh.isEnabled =
            (isHomeUrl(currentUrl) && scrollY == 0 && customFullscreenView == null && !isInPipMode)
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
        try {
            customViewCallback?.onCustomViewHidden()
        } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        updateSwipeRefreshEnabled(webView.scrollY)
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
            u.contains("/pagead/adview") ||
            u.contains("/pagead/conversion")
    }

    private fun buildSyncRouteJs(): String = """
        (function() {
            var isWatch = location.pathname.indexOf('/watch') === 0;
            if (isWatch) {
                document.documentElement.classList.add('pt-watch-page');
                document.documentElement.style.setProperty('--ytm-header-height', '0px');
            } else {
                document.documentElement.classList.remove('pt-watch-page');
                document.documentElement.style.removeProperty('--ytm-header-height');
            }
        })();
    """.trimIndent()

    private fun buildYouTubeEnhanceJs(): String = """
        (function() {
            if (window.__ptInjected) return;
            window.__ptInjected = true;

            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            function stripAds(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    if (obj.adPlacements) obj.adPlacements = [];
                    if (obj.playerAds) obj.playerAds = [];
                    if (obj.adSlots) obj.adSlots = [];
                } catch(e) {}
                return obj;
            }

            if (window.ytInitialPlayerResponse) {
                stripAds(window.ytInitialPlayerResponse);
            }

            var origFetch = window.fetch;
            if (origFetch) {
                window.fetch = function() {
                    var url = (arguments[0] && arguments[0].url) ? arguments[0].url : String(arguments[0] || '');
                    if (url.indexOf('/youtubei/v1/player') !== -1) {
                        return origFetch.apply(this, arguments).then(function(res) {
                            return res.clone().json().then(function(data) {
                                stripAds(data);
                                return new Response(JSON.stringify(data), {
                                    status: res.status,
                                    statusText: res.statusText,
                                    headers: res.headers
                                });
                            }).catch(function() { return res; });
                        });
                    }
                    return origFetch.apply(this, arguments);
                };
            }

            function injectCleanCss() {
                if (!document.head || document.getElementById('pt-clean-css')) return;
                var style = document.createElement('style');
                style.id = 'pt-clean-css';
                style.textContent =
                    'html.pt-watch-page { --ytm-header-height: 0px !important; }' +
                    'html.pt-watch-page ytm-mobile-topbar-renderer, html.pt-watch-page .mobile-topbar-header, html.pt-watch-page header, html.pt-watch-page .sticky-player-spacer { display: none !important; height: 0 !important; min-height: 0 !important; }' +
                    'html.pt-watch-page body, html.pt-watch-page ytm-app, html.pt-watch-page .page-container, html.pt-watch-page ytm-watch, html.pt-watch-page #player-container-id, html.pt-watch-page .player-container { top: 0 !important; margin-top: 0 !important; padding-top: 0 !important; }' +
                    'html.pt-pip-mode body, html.pt-pip-mode ytm-app { overflow: hidden !important; background: #000 !important; }' +
                    'html.pt-pip-mode .watch-below-the-player, html.pt-pip-mode ytm-single-column-watch-next-results-renderer, html.pt-pip-mode ytm-pivot-bar-renderer, html.pt-pip-mode ytm-mobile-topbar-renderer { display: none !important; }' +
                    'html.pt-pip-mode #player-container-id { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; z-index: 9999 !important; background: #000 !important; }' +
                    'html.pt-pip-mode #player, html.pt-pip-mode .html5-video-player, html.pt-pip-mode video { width: 100% !important; height: 100% !important; object-fit: contain !important; }' +
                    'ytm-pivot-bar-item-renderer:last-child { display: none !important; }' +
                    'ytm-topbar-menu-button-renderer, ytm-app-banner, .open-app-button, a[href*="accounts.google.com"], button[aria-label*="Sign in"], button[aria-label*="Account"], ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer { display: none !important; }' +
                    'ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module { display: none !important; }';
                document.head.appendChild(style);
            }
            injectCleanCss();

            function syncRouteClass() {
                if (location.pathname.indexOf('/watch') === 0) {
                    document.documentElement.classList.add('pt-watch-page');
                    document.documentElement.style.setProperty('--ytm-header-height', '0px');
                } else {
                    document.documentElement.classList.remove('pt-watch-page');
                    document.documentElement.style.removeProperty('--ytm-header-height');
                }
            }
            syncRouteClass();

            function getCurrentVideoId() {
                try {
                    var u = new URL(location.href);
                    return u.searchParams.get('v') || '';
                } catch(e) { return ''; }
            }

            function hookVideoElement(v) {
                if (!v || v.__ptFastHook) return;
                v.__ptFastHook = true;
                v.addEventListener('loadedmetadata', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && v.paused && !v.ended) {
                        v.muted = false;
                        v.volume = 1.0;
                        v.play().catch(function(){});
                    }
                });
                v.addEventListener('canplay', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && !v.__ptAutoStarted && v.paused && !v.ended) {
                        v.__ptAutoStarted = true;
                        v.muted = false;
                        v.volume = 1.0;
                        v.play().catch(function(){});
                    }
                });
            }

            var wasAd = false;
            var lastSyncTime = 0;
            setInterval(function() {
                injectCleanCss();
                syncRouteClass();
                var player = document.querySelector('#movie_player, .html5-video-player');
                var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                var v = document.querySelector('video');
                if (v) hookVideoElement(v);

                if (isAd) {
                    wasAd = true;
                    var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[class*="skip"]');
                    if (skip) try { skip.click(); } catch(e) {}
                    if (v && isFinite(v.duration) && v.duration > 0.5) {
                        v.muted = true;
                        try {
                            if (v.currentTime < v.duration - 0.3) v.currentTime = v.duration - 0.1;
                            v.playbackRate = 16.0;
                        } catch(e) {}
                    }
                } else if (v) {
                    if (wasAd) {
                        wasAd = false;
                        try {
                            v.playbackRate = 1.0;
                            v.muted = false;
                            v.volume = 1.0;
                            if (v.paused && !v.ended) v.play().catch(function(){});
                        } catch(e) {}
                    } else if (v.playbackRate !== 1.0) {
                        try { v.playbackRate = 1.0; } catch(e) {}
                    }
                }

                if (v && window.PlayTubeBridge) {
                    var vid = getCurrentVideoId();
                    var titleEl = document.querySelector('h2.slim-video-information-title, .slim-video-information-title, h1');
                    var chEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
                    var title = titleEl ? titleEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                    var ch = chEl ? chEl.innerText.trim() : 'YouTube';
                    var playing = !v.paused && !v.ended;
                    var posMs = Math.floor((v.currentTime || 0) * 1000);
                    var durMs = Math.floor((isFinite(v.duration) ? v.duration : 0) * 1000);
                    var now = Date.now();
                    if (window.__ptLastVid !== vid || window.__ptLastTitle !== title || window.__ptLastPlaying !== playing || (now - lastSyncTime > 1500)) {
                        window.__ptLastVid = vid;
                        window.__ptLastTitle = title;
                        window.__ptLastPlaying = playing;
                        lastSyncTime = now;
                        PlayTubeBridge.onVideoState(vid, title || 'PlayTube', ch || 'YouTube', playing, posMs, durMs);
                    }
                }
            }, 350);
        })();
    """.trimIndent()

    override fun onDestroy() {
        PlayBridge.commandListener = null
        PlayBridge.pipUpdater = null
        try { unregisterReceiver(pipReceiver) } catch (_: Exception) {}
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
