package com.example.playtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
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

    val webView: WebView = WebView(context.applicationContext).apply {
        setBackgroundColor(Color.BLACK)
        setInitialScale(100)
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

    private val adPaths = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/ptracking",
        "/get_midroll_",
        "/youtubei/v1/player/ad_break"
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
        settings.loadWithOverviewMode = false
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
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                val host = uri.host?.lowercase() ?: ""
                val path = uri.path?.lowercase() ?: ""
                if (adHosts.any { host.contains(it) } || adPaths.any { path.contains(it) }) {
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                injectPlayerCleanAndAdSkipJs()
            }
        }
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
        mainHandler.postDelayed({ injectPlayerCleanAndAdSkipJs() }, 80L)
    }

    fun loadVideo(videoId: String) {
        isStopped = false
        mainHandler.removeCallbacks(enforceCleanPlayerRunnable)
        webView.onResume()
        webView.resumeTimers()
        webView.loadUrl("https://m.youtube.com/watch?v=$videoId")
        mainHandler.postDelayed(enforceCleanPlayerRunnable, 200L)
    }

    fun play() {
        evalJs("var v=document.querySelector('video'); if(v){v.muted=false; v.play();}")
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

                var vp = document.querySelector('meta[name="viewport"]');
                if (!vp) {
                    vp = document.createElement('meta');
                    vp.name = 'viewport';
                    document.head.appendChild(vp);
                }
                vp.content = 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';

                if (!document.getElementById('playtube-clean-style')) {
                    var st = document.createElement('style');
                    st.id = 'playtube-clean-style';
                    st.innerHTML =
                        'html, body { background: #000 !important; width: 100% !important; height: 100% !important; overflow: hidden !important; margin: 0 !important; padding: 0 !important; } ' +
                        'ytm-mobile-topbar-renderer, header, ytm-watch-metadata, ytm-slim-video-metadata-header-renderer, ' +
                        'ytm-single-column-watch-next-results-renderer, ytm-item-section-renderer, ' +
                        '.ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, ' +
                        '.ytp-large-play-button, .ytp-cued-thumbnail-overlay, .ytp-spinner, ' +
                        '.player-controls-content, ytm-custom-control, .player-controls-background, ' +
                        '.ytp-ad-overlay-container, ytm-promoted-sparkles-web-renderer, .ytp-pause-overlay, ' +
                        'tp-yt-iron-overlay-backdrop, ytm-consent-bump-v2-renderer, .ytp-bezel, .ytp-watermark ' +
                        '{ display: none !important; opacity: 0 !important; visibility: hidden !important; pointer-events: none !important; } ' +
                        '#player-container-id, #player, #movie_player, .html5-video-player, .html5-video-container { ' +
                        '  position: fixed !important; top: 0px !important; left: 0px !important; right: 0px !important; bottom: 0px !important; ' +
                        '  width: 100% !important; height: 100% !important; max-width: 100% !important; max-height: 100% !important; ' +
                        '  margin: 0 !important; padding: 0 !important; transform: none !important; background: #000 !important; z-index: 2147483640 !important; ' +
                        '} ' +
                        'video, .html5-main-video { ' +
                        '  position: fixed !important; top: 0px !important; left: 0px !important; right: 0px !important; bottom: 0px !important; ' +
                        '  width: 100% !important; height: 100% !important; max-width: 100% !important; max-height: 100% !important; ' +
                        '  min-width: 100% !important; min-height: 100% !important; margin: 0 !important; padding: 0 !important; ' +
                        '  transform: none !important; object-fit: cover !important; background: #000 !important; z-index: 2147483647 !important; ' +
                        '}';
                    document.head.appendChild(st);
                }

                function forceFillElements() {
                    var ids = ['player-container-id', 'player', 'movie_player'];
                    for (var k = 0; k < ids.length; k++) {
                        var el = document.getElementById(ids[k]);
                        if (el) {
                            el.style.setProperty('position', 'fixed', 'important');
                            el.style.setProperty('top', '0px', 'important');
                            el.style.setProperty('left', '0px', 'important');
                            el.style.setProperty('width', '100%', 'important');
                            el.style.setProperty('height', '100%', 'important');
                            el.style.setProperty('transform', 'none', 'important');
                        }
                    }
                    var vids = document.querySelectorAll('video');
                    for (var m = 0; m < vids.length; m++) {
                        var vid = vids[m];
                        vid.style.setProperty('position', 'fixed', 'important');
                        vid.style.setProperty('top', '0px', 'important');
                        vid.style.setProperty('left', '0px', 'important');
                        vid.style.setProperty('width', '100%', 'important');
                        vid.style.setProperty('height', '100%', 'important');
                        vid.style.setProperty('object-fit', 'cover', 'important');
                        vid.style.setProperty('transform', 'none', 'important');
                    }
                }
                forceFillElements();

                if (!window._ptObserver && document.body) {
                    window._ptObserver = new MutationObserver(function() { forceFillElements(); });
                    window._ptObserver.observe(document.body, { attributes: true, attributeFilter: ['style'], subtree: true });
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
    }
}
