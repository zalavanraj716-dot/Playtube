package com.example.playtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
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
import java.io.ByteArrayInputStream

class YouTubeWebPlayer(
    context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onPlaybackStateChanged(isPlaying: Boolean)
        fun onProgressUpdate(positionMs: Long, durationMs: Long)
        fun onVideoMetadata(title: String, channel: String)
        fun onVideoEnded()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isStopped = false
    private var currentVideoId: String = ""
    private var retryCount = 0

    val webView: WebView = WebView(context.applicationContext).apply {
        setBackgroundColor(Color.BLACK)
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        setOnTouchListener { _, _ -> false }
    }

    private val adHosts = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.",
        "imasdk.googleapis.com"
    )

    private val adJsonPaths = listOf(
        "/youtubei/v1/player/ad_break",
        "/get_midroll_"
    )

    private val adEmptyPaths = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/ptracking"
    )

    private val enforceCleanPlayerRunnable = object : Runnable {
        override fun run() {
            if (!isStopped) {
                injectPlayerCleanAndAdSkipJs()
                mainHandler.postDelayed(this, 300L)
            }
        }
    }

    init {
        setupWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.textZoom = 100
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(Bridge(), "PlayTubeBridge")
        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return true
                if (url == "about:blank") return false
                // Block external redirects (support.google.com, play store, etc.)
                if (currentVideoId.isNotEmpty() && url.contains("youtube.com/watch") && url.contains(currentVideoId)) {
                    return false
                }
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                val host = uri.host?.lowercase() ?: ""
                val path = uri.path?.lowercase() ?: ""

                if (adJsonPaths.any { path.contains(it) }) {
                    return WebResourceResponse(
                        "application/json",
                        "utf-8",
                        ByteArrayInputStream("{}".toByteArray())
                    )
                }
                if (adHosts.any { host.contains(it) } || adEmptyPaths.any { path.contains(it) }) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectPlayerCleanAndAdSkipJs()
                simulateUserTapToUnlockAudio()
            }
        }
    }

    private fun simulateUserTapToUnlockAudio() {
        mainHandler.postDelayed({
            if (isStopped || webView.width <= 0 || webView.height <= 0) return@postDelayed
            try {
                val cx = webView.width / 2f
                val cy = webView.height / 2f
                val now = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cx, cy, 0)
                val up = MotionEvent.obtain(now + 40L, now + 40L, MotionEvent.ACTION_UP, cx, cy, 0)
                webView.dispatchTouchEvent(down)
                webView.dispatchTouchEvent(up)
                down.recycle()
                up.recycle()
            } catch (_: Exception) {
            }
            play()
        }, 550L)
    }

    fun attachTo(container: FrameLayout) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        mainHandler.postDelayed({ injectPlayerCleanAndAdSkipJs() }, 60L)
    }

    fun loadVideo(videoId: String) {
        isStopped = false
        currentVideoId = videoId
        retryCount = 0
        mainHandler.removeCallbacks(enforceCleanPlayerRunnable)
        webView.onResume()
        webView.resumeTimers()
        webView.loadUrl("https://m.youtube.com/watch?v=$videoId")
        mainHandler.postDelayed(enforceCleanPlayerRunnable, 180L)
    }

    fun play() {
        evalJs("var v=document.querySelector('video'); if(v){v.muted=false; v.volume=1.0; v.play().catch(function(){});}")
    }

    fun pause() {
        evalJs("var v=document.querySelector('video'); if(v){v.pause();}")
    }

    fun seekTo(positionMs: Long) {
        val sec = positionMs / 1000.0
        evalJs("var v=document.querySelector('video'); if(v && isFinite(v.duration)){v.currentTime=$sec;}")
    }

    fun setPlaybackSpeed(speed: Float) {
        evalJs("var v=document.querySelector('video'); if(v){v.playbackRate=$speed;}")
    }

    fun stopAndBlank() {
        isStopped = true
        currentVideoId = ""
        mainHandler.removeCallbacks(enforceCleanPlayerRunnable)
        evalJs("var v=document.querySelector('video'); if(v){v.pause(); v.src='';}")
        webView.loadUrl("about:blank")
    }

    fun destroy() {
        isStopped = true
        mainHandler.removeCallbacks(enforceCleanPlayerRunnable)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    private fun evalJs(script: String) {
        mainHandler.post {
            try {
                webView.evaluateJavascript(script, null)
            } catch (_: Exception) {
            }
        }
    }

    private fun injectPlayerCleanAndAdSkipJs() {
        val js = """
            (function() {
                try {
                    Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                    Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                } catch(e) {}

                var bodyText = document.body ? document.body.innerText : '';
                if (bodyText && (bodyText.indexOf('Something went wrong') !== -1 || bodyText.indexOf('કંઈક ખોટું થયું') !== -1)) {
                    PlayTubeBridge.onPageError();
                    return;
                }

                if (!document.getElementById('playtube-clean-style')) {
                    var st = document.createElement('style');
                    st.id = 'playtube-clean-style';
                    st.innerHTML =
                        'html, body { background: #000 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; } ' +
                        'ytm-mobile-topbar-renderer, header, ytm-watch-metadata, ytm-slim-video-metadata-header-renderer, ' +
                        'ytm-single-column-watch-next-results-renderer, ytm-item-section-renderer, ytm-engagement-panel-section-list-renderer, ' +
                        '.ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, ' +
                        '.ytp-large-play-button, .ytp-cued-thumbnail-overlay, .ytp-spinner, .ytp-unmute, ' +
                        '.player-controls-content, ytm-custom-control, .player-controls-background, ' +
                        '.ytp-ad-overlay-container, ytm-promoted-sparkles-web-renderer, .ytp-pause-overlay, ' +
                        'tp-yt-iron-overlay-backdrop, ytm-consent-bump-v2-renderer, .ytp-bezel, .ytp-watermark ' +
                        '{ display: none !important; opacity: 0 !important; visibility: hidden !important; pointer-events: none !important; } ' +
                        '#player-container-id, #player, #movie_player, .html5-video-player, .html5-video-container { ' +
                        '  position: fixed !important; top: 0px !important; left: 0px !important; right: 0px !important; bottom: 0px !important; ' +
                        '  width: 100vw !important; height: 100vh !important; max-width: 100vw !important; max-height: 100vh !important; ' +
                        '  margin: 0 !important; padding: 0 !important; transform: none !important; background: #000 !important; z-index: 2147483640 !important; ' +
                        '} ' +
                        'video, .html5-main-video { ' +
                        '  position: fixed !important; top: 0px !important; left: 0px !important; right: 0px !important; bottom: 0px !important; ' +
                        '  width: 100vw !important; height: 100vh !important; max-width: 100vw !important; max-height: 100vh !important; ' +
                        '  min-width: 100vw !important; min-height: 100vh !important; margin: 0 !important; padding: 0 !important; ' +
                        '  transform: none !important; object-fit: fill !important; background: #000 !important; z-index: 2147483647 !important; ' +
                        '}';
                    document.head.appendChild(st);
                }

                function forceFullBox() {
                    var ids = ['player-container-id', 'player', 'movie_player'];
                    for (var k = 0; k < ids.length; k++) {
                        var el = document.getElementById(ids[k]);
                        if (el) {
                            el.style.setProperty('position', 'fixed', 'important');
                            el.style.setProperty('top', '0px', 'important');
                            el.style.setProperty('left', '0px', 'important');
                            el.style.setProperty('width', '100vw', 'important');
                            el.style.setProperty('height', '100vh', 'important');
                            el.style.setProperty('transform', 'none', 'important');
                        }
                    }
                    var vids = document.querySelectorAll('video');
                    for (var m = 0; m < vids.length; m++) {
                        var vid = vids[m];
                        vid.style.setProperty('position', 'fixed', 'important');
                        vid.style.setProperty('top', '0px', 'important');
                        vid.style.setProperty('left', '0px', 'important');
                        vid.style.setProperty('width', '100vw', 'important');
                        vid.style.setProperty('height', '100vh', 'important');
                        vid.style.setProperty('object-fit', 'fill', 'important');
                        vid.style.setProperty('transform', 'none', 'important');
                    }
                }
                forceFullBox();

                if (!window._ptObserver && document.body) {
                    window._ptObserver = new MutationObserver(function() { forceFullBox(); });
                    window._ptObserver.observe(document.body, { attributes: true, attributeFilter: ['style'], subtree: true });
                }

                var unmuteBtns = document.querySelectorAll('.ytp-unmute, button[aria-label*="Unmute"], button[aria-label*="unmute"]');
                for (var u = 0; u < unmuteBtns.length; u++) {
                    try { unmuteBtns[u].click(); } catch(e) {}
                }

                var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, button[class*="skip"]');
                for (var i = 0; i < skipBtns.length; i++) {
                    try { skipBtns[i].click(); } catch(e) {}
                }

                var player = document.getElementById('movie_player');
                var v = document.querySelector('video');
                if (v) {
                    var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                    if (isAd) {
                        v.muted = true;
                        if (isFinite(v.duration) && v.duration > 0) {
                            v.currentTime = v.duration;
                        }
                    } else {
                        if (v.muted) v.muted = false;
                        if (v.volume < 1) v.volume = 1.0;
                    }

                    if (!v._ptHooked) {
                        v._ptHooked = true;
                        v.addEventListener('play', function() { PlayTubeBridge.onState(true); });
                        v.addEventListener('playing', function() { PlayTubeBridge.onState(true); });
                        v.addEventListener('pause', function() { PlayTubeBridge.onState(false); });
                        v.addEventListener('ended', function() { PlayTubeBridge.onEnded(); });
                        v.play().catch(function(){});
                    }

                    var cur = isFinite(v.currentTime) ? Math.floor(v.currentTime * 1000) : 0;
                    var dur = isFinite(v.duration) ? Math.floor(v.duration * 1000) : 0;
                    PlayTubeBridge.onProgress(cur, dur, !v.paused);
                }

                var rawTitle = document.title ? document.title.replace(' - YouTube', '').trim() : '';
                if (rawTitle && rawTitle !== 'YouTube' && window._ptLastTitle !== rawTitle) {
                    window._ptLastTitle = rawTitle;
                    var chEl = document.querySelector('ytm-slim-owner-renderer .slim-owner-icon-and-title a, .slim-owner-bylines a');
                    var ch = chEl ? chEl.innerText.trim() : '';
                    PlayTubeBridge.onMeta(rawTitle, ch);
                }
            })();
        """.trimIndent()
        evalJs(js)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onState(playing: Boolean) {
            mainHandler.post { listener.onPlaybackStateChanged(playing) }
        }

        @JavascriptInterface
        fun onProgress(posMs: Long, durMs: Long, playing: Boolean) {
            mainHandler.post {
                listener.onProgressUpdate(posMs, durMs)
                listener.onPlaybackStateChanged(playing)
            }
        }

        @JavascriptInterface
        fun onMeta(title: String, channel: String) {
            mainHandler.post { listener.onVideoMetadata(title, channel) }
        }

        @JavascriptInterface
        fun onEnded() {
            mainHandler.post { listener.onVideoEnded() }
        }

        @JavascriptInterface
        fun onPageError() {
            mainHandler.post {
                if (!isStopped && currentVideoId.isNotEmpty() && retryCount < 2) {
                    retryCount++
                    webView.loadUrl("https://m.youtube.com/watch?v=$currentVideoId")
                }
            }
        }
    }
}
