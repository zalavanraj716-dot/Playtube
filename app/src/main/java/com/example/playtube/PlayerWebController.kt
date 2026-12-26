package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.webkit.WebResourceResponse
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.util.Locale

object PlayTubeAdBlocker {
    private val blockedHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.", "pagead2.googlesyndication.com", "tpc.googlesyndication.com",
        "ads.youtube.com", "youtube.com/pagead/", "youtube.com/api/stats/ads",
        "youtube.com/ptracking", "youtube.com/get_midroll_info", "youtube.com/youtubei/v1/log_event",
        "google-analytics.com", "googletagmanager.com", "fundingchoicesmessages.google.com"
    )

    fun isAdOrTrackerUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val u = url.lowercase(Locale.US)
        if (u.contains("/player/ad_break") || u.contains("adformat=") || u.contains("&ctier=l&")) return true
        return blockedHosts.any { u.contains(it) }
    }

    fun isBlockedNavigation(url: String): Boolean {
        if (url.isBlank() || url == "about:blank") return false
        val u = url.lowercase(Locale.US)
        if (u.startsWith("intent:") || u.startsWith("market:") || u.startsWith("vnd.youtube:")) return true
        return isAdOrTrackerUrl(u)
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}

object PlayerJsBuilder {
    fun build(prefQuality: String, sleepMs: Long): String {
        val safeQ = prefQuality.replace("'", "")
        return """
        (function() {
            window.__ptPrefQuality = '$safeQ';
            window.__ptSleepMs = $sleepMs;
            if (window.__ptCoreHooked) return;
            window.__ptCoreHooked = true;
            window.__ptFs = false;
            window.__ptFsDebounce = 0;
            window.__ptLastTouch = Date.now();
            window.__ptRotLockUntil = 0;
            window.__ptPopupLockUntil = 0;
            window.__ptUserPaused = 0;
            window.__ptLastAppliedVid = '';
            window.__ptSleepStart = Date.now();

            window.__ptUserMuted = false;
            window.__ptPauseBtnTouch = 0;
            window.__ptLastUnmuteClick = 0;

            function isRealPauseTarget(el) {
                if (!el || !el.closest) return false;
                if (el.tagName === 'VIDEO' || el.id === 'player-control-overlay' || (el.classList && el.classList.contains('player-controls-background'))) return false;
                var btn = el.closest('button');
                if (!btn) return false;
                var lbl = (btn.getAttribute('aria-label') || btn.getAttribute('title') || '').toLowerCase();
                if (lbl.indexOf('pause') !== -1 || lbl.indexOf('થોભાવો') !== -1 || lbl.indexOf('रोकें') !== -1) return true;
                if (lbl.indexOf('play') !== -1 || lbl.indexOf('ચલાવો') !== -1 || lbl.indexOf('चलाएं') !== -1) return false;
                var v = document.querySelector('video');
                if (v && !v.paused && (btn.closest('.ytp-play-button') || btn.classList.contains('player-control-play-pause-icon') || btn.querySelector('.player-control-play-pause-icon'))) {
                    return true;
                }
                return false;
            }

            function trackTouch(e) {
                window.__ptLastTouch = Date.now();
                var t = e.target;
                if (isRealPauseTarget(t)) {
                    window.__ptPauseBtnTouch = Date.now();
                } else if (t && t.closest) {
                    var b = t.closest('button');
                    if (b) {
                        var l = (b.getAttribute('aria-label') || b.getAttribute('title') || '').toLowerCase();
                        if (l.indexOf('play') !== -1 || l.indexOf('ચલાવો') !== -1 || l.indexOf('चलाएं') !== -1) {
                            window.__ptUserPaused = 0;
                            window.__ptPauseBtnTouch = 0;
                        } else if (l.indexOf('unmute') !== -1) {
                            window.__ptUserMuted = false;
                        } else if (l.indexOf('mute') !== -1) {
                            window.__ptUserMuted = true;
                        }
                    }
                }
            }
            document.addEventListener('touchstart', trackTouch, { passive: true, capture: true });
            document.addEventListener('touchend', function() { window.__ptLastTouch = Date.now(); }, { passive: true, capture: true });

            try {
                if (window.__ptPrefQuality && window.__ptPrefQuality !== 'auto') {
                    localStorage.setItem('yt-player-quality', JSON.stringify({ data: window.__ptPrefQuality, expiration: Date.now() + 31536000000, creation: Date.now() }));
                }
            } catch(e) {}

            // Keep background playback alive
            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            // Zero-Pause Native-Layout Fullscreen Hooks (WebView stays attached, surface never tears down)
            try {
                function toggleNativeFs() {
                    var now = Date.now();
                    if (now - window.__ptFsDebounce < 380) return Promise.resolve();
                    window.__ptFsDebounce = now;
                    window.__ptRotLockUntil = now + 1800;
                    var next = !window.__ptFs;
                    window.__ptFs = next;
                    if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) {
                        PlayTubeBridge.toggleFullscreen(next);
                    }
                    return Promise.resolve();
                }
                function exitNativeFs() {
                    var now = Date.now();
                    if (!window.__ptFs) return Promise.resolve();
                    if (now - window.__ptFsDebounce < 450) return Promise.resolve();
                    if (now - window.__ptLastTouch > 850) return Promise.resolve();
                    window.__ptFsDebounce = now;
                    window.__ptRotLockUntil = now + 1800;
                    window.__ptFs = false;
                    if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) {
                        PlayTubeBridge.toggleFullscreen(false);
                    }
                    return Promise.resolve();
                }
                Element.prototype.requestFullscreen = toggleNativeFs;
                Element.prototype.webkitRequestFullscreen = toggleNativeFs;
                Element.prototype.webkitRequestFullScreen = toggleNativeFs;
                if (window.HTMLVideoElement && HTMLVideoElement.prototype) {
                    HTMLVideoElement.prototype.webkitEnterFullscreen = toggleNativeFs;
                    HTMLVideoElement.prototype.webkitEnterFullScreen = toggleNativeFs;
                    HTMLVideoElement.prototype.webkitExitFullscreen = exitNativeFs;
                }
                Document.prototype.exitFullscreen = exitNativeFs;
                Document.prototype.webkitExitFullscreen = exitNativeFs;
                Document.prototype.webkitCancelFullScreen = exitNativeFs;
            } catch(e) {}

            // Strict Auto-Pause Blocker: empty-area taps NEVER pause; only real Pause button or app Pause command pauses
            window.__ptAutoUnmute = function() {
                if (window.__ptUserMuted) return;
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (p && p.classList.contains('ad-showing')) return;
                var v = document.querySelector('video');
                if (v) {
                    if (v.muted) v.muted = false;
                    if (v.volume < 1) { try { v.volume = 1; } catch(e) {} }
                }
                if (p) {
                    try { if (typeof p.isMuted === 'function' && p.isMuted() && typeof p.unMute === 'function') p.unMute(); } catch(e) {}
                    try { if (typeof p.setVolume === 'function') p.setVolume(100); } catch(e) {}
                }
                var now = Date.now();
                if (now - (window.__ptLastUnmuteClick || 0) > 1200) {
                    var ub = document.querySelector('button.ytp-unmute, button.ytm-mute-button, button[aria-label*="Unmute" i], .ytp-unmute');
                    if (ub && ub.offsetParent !== null) {
                        window.__ptLastUnmuteClick = now;
                        try { ub.click(); } catch(e) {}
                    }
                }
            };

            window.__ptHideControls = function() {
                try {
                    var ov = document.querySelector('#player-control-overlay');
                    if (ov) ov.classList.remove('fadein');
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    if (p) {
                        p.classList.remove('ytp-fullscreen');
                        p.classList.add('ytp-autohide');
                    }
                    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
                } catch(e) {}
            };

            try {
                window.__ptAutoRecoverCount = 0;
                window.__ptLastRecoverAt = 0;
                var origPause = HTMLMediaElement.prototype.pause;
                HTMLMediaElement.prototype.pause = function() {
                    var now = Date.now();
                    if (window.__ptUserPaused || this.ended) {
                        return origPause.apply(this, arguments);
                    }
                    var inLock = (now < window.__ptPopupLockUntil || now < window.__ptRotLockUntil);
                    var realPauseTap = (now - (window.__ptPauseBtnTouch || 0) <= 650);
                    if (inLock || !realPauseTap) {
                        return;
                    }
                    window.__ptUserPaused = 1;
                    return origPause.apply(this, arguments);
                };
                document.addEventListener('play', function() {
                    window.__ptUserPaused = 0;
                    window.__ptPauseBtnTouch = 0;
                    window.__ptAutoRecoverCount = 0;
                    window.__ptAutoUnmute();
                }, true);
                document.addEventListener('playing', function() { window.__ptAutoUnmute(); }, true);
                document.addEventListener('loadedmetadata', function() { window.__ptAutoUnmute(); }, true);
                document.addEventListener('pause', function(e) {
                    var v = e.target;
                    if (!v || v.tagName !== 'VIDEO' || v.ended || window.__ptUserPaused) return;
                    var now = Date.now();
                    var inLock = (now < window.__ptPopupLockUntil || now < window.__ptRotLockUntil);
                    var realPauseTap = (now - (window.__ptPauseBtnTouch || 0) <= 650);
                    if (!inLock && realPauseTap) {
                        window.__ptUserPaused = 1;
                        return;
                    }
                    if (now - window.__ptLastRecoverAt > 5000) window.__ptAutoRecoverCount = 0;
                    if (window.__ptAutoRecoverCount >= 6) return;
                    window.__ptAutoRecoverCount++;
                    window.__ptLastRecoverAt = now;
                    setTimeout(function() {
                        if (v.paused && !v.ended && !window.__ptUserPaused) {
                            if (!window.__ptUserMuted) { v.muted = false; v.volume = 1; }
                            v.play().catch(function(){});
                        }
                    }, 100);
                }, true);
                window.addEventListener('resize', function(e) {
                    if (document.documentElement.classList.contains('pt-popup-mode')) e.stopImmediatePropagation();
                }, true);
            } catch(e) {}

            // Safe play helper
            window.__ptSafePlay = function() {
                window.__ptUserPaused = 0;
                var v = document.querySelector('video');
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (v && v.paused && !v.ended) {
                    v.muted = false;
                    if (p && typeof p.playVideo === 'function') { try { p.playVideo(); } catch(e) {} }
                    v.play().catch(function(){});
                }
            };

            // Native Video Settings Bridge (replaces clipped portrait web sheet)
            window.__ptRunControl = function(kind) {
                var v = document.querySelector('video');
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (kind === 'fullscreen') {
                    window.__ptFs = !window.__ptFs;
                    window.__ptRotLockUntil = Date.now() + 1800;
                    if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) PlayTubeBridge.toggleFullscreen(window.__ptFs);
                    return;
                }
                if (kind === 'mute') {
                    if (v) { window.__ptUserMuted = !v.muted; v.muted = window.__ptUserMuted; }
                    return;
                }
                if (kind === 'next') {
                    var nb = document.querySelector('.ytp-next-button, button[aria-label*="Next" i]');
                    if (nb) { try { nb.click(); return; } catch(e) {} }
                    if (window.PlayTubeBridge && PlayTubeBridge.onVideoEnded) PlayTubeBridge.onVideoEnded();
                    return;
                }
                if (kind === 'prev') {
                    var pb = document.querySelector('.ytp-prev-button, button[aria-label*="Previous" i]');
                    if (pb) { try { pb.click(); return; } catch(e) {} }
                    if (v) v.currentTime = 0;
                    return;
                }
                if (kind === 'captions') {
                    window.__ptToggleCaptions();
                }
            };
            window.__ptOpenNativeSettings = function() {
                var p = document.querySelector('#movie_player, .html5-video-player');
                var v = document.querySelector('video');
                var levels = [];
                try {
                    if (p && typeof p.getAvailableQualityLevels === 'function') {
                        levels = p.getAvailableQualityLevels() || [];
                    }
                } catch(e) {}
                var curQ = '';
                try {
                    if (p && typeof p.getPlaybackQuality === 'function') curQ = p.getPlaybackQuality() || '';
                } catch(e) {}
                var speed = v ? (v.playbackRate || 1.0) : 1.0;
                var loop = v ? !!v.loop : false;
                if (window.PlayTubeBridge && PlayTubeBridge.openVideoSettings) {
                    PlayTubeBridge.openVideoSettings(levels.join(','), curQ, String(speed), loop);
                }
            };

            window.__ptSetQuality = function(q) {
                window.__ptPrefQuality = q;
                window.__ptLastAppliedVid = '';
                var p = document.querySelector('#movie_player, .html5-video-player');
                try {
                    if (q !== 'auto') {
                        localStorage.setItem('yt-player-quality', JSON.stringify({ data: q, expiration: Date.now() + 31536000000, creation: Date.now() }));
                    }
                } catch(e) {}
                if (p) {
                    try { if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(q, q); } catch(e) {}
                    try { if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(q); } catch(e) {}
                }
            };

            window.__ptSetSpeed = function(rate) {
                var v = document.querySelector('video');
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (v) v.playbackRate = rate;
                if (p && typeof p.setPlaybackRate === 'function') { try { p.setPlaybackRate(rate); } catch(e) {} }
            };

            window.__ptSetLoop = function(on) {
                var v = document.querySelector('video');
                if (v) v.loop = !!on;
            };

            window.__ptToggleCaptions = function() {
                var btn = document.querySelector('.ytp-subtitles-button, button[aria-label*="Captions"], button[aria-label*="Subtitles"], .player-controls-top button[aria-label*="caption" i]');
                if (btn) { try { btn.click(); } catch(e) {} }
            };

            // Intercept in-video Settings gear button reliably in Portrait & Landscape
            document.addEventListener('click', function(e) {
                var el = e.target;
                if (!el || !el.closest) return;
                if (!document.documentElement.classList.contains('pt-player-only')) return;
                var fsBtn = el.closest('button.fullscreen-icon, .ytp-fullscreen-button, button[aria-label*="Full screen" i], button[aria-label*="Exit full screen" i]');
                if (fsBtn) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    var now = Date.now();
                    if (now - window.__ptFsDebounce >= 350) {
                        window.__ptFsDebounce = now;
                        window.__ptRotLockUntil = now + 1800;
                        window.__ptFs = !window.__ptFs;
                        if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) {
                            PlayTubeBridge.toggleFullscreen(window.__ptFs);
                        }
                    }
                    return;
                }
                var gear = el.closest('button.player-settings-icon, .ytp-settings-button, button[aria-label*="Settings" i], button[aria-label*="Playback settings" i], .player-controls-top button[aria-label*="More" i]');
                if (gear) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    window.__ptOpenNativeSettings();
                }
            }, true);

            // Ad Stripping (JSON / Fetch / XHR)
            function stripAds(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                    if (obj.adPlacements) obj.adPlacements = [];
                    if (obj.playerAds) obj.playerAds = [];
                    if (obj.adSlots) obj.adSlots = [];
                    if (obj.adBreakParams) delete obj.adBreakParams;
                    if (obj.adBreakHeartbeatParams) delete obj.adBreakHeartbeatParams;
                    if (obj.playerResponse && typeof obj.playerResponse === 'object') stripAds(obj.playerResponse);
                } catch(e) {}
                return obj;
            }
            if (window.ytInitialPlayerResponse) stripAds(window.ytInitialPlayerResponse);
            var origParse = JSON.parse;
            JSON.parse = function() {
                var res = origParse.apply(this, arguments);
                if (res && typeof res === 'object' && (res.adPlacements || res.playerAds || res.adSlots || res.playerResponse)) stripAds(res);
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
                XMLHttpRequest.prototype.open = function(m, u) { this.__ptUrl = String(u || ''); return origOpen.apply(this, arguments); };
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
                                return new Response(JSON.stringify(data), { status: res.status, statusText: res.statusText, headers: res.headers });
                            }).catch(function() { return res; });
                        });
                    }
                    return origFetch.apply(this, arguments);
                };
            }

            // Clean CSS + Viewport Cover + Shorts Share-Only Controls
            function ensureViewportCover() {
                if (!document.head) return;
                var m = document.querySelector('meta[name="viewport"]');
                if (m) {
                    var c = m.getAttribute('content') || '';
                    if (c.indexOf('viewport-fit') === -1) m.setAttribute('content', c + ', viewport-fit=cover');
                } else {
                    m = document.createElement('meta');
                    m.name = 'viewport';
                    m.content = 'width=device-width, initial-scale=1.0, viewport-fit=cover';
                    document.head.appendChild(m);
                }
            }
            function injectCss() {
                ensureViewportCover();
                var inShorts = location.pathname.indexOf('/shorts/') === 0;
                document.documentElement.classList.toggle('pt-player-only', !inShorts);
                document.documentElement.classList.toggle('pt-shorts-only', inShorts);
                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module { display: none !important; height: 0 !important; }' +
                    'html.pt-player-only, html.pt-player-only body, html.pt-player-only ytm-app { overflow: hidden !important; background: #000 !important; width: 100vw !important; height: 100vh !important; margin: 0 !important; padding: 0 !important; }' +
                    'html.pt-player-only .watch-below-the-player, html.pt-player-only ytm-single-column-watch-next-results-renderer, html.pt-player-only ytm-item-section-renderer, html.pt-player-only ytm-slim-video-metadata-section-renderer { display: none !important; }' +
                    'html.pt-player-only #player-container-id { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; }' +
                    'html.pt-player-only #player, html.pt-player-only #movie_player, html.pt-player-only .html5-video-player, html.pt-player-only .html5-video-container { width: 100% !important; height: 100% !important; max-height: 100vh !important; }' +
                    'html.pt-player-only video, html.pt-player-only .html5-main-video { width: 100% !important; height: 100% !important; left: 0 !important; top: 0 !important; object-fit: contain !important; }' +
                    'html.pt-zoom-fill #player-container-id, html.pt-zoom-fill #movie_player, html.pt-zoom-fill .html5-video-player, html.pt-zoom-fill .html5-video-container { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; }' +
                    'html.pt-zoom-fill video, html.pt-zoom-fill .html5-main-video { position: fixed !important; top: 0 !important; left: 0 !important; margin: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; max-width: none !important; max-height: none !important; transform: none !important; }' +
                    'html.pt-popup-mode #player-control-overlay, html.pt-popup-mode .player-controls-content, html.pt-popup-mode .player-controls-background, html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode .ytp-chrome-bottom, html.pt-popup-mode .ytp-spinner { display: none !important; opacity: 0 !important; }' +
                    'html.pt-popup-mode video, html.pt-popup-mode .html5-main-video { object-fit: cover !important; }' +
                    'html.pt-shorts-only like-button-view-model, html.pt-shorts-only dislike-button-view-model, html.pt-shorts-only ytm-like-button-renderer, html.pt-shorts-only #comments-button, html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="like" i], html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="comment" i], html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="Remix" i] { display: none !important; }' +
                    'bottom-sheet-container, ytm-bottom-sheet-renderer, .dialog-container, tp-yt-paper-dialog, yt-bottom-sheet-view-model { z-index: 2147483647 !important; pointer-events: auto !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            document.addEventListener('DOMContentLoaded', injectCss);

            // 2x Speed on Hold
            var holdTimer = null, holdActive = false, prevRate = 1.0, hx = 0, hy = 0;
            function show2xBadge(show) {
                var b = document.getElementById('pt-2x-badge');
                if (show) {
                    if (!b && document.body) {
                        b = document.createElement('div');
                        b.id = 'pt-2x-badge';
                        b.textContent = '2x Speed >>';
                        b.style.cssText = 'position:fixed;top:16px;left:50%;transform:translateX(-50%);z-index:2147483647;background:rgba(18,18,28,0.82);color:#fff;font:700 13px sans-serif;padding:6px 14px;border-radius:18px;border:1px solid rgba(255,255,255,0.22);pointer-events:none;';
                        document.body.appendChild(b);
                    }
                    if (b) b.style.display = 'block';
                } else if (b) {
                    b.style.display = 'none';
                }
            }
            function cancelHold() {
                if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
                if (holdActive) {
                    holdActive = false;
                    var v = document.querySelector('video');
                    if (v) v.playbackRate = prevRate || 1.0;
                    show2xBadge(false);
                }
            }
            window.__ptCancelHold = cancelHold;
            document.addEventListener('touchstart', function(e) {
                if (!e.touches || e.touches.length !== 1) { cancelHold(); return; }
                if (e.target && e.target.closest && e.target.closest('button, input, .ytp-progress-bar-container, .player-controls-bottom, .progress-bar-line, .ytm-progress-bar')) { cancelHold(); return; }
                var t = e.touches[0];
                hx = t.clientX; hy = t.clientY;
                if (holdTimer) clearTimeout(holdTimer);
                holdTimer = setTimeout(function() {
                    var v = document.querySelector('video');
                    if (v && !v.paused && !v.ended) {
                        prevRate = v.playbackRate || 1.0;
                        v.playbackRate = 2.0;
                        holdActive = true;
                        show2xBadge(true);
                    }
                }, 650);
            }, { passive: true, capture: true });
            document.addEventListener('touchmove', function(e) {
                if (!e.touches || e.touches.length !== 1) { cancelHold(); return; }
                var t = e.touches[0];
                if (Math.abs(t.clientX - hx) > 18 || Math.abs(t.clientY - hy) > 18) cancelHold();
            }, { passive: true, capture: true });
            document.addEventListener('touchend', cancelHold, { passive: true, capture: true });
            document.addEventListener('touchcancel', cancelHold, { passive: true, capture: true });

            // Quality + Ad Skip + State Sync Loop
            function applyQualityOnce(p, vid) {
                var q = window.__ptPrefQuality;
                if (!q || q === 'auto' || window.__ptLastAppliedVid === vid) return;
                window.__ptLastAppliedVid = vid;
                try { if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(q, q); } catch(e) {}
                try { if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(q); } catch(e) {}
            }

            var hookedVideo = null, lastSync = 0;
            function hookVideo(v) {
                if (hookedVideo === v) return;
                hookedVideo = v;
                v.addEventListener('ended', function() {
                    if (!v.loop && window.PlayTubeBridge && PlayTubeBridge.onVideoEnded) {
                        PlayTubeBridge.onVideoEnded();
                    }
                });
            }

            setInterval(function() {
                injectCss();
                var inShorts = location.pathname.indexOf('/shorts/') === 0;
                var p = document.querySelector('#movie_player, .html5-video-player');
                var v = document.querySelector('video');

                // Auto-skip video ads
                if (p && p.classList.contains('ad-showing')) {
                    try {
                        var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
                        if (skip) skip.click();
                        if (v && isFinite(v.duration) && v.duration > 0) {
                            v.muted = true;
                            v.currentTime = v.duration;
                        }
                    } catch(e) {}
                }

                // Sleep timer
                if (window.__ptSleepMs > 0 && v && !v.paused && (Date.now() - window.__ptSleepStart >= window.__ptSleepMs)) {
                    window.__ptSleepMs = 0;
                    window.__ptUserPaused = 1;
                    v.pause();
                }

                if (v) { hookVideo(v); if (!(p && p.classList.contains('ad-showing'))) window.__ptAutoUnmute(); }
                if (v && window.PlayTubeBridge) {
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (p && vid && !inShorts) applyQualityOnce(p, vid);
                    var now = Date.now(), playing = !v.paused && !v.ended;
                    if (window.__ptLastVid !== vid || window.__ptLastPlaying !== playing || (now - lastSync > 900)) {
                        if (vid && window.__ptLastVid !== vid) { window.__ptUserMuted = false; window.__ptUserPaused = 0; window.__ptPauseBtnTouch = 0; }
                        window.__ptLastVid = vid; window.__ptLastPlaying = playing; lastSync = now;
                        var tEl = document.querySelector('h2.slim-video-information-title, .slim-video-information-title, h1');
                        var cEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string, ytm-slim-owner-renderer a, ytm-video-owner-renderer .yt-core-attributed-string');
                        var title = (tEl && tEl.innerText.trim()) ? tEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                        var ch = (cEl && cEl.innerText.trim()) ? cEl.innerText.trim().split('\n')[0]
                            : ((window.ytInitialPlayerResponse && ytInitialPlayerResponse.videoDetails && ytInitialPlayerResponse.videoDetails.author) ? ytInitialPlayerResponse.videoDetails.author : 'YouTube');
                        var avEl = document.querySelector('ytm-slim-owner-renderer img, ytm-video-owner-renderer img, .slim-owner-icon-and-title img');
                        var avUrl = (avEl && avEl.src) ? avEl.src : '';
                        var desc = '';
                        try {
                            if (window.ytInitialPlayerResponse && ytInitialPlayerResponse.videoDetails && ytInitialPlayerResponse.videoDetails.shortDescription) {
                                desc = String(ytInitialPlayerResponse.videoDetails.shortDescription).slice(0, 600);
                            }
                        } catch(e) {}
                        PlayTubeBridge.onVideoState(
                            vid,
                            title || 'PlayTube',
                            ch || 'YouTube',
                            playing,
                            Math.floor((v.currentTime || 0) * 1000),
                            Math.floor((isFinite(v.duration) ? v.duration : 0) * 1000),
                            avUrl,
                            desc
                        );
                    }
                }
            }, 600);
        })();
        """.trimIndent()
    }
}

object VideoSettingsSheet {
    fun qualityLabel(code: String): String = qualityNames[code] ?: code.uppercase(Locale.US)

    private val qualityNames = mapOf(
        "auto" to "Auto",
        "hd2160" to "4K",
        "hd1440" to "1440p",
        "hd1080" to "1080p",
        "hd720" to "720p",
        "large" to "480p",
        "medium" to "360p",
        "small" to "240p",
        "tiny" to "144p"
    )

    fun show(
        ctx: Context,
        availableLevels: List<String>,
        currentQuality: String,
        currentSpeed: Float,
        loopEnabled: Boolean,
        onSelectQuality: (String) -> Unit,
        onSelectSpeed: (Float) -> Unit,
        onToggleLoop: (Boolean) -> Unit,
        onToggleCaptions: () -> Unit,
        onOpenAppSettings: () -> Unit,
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.barTop, p.sheetBg)).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), p.barStroke)
            }
        }
        root.addView(View(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(p.textMuted) }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) }
        })
        root.addView(TextView(ctx).apply {
            text = "Video Settings"; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        })

        fun sectionTitle(label: String) = TextView(ctx).apply {
            text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(6) }
        }

        fun makeChip(label: String, selected: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD)
            setTextColor(if (selected) p.chipSelText else p.textPrimary)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = if (selected) {
                GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            } else {
                AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { onClick() }
        }

        // Quality Row
        root.addView(sectionTitle("Video Quality"))
        val levels = if (availableLevels.isNotEmpty()) {
            (listOf("auto") + availableLevels.filter { it != "auto" }).distinct()
        } else {
            listOf("auto", "hd1080", "hd720", "large", "medium", "small", "tiny")
        }
        val qScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val qRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val activeQ = currentQuality.ifBlank { "auto" }
        levels.forEach { code ->
            val label = qualityNames[code] ?: code.uppercase(Locale.US)
            qRow.addView(makeChip(label, code == activeQ) {
                onSelectQuality(code)
                dialog.dismiss()
            })
        }
        qScroll.addView(qRow)
        root.addView(qScroll)

        // Speed Row
        root.addView(sectionTitle("Playback Speed"))
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val sScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val sRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        speeds.forEach { sp ->
            val lbl = if (sp == 1.0f) "Normal" else "${sp}x"
            sRow.addView(makeChip(lbl, kotlin.math.abs(sp - currentSpeed) < 0.05f) {
                onSelectSpeed(sp)
                dialog.dismiss()
            })
        }
        sScroll.addView(sRow)
        root.addView(sScroll)

        // Quick Actions Row (Loop, Captions, App Settings)
        root.addView(sectionTitle("Controls"))
        val actRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
        }
        actRow.addView(makeChip(if (loopEnabled) "Loop: ON" else "Loop: OFF", loopEnabled) {
            onToggleLoop(!loopEnabled)
            dialog.dismiss()
        })
        actRow.addView(makeChip("Captions (CC)", false) {
            onToggleCaptions()
            dialog.dismiss()
        })
        actRow.addView(makeChip("App Settings", false) {
            dialog.dismiss()
            onOpenAppSettings()
        })
        root.addView(actRow)

        root.addView(sectionTitle("Player Buttons"))
        val extraScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val extraRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val extraCmds = listOf(
            "Fullscreen" to "fullscreen",
            "Mute / Unmute" to "mute",
            "Prev" to "prev",
            "Next" to "next"
        )
        extraCmds.forEach { (lbl, cmd) ->
            extraRow.addView(makeChip(lbl, false) {
                dialog.dismiss()
                (ctx as? MainActivity)?.let { act ->
                    act.runOnUiThread {
                        val wvField = MainActivity::class.java.getDeclaredField("playerWebView")
                        wvField.isAccessible = true
                        val wv = wvField.get(act) as? android.webkit.WebView
                        wv?.evaluateJavascript("window.__ptRunControl&&window.__ptRunControl('$cmd');", null)
                    }
                }
            })
        }
        extraScroll.addView(extraRow)
        root.addView(extraScroll)

        val scroll = ScrollView(ctx).apply {
            addView(root)
            translationY = dp(40).toFloat()
            alpha = 0f
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val w = (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt()
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        scroll.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.6f)).withLayer().start()
    }
}
