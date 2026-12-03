package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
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

    private lateinit var rootContainer: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webView: WebView

    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var currentUrl: String = "https://m.youtube.com/"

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
                fun onVideoState(title: String, channel: String, playing: Boolean) {
                    PlayBridge.update(title, channel, playing)
                    runOnUiThread {
                        if (playing) {
                            startBackgroundService()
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
                    return u.startsWith("intent://") || u.startsWith("vnd.youtube") || u.startsWith("market://")
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                        updateSwipeRefreshEnabled(webView.scrollY)
                        applyAccountVisibilityJs()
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
                    applyAccountVisibilityJs()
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

        PlayBridge.commandListener = { cmd ->
            runOnUiThread {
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
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
                    webView.canGoBack() -> webView.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        webView.loadUrl("https://m.youtube.com/")
    }

    private fun isHomeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val clean = url.substringBefore("#").substringBefore("?").trimEnd('/')
        return clean == "https://m.youtube.com" || clean == "https://www.youtube.com"
    }

    private fun updateSwipeRefreshEnabled(scrollY: Int) {
        swipeRefresh.isEnabled = (isHomeUrl(currentUrl) && scrollY == 0 && customFullscreenView == null)
    }

    private fun isSignedInToYouTube(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://m.youtube.com").orEmpty()
        return cookies.contains("SAPISID=") || cookies.contains("__Secure-3PAPISID=")
    }

    private fun applyAccountVisibilityJs() {
        val hideAccount = isSignedInToYouTube()
        val js = if (hideAccount) {
            """
            (function(){
                if (!document.head) return;
                var s = document.getElementById('pt-hide-account');
                if (!s) {
                    s = document.createElement('style');
                    s.id = 'pt-hide-account';
                    s.textContent =
                        'ytm-topbar-menu-button-renderer, button[aria-label*="Account"], button[aria-label*="account"], a[href*="accounts.google.com"], ytm-pivot-bar-item-renderer:last-child { display: none !important; }';
                    document.head.appendChild(s);
                }
            })();
            """.trimIndent()
        } else {
            """
            (function(){
                var s = document.getElementById('pt-hide-account');
                if (s) s.remove();
            })();
            """.trimIndent()
        }
        webView.evaluateJavascript(js, null)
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
            u.contains("/youtubei/v1/log_event") ||
            u.contains("/pagead/") ||
            u.contains("/api/stats/ads")
    }

    private fun buildYouTubeEnhanceJs(): String = """
        (function() {
            if (window.__ptInjected) return;
            window.__ptInjected = true;

            // 1. Keep background playback alive
            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            // 2. Strip ads directly from YouTube player JSON (fetch hook)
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
                    return origFetch.apply(this, arguments).then(function(res) {
                        if (url.indexOf('/youtubei/v1/player') !== -1 || url.indexOf('/youtubei/v1/next') !== -1) {
                            var clone = res.clone();
                            return clone.json().then(function(data) {
                                stripAds(data);
                                return new Response(JSON.stringify(data), {
                                    status: res.status,
                                    statusText: res.statusText,
                                    headers: res.headers
                                });
                            }).catch(function() { return res; });
                        }
                        return res;
                    });
                };
            }

            // 3. Hide ad banners & promoted cards
            function injectAdCss() {
                if (!document.head || document.getElementById('pt-ad-css')) return;
                var style = document.createElement('style');
                style.id = 'pt-ad-css';
                style.textContent =
                    'ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module, ytm-app-banner, .open-app-button, ad-slot-renderer { display: none !important; }';
                document.head.appendChild(style);
            }
            injectAdCss();

            // 4. Fast fallback ad-skipper + Notification sync
            var wasAd = false;
            setInterval(function() {
                injectAdCss();
                var player = document.querySelector('#movie_player, .html5-video-player');
                var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                var v = document.querySelector('video');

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
                } else {
                    if (wasAd && v) {
                        wasAd = false;
                        try {
                            v.playbackRate = 1.0;
                            v.muted = false;
                            v.volume = 1.0;
                            if (v.paused && !v.ended) v.play().catch(function(){});
                        } catch(e) {}
                    } else if (v && v.playbackRate !== 1.0) {
                        try { v.playbackRate = 1.0; } catch(e) {}
                    }
                }

                if (v && window.PlayTubeBridge) {
                    var titleEl = document.querySelector('h2.slim-video-information-title, .slim-video-information-title, h1');
                    var chEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
                    var title = titleEl ? titleEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                    var ch = chEl ? chEl.innerText.trim() : 'YouTube';
                    var playing = !v.paused && !v.ended;
                    if (window.__ptLastTitle !== title || window.__ptLastPlaying !== playing) {
                        window.__ptLastTitle = title;
                        window.__ptLastPlaying = playing;
                        PlayTubeBridge.onVideoState(title || 'PlayTube', ch || 'YouTube', playing);
                    }
                }
            }, 300);
        })();
    """.trimIndent()

    override fun onDestroy() {
        PlayBridge.commandListener = null
        super.onDestroy()
    }
}
