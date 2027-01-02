package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.text.TextUtils
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.webkit.WebResourceResponse
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.abs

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
            window.__ptTransitionLockUntil = 0;
            window.__ptInPip = false;
            window.__ptInBackground = false;
            window.__ptShouldKeepPlaying = false;
            window.__ptExplicitPause = false;
            window.__ptUserMuted = false;
            window.__ptUnmutedVid = '';
            window.__ptAutoStartedVid = '';
            window.__ptLastAppliedVid = '';
            window.__ptSleepStart = Date.now();
            window.__ptCancelHold = function() {};

            try {
                if (window.__ptPrefQuality && window.__ptPrefQuality !== 'auto') {
                    localStorage.setItem('yt-player-quality', JSON.stringify({ data: window.__ptPrefQuality, expiration: Date.now() + 31536000000, creation: Date.now() }));
                }
            } catch(e) {}

            // Keep background play alive without blocking Android AudioFocus / Mic
            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('resize', function(e) {
                    if (document.documentElement.classList.contains('pt-popup-mode') || document.documentElement.classList.contains('pt-pip-mode')) {
                        e.stopImmediatePropagation();
                    }
                }, true);
            } catch(e) {}

            // Clean pause guard ONLY during System PiP & brief orientation transitions.
            // NEVER interferes with normal taps, Pause button, 10s double-tap seek, or Mic!
            try {
                var origPause = HTMLMediaElement.prototype.pause;
                HTMLMediaElement.prototype.pause = function() {
                    if (!this.ended && !window.__ptExplicitPause) {
                        var now = Date.now();
                        if (window.__ptInPip || window.__ptInBackground || (window.__ptTransitionLockUntil && now < window.__ptTransitionLockUntil)) {
                            return;
                        }
                    }
                    return origPause.apply(this, arguments);
                };
                var origPlay = HTMLMediaElement.prototype.play;
                HTMLMediaElement.prototype.play = function() {
                    window.__ptExplicitPause = false;
                    window.__ptShouldKeepPlaying = true;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = !!(p && p.classList.contains('ad-showing'));
                    if (!window.__ptUserMuted && !isAd) {
                        if (this.muted) this.muted = false;
                        if (this.volume < 1) { try { this.volume = 1; } catch(e) {} }
                    }
                    return origPlay.apply(this, arguments);
                };
            } catch(e) {}

            // Native-Layout Fullscreen Hooks
            try {
                function toggleNativeFs() {
                    var now = Date.now();
                    if (now - window.__ptFsDebounce < 320) return Promise.resolve();
                    window.__ptFsDebounce = now;
                    window.__ptFs = !window.__ptFs;
                    if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) {
                        PlayTubeBridge.toggleFullscreen(window.__ptFs);
                    }
                    return Promise.resolve();
                }
                function exitNativeFs() {
                    var now = Date.now();
                    if (!window.__ptFs || now - window.__ptFsDebounce < 320) return Promise.resolve();
                    window.__ptFsDebounce = now;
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

            // Instant 0ms unmute via video & player API
            window.__ptUnmuteOnce = function(force) {
                if (window.__ptUserMuted && !force) return;
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (p && p.classList.contains('ad-showing')) return;
                var vid = '';
                try { vid = new URL(location.href).searchParams.get('v') || location.pathname; } catch(e) {}
                var v = document.querySelector('video');
                var need = force || (vid && window.__ptUnmutedVid !== vid) || (v && v.muted);
                if (v && need) {
                    if (v.muted) v.muted = false;
                    if (v.volume < 1) { try { v.volume = 1; } catch(e) {} }
                    try {
                        var ub = document.querySelector('.ytp-unmute, .ytm-unmute-button, button[aria-label*="Unmute" i], .ytp-unmute-inner');
                        if (ub && ub.offsetParent !== null) { ub.click(); }
                    } catch(e) {}
                    if (p) {
                        try { if (typeof p.isMuted === 'function' && p.isMuted() && typeof p.unMute === 'function') p.unMute(); } catch(e) {}
                        try { if (typeof p.getVolume === 'function' && p.getVolume() < 100 && typeof p.setVolume === 'function') p.setVolume(100); } catch(e) {}
                    }
                    if (vid) window.__ptUnmutedVid = vid;
                }
            };

            // Always prefer YouTube's player.playVideo() so Play/Pause icon stays 100% synced!
            window.__ptSafePlay = function() {
                var v = document.querySelector('video');
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (!v || v.ended || !v.paused) return;
                window.__ptExplicitPause = false;
                if (!window.__ptUserMuted && v.muted) v.muted = false;
                if (p && typeof p.playVideo === 'function') {
                    try { p.playVideo(); return; } catch(e) {}
                }
                v.play().catch(function(){});
            };

            window.__ptLastTimeVal = -1;
            window.__ptLastTimeAdvAt = 0;
            window.__ptLastResyncAt = 0;

            // Resync YouTube UI if video is actively playing while YouTube got stuck showing Spinner or Play icon
            window.__ptInitSeekbarFix = function() {
                if (window.__ptSeekbarFixBound) return;
                window.__ptSeekbarFixBound = true;
                var scrub = null;
                var holdTimer = null;

                function findBar(el) {
                    if (!el || !el.closest) return null;
                    return el.closest('ytm-progress-bar, .ytm-progress-bar, .progress-bar-line, .ytm-progress-bar-line, .ytp-progress-bar-container, #player-control-overlay [role="slider"], .player-controls-bottom [role="slider"]');
                }

                function getDurationSec(v, p) {
                    try {
                        if (p && typeof p.getDuration === 'function') {
                            var d = p.getDuration();
                            if (d && isFinite(d) && d > 0) return d;
                        }
                    } catch(e) {}
                    return (v && isFinite(v.duration) && v.duration > 0) ? v.duration : 0;
                }

                function commitSeek(frac) {
                    var v = document.querySelector('video');
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var dur = getDurationSec(v, p);
                    if (!dur || dur <= 0) return;
                    var target = Math.max(0, Math.min(dur - 0.2, frac * dur));
                    try { if (p && typeof p.seekTo === 'function') p.seekTo(target, true); } catch(e) {}
                    try { if (v) v.currentTime = target; } catch(e) {}
                    setTimeout(function() {
                        try {
                            var v2 = document.querySelector('video');
                            if (v2 && isFinite(v2.currentTime) && Math.abs(v2.currentTime - target) > 2.0) v2.currentTime = target;
                            if (window.__ptShouldKeepPlaying && !window.__ptExplicitPause && v2 && v2.paused && !v2.ended) {
                                window.__ptSafePlay && window.__ptSafePlay();
                            }
                        } catch(e) {}
                    }, 85);
                }

                function releasePreview(bar) {
                    if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
                    document.documentElement.classList.remove('pt-scrub-holding');
                    try {
                        if (bar) {
                            bar.classList.remove('scrubbing', 'dragging', 'active');
                            if (typeof bar.blur === 'function') bar.blur();
                        }
                        var p = document.querySelector('#movie_player, .html5-video-player');
                        if (p) p.classList.remove('scrubbing', 'ytp-scrubbing');
                    } catch(e) {}
                }

                document.addEventListener('touchstart', function(e) {
                    if (!e.touches || e.touches.length !== 1) return;
                    var bar = findBar(e.target);
                    if (!bar) { releasePreview(null); return; }
                    var line = bar.querySelector('.progress-bar-line, .ytm-progress-bar-line, .ytp-progress-bar') || bar;
                    var rect = line.getBoundingClientRect();
                    if (!rect || rect.width < 20) rect = bar.getBoundingClientRect();
                    var tx = e.touches[0].clientX;
                    scrub = { bar: bar, rect: rect, startX: tx, lastX: tx, startAt: Date.now(), moved: false, holding: false };
                    if (holdTimer) clearTimeout(holdTimer);
                    holdTimer = setTimeout(function() {
                        if (scrub) { scrub.holding = true; document.documentElement.classList.add('pt-scrub-holding'); }
                    }, 210);
                }, true);

                document.addEventListener('touchmove', function(e) {
                    if (!scrub || !e.touches || e.touches.length === 0) return;
                    var tx = e.touches[0].clientX;
                    scrub.lastX = tx;
                    if (Math.abs(tx - scrub.startX) > 6) {
                        scrub.moved = true; scrub.holding = true;
                        document.documentElement.classList.add('pt-scrub-holding');
                    }
                }, true);

                function finishScrub(e) {
                    if (!scrub) return;
                    var s = scrub; scrub = null;
                    if (e && e.changedTouches && e.changedTouches.length > 0) s.lastX = e.changedTouches[0].clientX;
                    var frac = Math.max(0, Math.min(1, (s.lastX - s.rect.left) / Math.max(s.rect.width, 1)));
                    var isQuickTap = (!s.moved && !s.holding && (Date.now() - s.startAt < 240));
                    releasePreview(s.bar);
                    if (isQuickTap) {
                        try { e.preventDefault(); e.stopPropagation(); } catch(err) {}
                        commitSeek(frac);
                    } else {
                        setTimeout(function() { commitSeek(frac); releasePreview(s.bar); }, 45);
                    }
                }

                document.addEventListener('touchend', finishScrub, true);
                document.addEventListener('touchcancel', function() {
                    if (scrub) { var b = scrub.bar; scrub = null; releasePreview(b); }
                }, true);
            };
            window.__ptInitSeekbarFix();

            window.__ptKillChrome = function() {
                try {
                    var inShorts = location.pathname.indexOf('/shorts/') === 0;
                    if (!inShorts) {
                        document.documentElement.classList.add('pt-player-only');
                    }
                    document.querySelectorAll('ytm-mobile-topbar-renderer, ytm-header-bar, .mobile-topbar-header, #header-bar, header, header[role="banner"], ytm-app-banner, .open-app-button, .ytp-unmute, .ytp-unmute-inner, .ytm-unmute-button, button.ytp-unmute, .ytm-mute-button').forEach(function(el) {
                        el.style.setProperty('display', 'none', 'important');
                        el.style.setProperty('height', '0px', 'important');
                        el.style.setProperty('visibility', 'hidden', 'important');
                        el.style.setProperty('opacity', '0', 'important');
                        el.style.setProperty('pointer-events', 'none', 'important');
                    });
                    var v = document.querySelector('video');
                    if (v && v.muted && !window.__ptUserMuted && window.__ptUnmuteOnce) {
                        window.__ptUnmuteOnce(false);
                    }
                } catch(e) {}
            };
            if (!window.__ptKillObs && typeof MutationObserver !== 'undefined') {
                try {
                    window.__ptKillObs = new MutationObserver(function() {
                        if (window.__ptKillTimer) return;
                        window.__ptKillTimer = setTimeout(function() {
                            window.__ptKillTimer = null;
                            window.__ptKillChrome();
                        }, 60);
                    });
                    if (document.documentElement) {
                        window.__ptKillObs.observe(document.documentElement, { childList: true, subtree: true });
                    }
                    window.__ptKillChrome();
                } catch(e) {}
            }

            window.__ptResyncUi = function(hideOverlay) {
                try {
                    document.querySelectorAll('ytm-mobile-topbar-renderer, ytm-header-bar, .mobile-topbar-header, #header-bar, header[role="banner"], ytm-app-banner, .ytp-unmute, .ytm-unmute-button, .ytp-unmute-inner').forEach(function(el) {
                        el.style.setProperty('display', 'none', 'important');
                        el.style.setProperty('height', '0px', 'important');
                        el.style.setProperty('visibility', 'hidden', 'important');
                    });
                    var v0 = document.querySelector('video');
                    if (v0 && v0.muted && !window.__ptUserMuted && window.__ptUnmuteOnce) window.__ptUnmuteOnce(false);
                    if (window.__ptSendStoryboard) window.__ptSendStoryboard();
                } catch(e) {}
                var v = document.querySelector('video');
                if (!v) {
                    document.documentElement.classList.remove('pt-actually-playing');
                    return;
                }
                var now = Date.now();
                var ct = v.currentTime || 0;
                if (Math.abs(ct - window.__ptLastTimeVal) > 0.05) {
                    window.__ptLastTimeVal = ct;
                    window.__ptLastTimeAdvAt = now;
                }
                var isAdvancing = !v.paused && !v.ended && v.readyState >= 3 && (now - window.__ptLastTimeAdvAt < 1800);
                document.documentElement.classList.toggle('pt-actually-playing', isAdvancing);
                if (!isAdvancing) return;

                var p = document.querySelector('#movie_player, .html5-video-player');
                var st = -99;
                try { if (p && typeof p.getPlayerState === 'function') st = p.getPlayerState(); } catch(e) {}

                var stuckPausedBtn = false;
                var midBtn = document.querySelector('.player-controls-middle button[aria-label*="Play" i], .player-control-play-pause-icon[aria-label*="Play" i]');
                if (midBtn) {
                    var lbl = (midBtn.getAttribute('aria-label') || '').toLowerCase();
                    if (lbl.indexOf('play') !== -1 && lbl.indexOf('pause') === -1) stuckPausedBtn = true;
                }
                var stuckClass = !!(p && (p.classList.contains('paused-mode') || p.classList.contains('buffering-mode') || p.classList.contains('unstarted-mode')));
                var needsSync = hideOverlay || (st !== -99 && st !== 1) || stuckPausedBtn || stuckClass;

                if (needsSync && (hideOverlay || now - window.__ptLastResyncAt > 900)) {
                    window.__ptLastResyncAt = now;
                    try {
                        v.dispatchEvent(new Event('play'));
                        v.dispatchEvent(new Event('playing'));
                        v.dispatchEvent(new Event('canplay'));
                    } catch(e) {}
                    if (p) {
                        try {
                            p.classList.remove('paused-mode', 'buffering-mode', 'unstarted-mode');
                            p.classList.add('playing-mode');
                            if (typeof p.playVideo === 'function' && st !== 1) {
                                p.playVideo();
                            }
                        } catch(e) {}
                    }
                    if (hideOverlay) {
                        try {
                            var ov = document.querySelector('#player-control-overlay');
                            if (ov) ov.classList.remove('fadein');
                        } catch(e) {}
                    }
                }
            };

            // Emit Gemini sparkle when tapping any player control icon (never on empty video background)
            document.addEventListener('touchstart', function(e) {
                if (!e.touches || !e.touches.length) return;
                var t = e.target;
                if (t && t.closest && t.closest('button, [role="button"], .ytp-progress-bar-container, .progress-bar-line, #pt-video-audio-btn')) {
                    if (window.PlayTubeBridge && PlayTubeBridge.onControlSparkle) {
                        var touch = e.touches[0];
                        var vw = window.innerWidth || 1;
                        var vh = window.innerHeight || 1;
                        PlayTubeBridge.onControlSparkle(touch.clientX / vw, touch.clientY / vh);
                    }
                }
            }, { passive: true, capture: true });

            // Strip "In this video >" chapter/key-moments pill from EVERY video
            function hideInThisVideoPills() {
                var prevBtns = document.querySelectorAll('#player-control-overlay button[aria-label*="Previous" i], #player-control-overlay .ytp-prev-button, #player-control-overlay button[aria-label*="પાછ"]');
                for (var j = 0; j < prevBtns.length; j++) {
                    try { prevBtns[j].removeAttribute('disabled'); prevBtns[j].setAttribute('aria-disabled', 'false'); } catch(e) {}
                }
                var nodes = document.querySelectorAll('#player-control-overlay button, #player-control-overlay [role="button"], .player-controls-bottom button');
                for (var i = 0; i < nodes.length; i++) {
                    var txt = (nodes[i].innerText || nodes[i].textContent || '').trim().toLowerCase();
                    if (txt.indexOf('in this video') !== -1 || txt.indexOf('key moments') !== -1 || txt.indexOf('આ વિડિયોમાં') !== -1 || txt.indexOf('इस वीडियो में') !== -1) {
                        nodes[i].style.setProperty('display', 'none', 'important');
                        if (nodes[i].parentElement && nodes[i].parentElement.tagName && nodes[i].parentElement.tagName.toLowerCase().indexOf('chapter') !== -1) {
                            nodes[i].parentElement.style.setProperty('display', 'none', 'important');
                        }
                    }
                }
            }

            // Reliably find Settings gear (by selector OR rightmost top button) & inject Speaker button beside it
            function findSettingsAnchor() {
                var direct = document.querySelector(
                    'button.player-settings-icon, .ytp-settings-button, ' +
                    '.player-controls-top button[aria-label*="Settings" i], ' +
                    '.player-controls-top button[aria-label*="More" i], ' +
                    '#player-control-overlay button[aria-label*="Settings" i]'
                );
                if (direct) return direct;
                var ov = document.querySelector('#player-control-overlay, .player-controls-top');
                if (!ov) return null;
                var ovRect = ov.getBoundingClientRect();
                if (ovRect.width <= 0) return null;
                var best = null, bestX = -1;
                var btns = ov.querySelectorAll('button, [role="button"]');
                for (var i = 0; i < btns.length; i++) {
                    var b = btns[i];
                    if (b.id === 'pt-video-audio-btn') continue;
                    var r = b.getBoundingClientRect();
                    if (r.width > 12 && r.height > 12 && (r.top - ovRect.top) < 70 && r.right > bestX) {
                        bestX = r.right;
                        best = b;
                    }
                }
                return best;
            }

            function ensureVideoAudioBtn() {
                hideInThisVideoPills();
                if (!document.documentElement.classList.contains('pt-player-only')) return;
                var gear = findSettingsAnchor();
                if (!gear || !gear.parentNode) return;
                var anchor = gear;
                if (gear.parentNode && gear.parentNode.tagName &&
                    gear.parentNode.tagName.toLowerCase().indexOf('renderer') !== -1 &&
                    gear.parentNode.parentNode) {
                    anchor = gear.parentNode;
                }
                var parent = anchor.parentNode;
                if (!parent) return;
                var existing = document.getElementById('pt-video-audio-btn');
                if (existing) {
                    if (existing.parentNode !== parent) {
                        try { parent.insertBefore(existing, anchor); } catch(e) {}
                    }
                    return;
                }
                var btn = document.createElement('button');
                btn.id = 'pt-video-audio-btn';
                btn.type = 'button';
                btn.setAttribute('aria-label', 'Audio Output');
                btn.style.cssText = 'display:inline-flex !important;align-items:center;justify-content:center;width:38px;height:38px;min-width:38px;padding:0;margin:0 2px;background:transparent;border:none;outline:none;color:#fff;cursor:pointer;vertical-align:middle;pointer-events:auto !important;flex-shrink:0;z-index:30;-webkit-tap-highlight-color:transparent;';
                btn.innerHTML = '<svg viewBox="0 0 24 24" width="21" height="21" fill="none" stroke="white" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" fill="white"></polygon><path d="M15.54 8.46a5 5 0 0 1 0 7.07"></path><path d="M19.07 4.93a10 10 0 0 1 0 14.14"></path></svg>';
                var fire = function(ev) {
                    ev.preventDefault();
                    ev.stopPropagation();
                    ev.stopImmediatePropagation();
                    var now = Date.now();
                    if (now - (window.__ptAudioBtnTs || 0) < 350) return;
                    window.__ptAudioBtnTs = now;
                    if (window.PlayTubeBridge && PlayTubeBridge.openAudioOutput) {
                        PlayTubeBridge.openAudioOutput();
                    }
                };
                btn.addEventListener('click', fire, true);
                btn.addEventListener('touchend', fire, true);
                try { parent.insertBefore(btn, anchor); } catch(e) {}
            }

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
                try {
                    window.__ptPrefQuality = q || 'auto';
                    window.__ptQualitySwitchUntil = Date.now() + 2800;
                    if (q && q !== 'auto') {
                        try {
                            localStorage.setItem('yt-player-quality', JSON.stringify({ data: q, expiration: Date.now() + 31536000000, creation: Date.now() }));
                        } catch(e) {}
                    } else {
                        try { localStorage.removeItem('yt-player-quality'); } catch(e) {}
                    }
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var v = document.querySelector('video');
                    var curT = 0;
                    try { curT = (p && typeof p.getCurrentTime === 'function') ? p.getCurrentTime() : (v ? v.currentTime : 0); } catch(e) {}
                    var wasPlaying = v ? (!v.paused && !v.ended) : true;
                    if (p) {
                        var target = (q === 'auto' || !q) ? 'default' : q;
                        if (typeof p.setPlaybackQualityRange === 'function') {
                            try { p.setPlaybackQualityRange(target, target); } catch(e) {}
                        }
                        if (typeof p.setPlaybackQuality === 'function') {
                            try { p.setPlaybackQuality(target); } catch(e) {}
                        }
                        // Gentle in-place buffer nudge (+0.05s) switches MSE resolution smoothly WITHOUT reloading from 0:00!
                        if (curT > 0.3 && typeof p.seekTo === 'function') {
                            setTimeout(function() {
                                try {
                                    var p2 = document.querySelector('#movie_player, .html5-video-player');
                                    var v2 = document.querySelector('video');
                                    var nowT = (p2 && typeof p2.getCurrentTime === 'function') ? p2.getCurrentTime() : (v2 ? v2.currentTime : curT);
                                    if (!isFinite(nowT) || nowT < 0.2) nowT = curT;
                                    if (p2 && typeof p2.seekTo === 'function') p2.seekTo(nowT, true);
                                    if (wasPlaying && v2 && v2.paused && window.__ptSafePlay) window.__ptSafePlay();
                                } catch(e) {}
                            }, 90);
                        }
                    }
                } catch(e) {}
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

            window.__ptLastSbVid = '';
            window.__ptSendStoryboard = function() {
                try {
                    if (!window.PlayTubeBridge || !PlayTubeBridge.onStoryboardSpec) return;
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!vid || vid.length !== 11 || window.__ptLastSbVid === vid) return;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var pr = null;
                    try { if (p && typeof p.getPlayerResponse === 'function') pr = p.getPlayerResponse(); } catch(e) {}
                    if (!pr && window.ytInitialPlayerResponse) pr = window.ytInitialPlayerResponse;
                    var spec = pr && pr.storyboards && pr.storyboards.playerStoryboardSpecRenderer && pr.storyboards.playerStoryboardSpecRenderer.spec;
                    if (spec && typeof spec === 'string' && spec.indexOf('|') !== -1) {
                        window.__ptLastSbVid = vid;
                        PlayTubeBridge.onStoryboardSpec(vid, spec);
                    }
                } catch(e) {}
            };

            window.__ptCcCues = []; window.__ptCcVid = ''; window.__ptCcTimer = 0;
            window.__ptStopNativeCc = function() {
                window.__ptCcCues = [];
                if (window.__ptCcTimer) { clearInterval(window.__ptCcTimer); window.__ptCcTimer = 0; }
                var box = document.getElementById('pt-native-cc');
                if (box) { box.style.display = 'none'; box.textContent = ''; }
            };
            function ensureNativeCcBox() {
                var host = document.querySelector('#player-container-id, #movie_player') || document.body;
                var box = document.getElementById('pt-native-cc');
                if (!box && host) {
                    box = document.createElement('div');
                    box.id = 'pt-native-cc';
                    box.style.cssText = 'position:absolute;left:50%;bottom:12%;transform:translateX(-50%);max-width:88%;padding:6px 14px;border-radius:16px;color:#fff;font-size:14px;line-height:1.32;font-weight:600;text-align:center;pointer-events:none;z-index:2147483000;display:none;background:linear-gradient(155deg,rgba(255,255,255,0.18),rgba(10,14,24,0.62));backdrop-filter:blur(18px) saturate(190%);-webkit-backdrop-filter:blur(18px) saturate(190%);border:0.5px solid rgba(255,255,255,0.28);box-shadow:inset 0.8px 0.8px 0 rgba(255,255,255,0.52),0 6px 20px rgba(0,0,0,0.35);text-shadow:0 1px 3px rgba(0,0,0,0.75);white-space:pre-line;';
                    host.appendChild(box);
                }
                return box;
            }
            function renderNativeCcTick() {
                if (!window.__ptCaptionsOn) { window.__ptStopNativeCc(); return; }
                var box = ensureNativeCcBox(); if (!box) return;
                var ytCap = document.querySelector('.ytp-caption-segment, .captions-text');
                if (ytCap && ytCap.textContent && ytCap.textContent.trim().length > 0 && ytCap.offsetParent !== null) { box.style.display = 'none'; return; }
                var v = document.querySelector('video'); var cues = window.__ptCcCues || [];
                if (!v || !cues.length) { box.style.display = 'none'; return; }
                var tMs = (v.currentTime || 0) * 1000; var lines = [];
                for (var i = 0; i < cues.length; i++) {
                    var c = cues[i];
                    if (tMs >= c.s && tMs <= c.e) lines.push(c.t);
                    else if (c.s > tMs + 500) break;
                }
                var txt = lines.join('\n').trim();
                if (txt) { if (box.textContent !== txt) box.textContent = txt; box.style.display = 'block'; }
                else box.style.display = 'none';
            }
            function loadNativeCcFromBaseUrl(baseUrl, vid, seq) {
                if (!baseUrl) return;
                var u = baseUrl + (baseUrl.indexOf('?') >= 0 ? '&' : '?') + 'fmt=json3';
                fetch(u, { credentials: 'include' }).then(function(r) { return r.text(); }).then(function(txt) {
                    if (!window.__ptCaptionsOn || window.__ptCcSeq !== seq) return;
                    var cues = [];
                    try {
                        var evs = (JSON.parse(txt) || {}).events || [];
                        for (var i = 0; i < evs.length; i++) {
                            var ev = evs[i]; if (!ev || !ev.segs) continue;
                            var str = ev.segs.map(function(sg) { return sg.utf8 || ''; }).join('').replace(/\s+/g, ' ').trim();
                            if (!str) continue;
                            var st = ev.tStartMs || 0;
                            cues.push({ s: st, e: st + Math.max(800, ev.dDurationMs || 2800), t: str });
                        }
                    } catch(e) {}
                    if (cues.length) {
                        window.__ptCcVid = vid; window.__ptCcCues = cues;
                        if (window.__ptCcTimer) clearInterval(window.__ptCcTimer);
                        window.__ptCcTimer = setInterval(renderNativeCcTick, 180);
                        renderNativeCcTick();
                    }
                }).catch(function(){});
            }
            window.__ptToggleCaptions = function() {
                try {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var v = document.querySelector('video');
                    var domBtn = document.querySelector('.ytm-closed-captioning-button, .ytp-subtitles-button, button[aria-label*="Caption"], button[aria-label*="Subtitles"]');
                    var curVid = ''; try { curVid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (window.__ptCcVid && curVid && window.__ptCcVid !== curVid) window.__ptStopNativeCc();
                    var curTrack = null;
                    if (p && typeof p.getOption === 'function') { try { curTrack = p.getOption('captions', 'track') || p.getOption('cc', 'track'); } catch(e) {} }
                    var domTrackShowing = false;
                    if (v && v.textTracks) { for (var ti = 0; ti < v.textTracks.length; ti++) { if (v.textTracks[ti].mode === 'showing') { domTrackShowing = true; break; } } }
                    var isCurrentlyOn = !!(window.__ptCaptionsOn || (curTrack && curTrack.languageCode) || domTrackShowing);
                    var seq = (window.__ptCcSeq = (window.__ptCcSeq || 0) + 1);
                    if (isCurrentlyOn) {
                        window.__ptCaptionsOn = false; window.__ptStopNativeCc();
                        try { document.documentElement.classList.add('pt-cc-off'); } catch(e) {}
                        if (p && typeof p.setOption === 'function') { try { p.setOption('captions', 'track', {}); } catch(e) {} try { p.setOption('cc', 'track', {}); } catch(e) {} }
                        if (v && v.textTracks) { for (var j = 0; j < v.textTracks.length; j++) { try { v.textTracks[j].mode = 'disabled'; } catch(e) {} } }
                        if (domBtn && domBtn.getAttribute('aria-pressed') === 'true') { try { domBtn.click(); } catch(e) {} }
                        return 'OFF';
                    }
                    try { document.documentElement.classList.remove('pt-cc-off'); } catch(e) {}
                    if (p && typeof p.loadModule === 'function') { try { p.loadModule('captions'); } catch(e) {} try { p.loadModule('cc'); } catch(e) {} }
                    function readTracks() {
                        var pr = null;
                        try { if (p && typeof p.getPlayerResponse === 'function') pr = p.getPlayerResponse(); } catch(e) {}
                        if ((!pr || (curVid && pr.videoDetails && pr.videoDetails.videoId !== curVid)) && window.ytInitialPlayerResponse && window.ytInitialPlayerResponse.videoDetails && (!curVid || window.ytInitialPlayerResponse.videoDetails.videoId === curVid)) pr = window.ytInitialPlayerResponse;
                        var ct = pr && pr.captions && pr.captions.playerCaptionsTracklistRenderer && pr.captions.playerCaptionsTracklistRenderer.captionTracks;
                        if (ct && ct.length) return ct.map(function(t) { var nm = (t.name && (t.name.simpleText || (t.name.runs && t.name.runs[0] && t.name.runs[0].text))) || t.languageCode || 'CC'; return { languageCode: t.languageCode, vss_id: t.vssId || '', displayName: nm, baseUrl: t.baseUrl || '' }; });
                        var opt = [];
                        if (p && typeof p.getOption === 'function') { try { opt = p.getOption('captions', 'tracklist') || p.getOption('cc', 'tracklist') || []; } catch(e) {} }
                        return opt || [];
                    }
                    function pickBest(list) {
                        return list.find(function(t) { return /^en/i.test(t.languageCode || '') && !/asr/i.test(t.vss_id || ''); })
                            || list.find(function(t) { return /^(gu|hi)/i.test(t.languageCode || ''); })
                            || list.find(function(t) { return /^en/i.test(t.languageCode || ''); })
                            || list[0];
                    }
                    function applyTrack(pick) {
                        if (!pick) return;
                        if (p && typeof p.setOption === 'function') {
                            try { p.setOption('captions', 'track', { languageCode: pick.languageCode, vss_id: pick.vss_id || '' }); } catch(e) {}
                            try { p.setOption('cc', 'track', { languageCode: pick.languageCode, vss_id: pick.vss_id || '' }); } catch(e) {}
                            try { p.setOption('captions', 'reload', true); } catch(e) {}
                        }
                        if (p && typeof p.toggleSubtitlesOn === 'function') { try { p.toggleSubtitlesOn(); } catch(e) {} }
                        if (v && v.textTracks && v.textTracks.length) {
                            for (var k = 0; k < v.textTracks.length; k++) {
                                try {
                                    var lang = (v.textTracks[k].language || '').toLowerCase();
                                    var want = (pick.languageCode || '').toLowerCase();
                                    v.textTracks[k].mode = (k === 0 || (want && lang.indexOf(want) === 0)) ? 'showing' : 'disabled';
                                } catch(e) {}
                            }
                        }
                    }
                    var tracks = readTracks();
                    if (tracks.length) {
                        var chosen = pickBest(tracks);
                        window.__ptCaptionsOn = true; applyTrack(chosen);
                        if (chosen.baseUrl) loadNativeCcFromBaseUrl(chosen.baseUrl, curVid, seq);
                        [280, 750].forEach(function(ms) { setTimeout(function() { if (!window.__ptCaptionsOn || window.__ptCcSeq !== seq) return; try { document.documentElement.classList.remove('pt-cc-off'); } catch(e) {} applyTrack(chosen); }, ms); });
                        return 'ON:' + (chosen.displayName || chosen.languageName || chosen.name || chosen.languageCode || 'ON');
                    }
                    if (v && v.textTracks && v.textTracks.length) { try { v.textTracks[0].mode = 'showing'; } catch(e) {} window.__ptCaptionsOn = true; return 'ON:CC'; }
                    window.__ptCaptionsOn = false; return 'NONE';
                } catch(e) { window.__ptCaptionsOn = false; return 'NONE'; }
            };

            window.__ptRunControl = function(kind) {
                var v = document.querySelector('video');
                if (kind === 'fullscreen') {
                    window.__ptFs = !window.__ptFs;
                    if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) PlayTubeBridge.toggleFullscreen(window.__ptFs);
                    return;
                }
                if (kind === 'mute') {
                    if (v) {
                        window.__ptUserMuted = !v.muted;
                        v.muted = window.__ptUserMuted;
                    }
                    return;
                }
                if (kind === 'next') {
                    if (window.PlayTubeBridge && PlayTubeBridge.onVideoEnded) PlayTubeBridge.onVideoEnded();
                    return;
                }
                if (kind === 'prev') {
                    if (window.PlayTubeBridge && PlayTubeBridge.onPrevRequested) {
                        PlayTubeBridge.onPrevRequested();
                        return;
                    }
                    if (v) v.currentTime = 0;
                    return;
                }
                if (kind === 'captions') {
                    window.__ptToggleCaptions();
                }
            };

            // Intercept ONLY Fullscreen & Settings gear button clicks — let tap, double-tap 10s seek, and Play/Pause work 100% natively!
            document.addEventListener('click', function(e) {
                var el = e.target;
                if (!el || !el.closest) return;
                if (el.closest('#pt-video-audio-btn')) return;
                if (!document.documentElement.classList.contains('pt-player-only')) return;

                var btn = el.closest('button, [role="button"]');
                if (!btn) return;

                var lbl = (btn.getAttribute('aria-label') || btn.getAttribute('title') || '').toLowerCase();
                if (lbl.indexOf('unmute') !== -1) { window.__ptUserMuted = false; return; }
                if (lbl.indexOf('mute') !== -1) { window.__ptUserMuted = true; return; }

                var isFs = btn.classList.contains('fullscreen-icon') || btn.classList.contains('ytp-fullscreen-button') ||
                    lbl.indexOf('full screen') !== -1 || lbl.indexOf('fullscreen') !== -1;
                if (isFs) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    var now = Date.now();
                    if (now - window.__ptFsDebounce >= 320) {
                        window.__ptFsDebounce = now;
                        window.__ptFs = !window.__ptFs;
                        if (window.PlayTubeBridge && PlayTubeBridge.toggleFullscreen) {
                            PlayTubeBridge.toggleFullscreen(window.__ptFs);
                        }
                    }
                    return;
                }

                var isGear = btn.classList.contains('player-settings-icon') || btn.classList.contains('ytp-settings-button') ||
                    lbl === 'settings' || lbl.indexOf('playback settings') !== -1 || lbl.indexOf('video settings') !== -1 ||
                    lbl.indexOf('સેટિંગ') !== -1 || lbl.indexOf('सेटिंग') !== -1;
                if (isGear) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    window.__ptOpenNativeSettings();
                    return;
                }

                var mid = btn.closest('.player-controls-middle');
                var midBtns = mid ? mid.querySelectorAll('button') : null;
                var midIdx = -1;
                if (midBtns && midBtns.length >= 3) {
                    for (var mi = 0; mi < midBtns.length; mi++) { if (midBtns[mi] === btn) { midIdx = mi; break; } }
                }
                var isPrev = (midIdx === 0) || btn.classList.contains('ytp-prev-button') || lbl.indexOf('previous') !== -1 || lbl.indexOf('પાછ') !== -1 || lbl.indexOf('पिछला') !== -1;
                if (isPrev) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    if (window.PlayTubeBridge && PlayTubeBridge.onPrevRequested) {
                        PlayTubeBridge.onPrevRequested();
                    }
                    return;
                }

                var isNext = (midBtns && midBtns.length >= 3 && midIdx === midBtns.length - 1) || btn.classList.contains('ytp-next-button') || lbl === 'next video' || lbl === 'next' || lbl.indexOf('next video') !== -1 || lbl.indexOf('આગળ') !== -1 || lbl.indexOf('अगला') !== -1;
                if (isNext) {
                    e.preventDefault();
                    e.stopImmediatePropagation();
                    if (window.PlayTubeBridge && PlayTubeBridge.onVideoEnded) {
                        PlayTubeBridge.onVideoEnded();
                    }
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

            // Clean CSS: Invisible 0.1px sub-pixel non-fullscreen inset, Landscape Split, Fullscreen, Popup & PiP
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
                    'html.pt-player-only:not(.pt-native-fs):not(.pt-land-split):not(.pt-pip-mode):not(.pt-popup-mode) #player-container-id { position: fixed !important; top: 0 !important; left: 0 !important; right: auto !important; bottom: auto !important; width: calc(100vw - 0.1px) !important; height: calc(56.25vw - 0.1px) !important; max-height: calc(62vh - 0.1px) !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; overflow: hidden !important; box-sizing: border-box !important; }' +
                    'html.pt-player-only.pt-land-split:not(.pt-native-fs):not(.pt-pip-mode):not(.pt-popup-mode) #player-container-id { position: fixed !important; top: 0 !important; left: 0 !important; right: auto !important; bottom: auto !important; width: calc(58vw - 0.1px) !important; height: calc(100vh - 0.1px) !important; max-height: calc(100vh - 0.1px) !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; overflow: hidden !important; box-sizing: border-box !important; }' +
                    'html.pt-popup-mode #player-container-id { position: fixed !important; top: 0 !important; left: 0 !important; right: auto !important; bottom: auto !important; width: 100vw !important; height: 56.25vw !important; max-height: 100vh !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; overflow: hidden !important; }' +
                    '@media (orientation: landscape) { html.pt-popup-mode #player-container-id { width: 177.78vh !important; height: 100vh !important; max-width: 100vw !important; } }' +
                    'html.pt-native-fs #player-container-id, html.pt-pip-mode #player-container-id { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; max-height: 100vh !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; overflow: hidden !important; }' +
                    'html.pt-player-only #player { position: absolute !important; inset: 0 !important; width: 100% !important; height: 100% !important; margin: 0 !important; padding: 0 !important; z-index: 1 !important; }' +
                    'html.pt-player-only .player-size, html.pt-player-only #movie_player, html.pt-player-only .html5-video-player, html.pt-player-only .html5-video-container { position: absolute !important; inset: 0 !important; width: 100% !important; height: 100% !important; min-height: 0 !important; max-height: 100% !important; margin: 0 !important; padding: 0 !important; box-sizing: border-box !important; transform: none !important; }' +
                    'html.pt-player-only #player-control-container, html.pt-player-only #player-control-overlay { position: absolute !important; inset: 0 !important; width: 100% !important; height: 100% !important; z-index: 25 !important; }' +
                    'html.pt-player-only button[aria-label*="Previous" i], html.pt-player-only .ytp-prev-button, html.pt-player-only .player-controls-middle button { opacity: 1 !important; pointer-events: auto !important; }' +
                    'html.pt-player-only video, html.pt-player-only .html5-main-video { position: absolute !important; top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important; width: 100% !important; height: 100% !important; margin: 0 !important; padding: 0 !important; transform: none !important; object-fit: contain !important; opacity: 1 !important; }' +
                    '/* pt-kill-topbar */ ytm-mobile-topbar-renderer, ytm-header-bar, .mobile-topbar-header, #header-bar, header, header.mobile-topbar-header, header[role="banner"], ytm-pivot-bar-renderer, .open-app-button, ytm-promo-banner-renderer, ytm-app-banner, .ytm-autonav-bar, .mobile-topbar-header-content, .ytp-unmute, .ytp-unmute-inner, .ytp-unmute-icon, .ytp-unmute-text, .ytm-unmute-button, button.ytp-unmute, .ytm-mute-button { display: none !important; visibility: hidden !important; height: 0 !important; max-height: 0 !important; opacity: 0 !important; pointer-events: none !important; }' +
                    'html.pt-player-only #player-control-overlay, html.pt-player-only #player-control-container, html.pt-player-only .player-controls-content, html.pt-player-only .player-controls-top, html.pt-player-only .player-controls-middle, html.pt-player-only .player-controls-bottom, html.pt-player-only .ytp-chrome-top, html.pt-player-only .ytp-chrome-bottom { display: none !important; opacity: 0 !important; pointer-events: none !important; }' +
                    'html.pt-player-only .ytp-caption-window-container, html.pt-player-only .caption-window, html.pt-player-only .captions-text { display: block !important; visibility: visible !important; opacity: 1 !important; pointer-events: none !important; z-index: 22 !important; }' +
                    'html.pt-player-only.pt-cc-off .ytp-caption-window-container, html.pt-cc-off .ytp-caption-window-container, html.pt-cc-off .caption-window, html.pt-cc-off .captions-text { display: none !important; opacity: 0 !important; visibility: hidden !important; }' +
                    'html:not(.pt-scrub-holding) ytm-storyboard-frame, html:not(.pt-scrub-holding) .ytm-storyboard-frame, html:not(.pt-scrub-holding) .ytm-scrubber-preview, html:not(.pt-scrub-holding) .scrubber-thumbnail-container, html:not(.pt-scrub-holding) .ytm-progress-bar-storyboard, html:not(.pt-scrub-holding) .ytp-tooltip.ytp-preview, html:not(.pt-scrub-holding) #player-control-overlay .thumbnail-preview, html:not(.pt-scrub-holding) #player-control-overlay [class*="storyboard" i], html:not(.pt-scrub-holding) #player-control-overlay [class*="scrubber-preview" i] { opacity: 0 !important; visibility: hidden !important; pointer-events: none !important; }' +
                    '/* pt-hide-web-controls */ #player-control-overlay, .player-controls-content, ytm-custom-control, .ytm-custom-control, .player-controls-top, .player-controls-bottom, .player-controls-middle, .ytp-chrome-top, .ytp-chrome-bottom, .ytp-bezel-text-wrapper, .ytm-player-controls-background { display: none !important; opacity: 0 !important; pointer-events: none !important; }' +
                    'html.pt-actually-playing .spinner, html.pt-actually-playing .ytp-spinner, html.pt-actually-playing .ytm-spinner, html.pt-actually-playing #player-control-overlay .spinner, html.pt-actually-playing .player-loading-overlay { display: none !important; opacity: 0 !important; visibility: hidden !important; }' +
                    'html.pt-zoom-fill #player-container-id, html.pt-zoom-fill #movie_player, html.pt-zoom-fill .html5-video-player, html.pt-zoom-fill .html5-video-container { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; }' +
                    'html.pt-zoom-fill video, html.pt-zoom-fill .html5-main-video { position: fixed !important; top: 0 !important; left: 0 !important; margin: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; max-width: none !important; max-height: none !important; transform: none !important; }' +
                    'html.pt-zoom-deep video, html.pt-zoom-deep .html5-main-video { object-fit: cover !important; transform: scale(1.38) !important; transform-origin: center center !important; transition: transform 0.2s ease !important; }' +
                    'html.pt-popup-mode #player-control-overlay, html.pt-popup-mode .player-controls-content, html.pt-popup-mode .player-controls-background, html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode .ytp-chrome-bottom, html.pt-popup-mode .ytp-spinner, html.pt-popup-mode #pt-video-audio-btn, html.pt-pip-mode #player-control-overlay, html.pt-pip-mode .player-controls-content, html.pt-pip-mode .player-controls-background, html.pt-pip-mode .player-controls-top, html.pt-pip-mode .ytp-chrome-top, html.pt-pip-mode .ytp-chrome-bottom, html.pt-pip-mode .ytp-spinner, html.pt-pip-mode #pt-video-audio-btn { display: none !important; opacity: 0 !important; }' +
                    'html.pt-popup-mode video, html.pt-popup-mode .html5-main-video { object-fit: cover !important; }' + 'html.pt-pip-mode video, html.pt-pip-mode .html5-main-video { object-fit: contain !important; width: 100% !important; height: 100% !important; max-width: 100% !important; max-height: 100% !important; transform: none !important; }' +
                    'button.ytp-unmute, .ytp-unmute, .ytm-mute-button, button.ytm-mute-button, .ytp-muted-autoplay-endscreen-overlay, ytm-player-unmute-button-renderer, button[aria-label*="Unmute" i], button[aria-label*="Tap to unmute" i] { display: none !important; opacity: 0 !important; visibility: hidden !important; pointer-events: none !important; }' +
                    '.ytm-chapter-title, ytm-macro-markers-entrypoint-renderer, .macro-markers-entrypoint, .ytp-chapter-container, .player-controls-bottom .ytm-chapter-title, button[aria-label*="In this video" i], button[aria-label*="View chapters" i], .time-display + button, .ytm-time-display + button { display: none !important; opacity: 0 !important; visibility: hidden !important; pointer-events: none !important; }' +
                    'html.pt-shorts-only like-button-view-model, html.pt-shorts-only dislike-button-view-model, html.pt-shorts-only ytm-like-button-renderer, html.pt-shorts-only #comments-button, html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="like" i], html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="comment" i], html.pt-shorts-only ytm-reel-player-overlay-renderer button[aria-label*="Remix" i] { display: none !important; }' +
                    '@keyframes ptIosPop { 0% { opacity: 0; transform: translateY(16px) scale(0.96); } 100% { opacity: 1; transform: translateY(0) scale(1); } }' +
                    'html, body, button, input { font-family: -apple-system, BlinkMacSystemFont, "SF Pro Display", "SF Pro Text", sans-serif !important; -webkit-tap-highlight-color: transparent !important; }' +
                    'bottom-sheet-container, ytm-bottom-sheet-renderer, .dialog-container, tp-yt-paper-dialog, yt-bottom-sheet-view-model { z-index: 2147483647 !important; pointer-events: auto !important; }' +
                    'ytm-bottom-sheet-renderer .bottom-sheet-layout-content-wrapper, yt-bottom-sheet-view-model .bottom-sheet-layout-content-wrapper, tp-yt-paper-dialog, .dialog-container .dialog { background: linear-gradient(150deg, rgba(255, 255, 255, 0.14), rgba(14, 17, 26, 0.54)) !important; backdrop-filter: blur(26px) saturate(200%) !important; -webkit-backdrop-filter: blur(26px) saturate(200%) !important; border: 0.5px solid rgba(255, 255, 255, 0.28) !important; border-radius: 28px !important; box-shadow: inset 1px 1px 0.5px rgba(255, 255, 255, 0.54), inset -1px -1px 0.5px rgba(255, 255, 255, 0.20), 0 18px 44px rgba(0, 0, 0, 0.30) !important; animation: ptIosPop 0.26s cubic-bezier(0.22, 1, 0.36, 1) !important; overflow: hidden !important; }' +
                    'ytm-bottom-sheet-renderer button, yt-bottom-sheet-view-model button, .ytm-menu-item button { border-radius: 14px !important; transition: transform 0.14s ease, background 0.16s ease !important; }' +
                    'ytm-bottom-sheet-renderer button:active, yt-bottom-sheet-view-model button:active { transform: scale(0.96) !important; background: rgba(255, 255, 255, 0.12) !important; }' +
                    'html.pt-player-only .caption-window { background: linear-gradient(160deg, rgba(255, 255, 255, 0.12), rgba(12, 14, 22, 0.46)) !important; backdrop-filter: blur(20px) saturate(190%) !important; -webkit-backdrop-filter: blur(20px) saturate(190%) !important; border: 0.5px solid rgba(255, 255, 255, 0.26) !important; box-shadow: inset 0.8px 0.8px 0 rgba(255, 255, 255, 0.46), inset -0.8px -0.8px 0 rgba(255, 255, 255, 0.16) !important; border-radius: 16px !important; padding: 4px 10px !important; }' +
                    'html.pt-shorts-only ytm-reel-player-overlay-renderer button { background: linear-gradient(155deg, rgba(255, 255, 255, 0.16), rgba(12, 14, 22, 0.38)) !important; backdrop-filter: blur(18px) saturate(195%) !important; -webkit-backdrop-filter: blur(18px) saturate(195%) !important; border: 0.5px solid rgba(255, 255, 255, 0.28) !important; box-shadow: inset 1px 1px 0 rgba(255, 255, 255, 0.52), inset -1px -1px 0 rgba(255, 255, 255, 0.18) !important; border-radius: 999px !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            document.addEventListener('DOMContentLoaded', injectCss);

            // Instant State Sync + Single-Shot Autoplay via YouTube API
            function applyQualityOnce(p, vid) {
                var q = window.__ptPrefQuality;
                if (!q || q === 'auto' || window.__ptLastAppliedVid === vid) return;
                window.__ptLastAppliedVid = vid;
                try { if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(q, q); } catch(e) {}
                try { if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(q); } catch(e) {}
            }

            var hookedVideo = null, lastSync = 0;
            function emitState(force) {
                var v = document.querySelector('video');
                if (!v || !window.PlayTubeBridge) return;
                var vid = '';
                try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                var now = Date.now(), playing = !v.paused && !v.ended;
                if (!force && window.__ptLastVid === vid && window.__ptLastPlaying === playing && (now - lastSync <= 420)) return;
                if (vid && window.__ptLastVid !== vid) {
                    window.__ptUserMuted = false;
                    window.__ptUnmutedVid = '';
                    window.__ptAutoStartedVid = '';
                }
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

            function hookVideo(v) {
                if (!v || hookedVideo === v) return;
                hookedVideo = v;
                window.__ptUnmuteOnce(false);
                v.addEventListener('loadstart', function() { window.__ptUnmuteOnce(false); });
                v.addEventListener('loadedmetadata', function() { window.__ptUnmuteOnce(false); emitState(true); });
                v.addEventListener('canplay', function() {
                    window.__ptUnmuteOnce(false);
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    // Auto-start ONCE per video via YouTube API (never fires on 10s seeks!)
                    if (vid && window.__ptAutoStartedVid !== vid && v.paused && !v.ended && !window.__ptExplicitPause && v.currentTime < 1.0) {
                        window.__ptAutoStartedVid = vid;
                        window.__ptSafePlay();
                    }
                });
                v.addEventListener('play', function() { window.__ptUnmuteOnce(false); emitState(true); });
                v.addEventListener('playing', function() {
                    window.__ptLastTimeVal = v.currentTime || 0;
                    window.__ptLastTimeAdvAt = Date.now();
                    window.__ptUnmuteOnce(false);
                    if (window.__ptResyncUi) window.__ptResyncUi(false);
                    emitState(true);
                });
                v.addEventListener('timeupdate', function() {
                    if (!v.paused && !v.ended) {
                        window.__ptLastTimeVal = v.currentTime || 0;
                        window.__ptLastTimeAdvAt = Date.now();
                        if (v.readyState >= 3) document.documentElement.classList.add('pt-actually-playing');
                        emitState(false);
                    }
                });
                v.addEventListener('pause', function() {
                    document.documentElement.classList.remove('pt-actually-playing');
                    emitState(true);
                });
                v.addEventListener('seeked', function() { emitState(true); });
                v.addEventListener('ended', function() {
                    emitState(true);
                    if (!v.loop && window.PlayTubeBridge && PlayTubeBridge.onVideoEnded) {
                        PlayTubeBridge.onVideoEnded();
                    }
                });
            }
            try {
                var moTimer = 0;
                var mo = new MutationObserver(function() {
                    var v = document.querySelector('video');
                    if (v && hookedVideo !== v) hookVideo(v);
                    var now = Date.now();
                    if (now - moTimer > 450) {
                        moTimer = now;
                        ensureVideoAudioBtn();
                    }
                });
                mo.observe(document.documentElement, { childList: true, subtree: true });
            } catch(e) {}

            setInterval(function() {
                injectCss();
                ensureVideoAudioBtn();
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
                    window.__ptTransitionLockUntil = 0;
                    window.__ptExplicitPause = true;
                    if (p && typeof p.pauseVideo === 'function') { try { p.pauseVideo(); } catch(e) { v.pause(); } } else v.pause();
                }

                if (v) {
                    hookVideo(v);
                    if ((window.__ptInBackground || window.__ptInPip) && window.__ptShouldKeepPlaying && !window.__ptExplicitPause && v.paused && !v.ended) {
                        window.__ptSafePlay();
                    }
                    if (window.__ptResyncUi) window.__ptResyncUi(false);
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!(p && p.classList.contains('ad-showing'))) window.__ptUnmuteOnce(false);
                    if (p && vid && !inShorts) applyQualityOnce(p, vid);
                    emitState(false);
                }
            }, 600);
        })();
        """.trimIndent()
    }
}

object VideoSettingsSheet {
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

    fun qualityLabel(code: String): String = qualityNames[code] ?: code.uppercase(Locale.US)

    fun show(
        ctx: Context,
        availableLevels: List<String>,
        currentQuality: String,
        currentSpeed: Float,
        loopEnabled: Boolean,
        captionsEnabled: Boolean = false,
        onSelectQuality: (String) -> Unit,
        onSelectSpeed: (Float) -> Unit,
        onToggleLoop: (Boolean) -> Unit,
        onToggleCaptions: () -> Unit,
        onRunControl: (String) -> Unit,
        onOpenAudioOutput: () -> Unit,
        onOpenAppSettings: () -> Unit,
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(13))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }

        // Title with vector Settings icon
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }
        hdr.addView(ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.settings(dp(16), p.textPrimary))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(7) }
        })
        hdr.addView(TextView(ctx).apply {
            text = "Video Settings"; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        })
        root.addView(hdr)

        fun sectionHeader(icon: Drawable, label: String) = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(4) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(icon)
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(5) }
            })
            addView(TextView(ctx).apply {
                text = label; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            })
        }

        fun chipBg(selected: Boolean): Drawable = if (selected) {
            NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
        } else {
            NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
        }

        fun makeTextChip(label: String, selected: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 11.5f; setTypeface(null, Typeface.BOLD)
            setTextColor(if (selected) p.chipSelText else p.textPrimary)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = chipBg(selected)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener { onClick() }
        }

        fun makeIconChip(icon: Drawable, label: String, selected: Boolean, onClick: () -> Unit) = IconPillButton(ctx, label, onClick).apply {
            setPadding(dp(9), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            update(icon, label, if (selected) p.chipSelText else p.textPrimary, chipBg(selected))
        }

        // Quality Row
        root.addView(sectionHeader(UiIcons.qualityHd(dp(14), p.textSecondary), "Quality"))
        val levels = if (availableLevels.isNotEmpty()) {
            (listOf("auto") + availableLevels.filter { it != "auto" }).distinct()
        } else {
            listOf("auto", "hd1080", "hd720", "large", "medium", "small", "tiny")
        }
        val qScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val qRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val activeQ = currentQuality.ifBlank { "auto" }
        levels.forEach { code ->
            qRow.addView(makeTextChip(qualityLabel(code), code == activeQ) {
                onSelectQuality(code)
                dialog.dismiss()
            })
        }
        qScroll.addView(qRow)
        root.addView(qScroll)

        // Speed Row
        root.addView(sectionHeader(UiIcons.speedGauge(dp(14), p.textSecondary), "Speed"))
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val sScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val sRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        speeds.forEach { sp ->
            val lbl = if (sp == 1.0f) "1x" else "${sp}x"
            sRow.addView(makeTextChip(lbl, abs(sp - currentSpeed) < 0.05f) {
                onSelectSpeed(sp)
                dialog.dismiss()
            })
        }
        sScroll.addView(sRow)
        root.addView(sScroll)

        // Controls Row (every option has a clear icon!)
        root.addView(sectionHeader(UiIcons.equalizer(dp(14), p.textSecondary), "Controls"))
        val actScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val actRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        actRow.addView(makeIconChip(AudioOutputSheet.icon(dp(14), p.textPrimary), "Audio", false) {
            dialog.dismiss(); onOpenAudioOutput()
        })
        val loopFg = if (loopEnabled) p.chipSelText else p.textPrimary
        actRow.addView(makeIconChip(UiIcons.repeat(dp(14), loopFg, true), if (loopEnabled) "Loop ON" else "Loop", loopEnabled) {
            onToggleLoop(!loopEnabled); dialog.dismiss()
        })
        val ccFg = if (captionsEnabled) p.chipSelText else p.textPrimary
        actRow.addView(makeIconChip(UiIcons.captions(dp(14), ccFg), if (captionsEnabled) "Captions ON" else "Captions", captionsEnabled) {
            onToggleCaptions(); dialog.dismiss()
        })
        val tsOn = AppPrefs.isTouchSoundEnabled(ctx)
        val tsFg = if (tsOn) p.chipSelText else p.textPrimary
        val tsIc = if (tsOn) AudioOutputSheet.icon(dp(14), tsFg) else UiIcons.muteSpeaker(dp(14), tsFg)
        actRow.addView(makeIconChip(tsIc, if (tsOn) "Touch Sound" else "Sound Off", tsOn) {
            val next = !AppPrefs.isTouchSoundEnabled(ctx)
            AppPrefs.setTouchSoundEnabled(ctx, next)
            if (next) TouchSoundEngine.play(ctx, TouchSoundEngine.SoundType.TOGGLE_ON, force = true)
            Toast.makeText(ctx, if (next) "Touch Sound ON" else "Touch Sound OFF", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        })
        actRow.addView(makeIconChip(AppIcons.settings(dp(14), p.textPrimary), "App", false) {
            dialog.dismiss(); onOpenAppSettings()
        })
        actScroll.addView(actRow)
        root.addView(actScroll)

        // Player Buttons Row (all with icons!)
        root.addView(sectionHeader(UiIcons.video(dp(14), p.textSecondary), "Player"))
        val extraScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val extraRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        extraRow.addView(makeIconChip(UiIcons.fullscreen(dp(14), p.textPrimary), "Full", false) {
            dialog.dismiss(); onRunControl("fullscreen")
        })
        extraRow.addView(makeIconChip(UiIcons.muteSpeaker(dp(14), p.textPrimary), "Mute", false) {
            dialog.dismiss(); onRunControl("mute")
        })
        extraRow.addView(makeIconChip(UiIcons.skipPrev(dp(14), p.textPrimary), "Prev", false) {
            dialog.dismiss(); onRunControl("prev")
        })
        extraRow.addView(makeIconChip(UiIcons.skipNext(dp(14), p.textPrimary), "Next", false) {
            dialog.dismiss(); onRunControl("next")
        })
        extraScroll.addView(extraRow)
        root.addView(extraScroll)

        val scroll = ScrollView(ctx).apply {
            addView(root)
        }
        dialog.setContentView(scroll)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
    }
}

data class AudioRouteOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String, // "speaker", "bt", "tv", "wired"
    val isActive: Boolean,
    val deviceInfo: android.media.AudioDeviceInfo? = null,
    val mediaRoute: android.media.MediaRouter.RouteInfo? = null
)

object AudioOutputSheet {
    fun icon(sizePx: Int, color: Int): android.graphics.drawable.Drawable =
        object : android.graphics.drawable.Drawable() {
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(c: android.graphics.Canvas) {
                val b = bounds
                val s = minOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
                val ox = b.left + (b.width() - s) / 2f
                val oy = b.top + (b.height() - s) / 2f
                val fp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color; style = android.graphics.Paint.Style.FILL
                }
                val sp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color; style = android.graphics.Paint.Style.STROKE
                    strokeWidth = (s * 0.095f).coerceAtLeast(1.8f); strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val path = android.graphics.Path().apply {
                    moveTo(ox + s * 0.14f, oy + s * 0.38f)
                    lineTo(ox + s * 0.30f, oy + s * 0.38f)
                    lineTo(ox + s * 0.50f, oy + s * 0.20f)
                    lineTo(ox + s * 0.50f, oy + s * 0.80f)
                    lineTo(ox + s * 0.30f, oy + s * 0.62f)
                    lineTo(ox + s * 0.14f, oy + s * 0.62f)
                    close()
                }
                c.drawPath(path, fp)
                c.drawArc(android.graphics.RectF(ox + s * 0.44f, oy + s * 0.30f, ox + s * 0.72f, oy + s * 0.70f), -50f, 100f, false, sp)
                c.drawArc(android.graphics.RectF(ox + s * 0.50f, oy + s * 0.18f, ox + s * 0.88f, oy + s * 0.82f), -50f, 100f, false, sp)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }

    @Volatile private var userSelectedSpeaker: Boolean = false

    @Suppress("DEPRECATION")
    private fun enforceNormalMediaMode(am: android.media.AudioManager) {
        try {
            if (am.mode != android.media.AudioManager.MODE_NORMAL) {
                am.mode = android.media.AudioManager.MODE_NORMAL
            }
        } catch (_: Throwable) {}
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            try { am.clearCommunicationDevice() } catch (_: Throwable) {}
        } else {
            try { am.isSpeakerphoneOn = false } catch (_: Throwable) {}
        }
    }

    @Suppress("DEPRECATION")
    fun collectOutputs(ctx: Context): List<AudioRouteOption> {
        val out = mutableListOf<AudioRouteOption>()
        val seenTitles = HashSet<String>()
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        enforceNormalMediaMode(am)

        // 1. Scan MediaRouter routes (Screen Cast, Smart View, Wireless TV, Miracast, Chromecast & BT)
        try {
            val mr = ctx.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? android.media.MediaRouter
            if (mr != null) {
                val selAudio = mr.getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
                val selVideo = mr.getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
                val count = mr.routeCount
                for (i in 0 until count) {
                    val r = mr.getRouteAt(i) ?: continue
                    val name = r.name?.toString()?.trim().orEmpty()
                    if (name.isBlank()) continue
                    val low = name.lowercase(java.util.Locale.US)
                    val isPhoneDefault = (r == mr.defaultRoute) || low == "phone" || low == "speaker" || low == "this phone"
                    if (isPhoneDefault) continue
                    val isVideoCast = (r.supportedTypes and android.media.MediaRouter.ROUTE_TYPE_LIVE_VIDEO) != 0 ||
                        r.presentationDisplay != null ||
                        low.contains("tv") || low.contains("cast") || low.contains("display") ||
                        low.contains("daiwa") || low.contains("mirror") || low.contains("smart")
                    val isSel = (!userSelectedSpeaker) && (r == selAudio || r == selVideo)
                    val desc = r.description?.toString()?.trim().orEmpty().ifBlank {
                        if (isVideoCast) "TV / Screen Cast" else "Wireless Audio"
                    }
                    if (seenTitles.add(low)) {
                        out.add(
                            AudioRouteOption(
                                id = "mr_$i",
                                title = name,
                                subtitle = desc,
                                kind = if (isVideoCast) "tv" else "bt",
                                isActive = isSel,
                                mediaRoute = r
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {}

        // 2. Scan physical/Bluetooth/USB/HDMI outputs (skip earpiece/telephony completely!)
        var speakerDevice: android.media.AudioDeviceInfo? = null
        val extDevices = mutableListOf<AudioRouteOption>()
        try {
            val devices = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            for (d in devices) {
                val type = d.type
                if (type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    speakerDevice = d
                    continue
                }
                val prodName = d.productName?.toString()?.trim().orEmpty()
                val (label, sub, kind) = when {
                    type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                            (type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER)) ->
                        Triple(prodName.ifBlank { "Bluetooth Audio" }, "Bluetooth Media", "bt")

                    type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
                        Triple(prodName.ifBlank { "Wired Headphones" }, "3.5mm Media Audio", "wired")

                    type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                        (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET) ->
                        Triple(prodName.ifBlank { "USB Audio" }, "USB Media Output", "wired")

                    type == android.media.AudioDeviceInfo.TYPE_HDMI ||
                        type == android.media.AudioDeviceInfo.TYPE_HDMI_ARC ||
                        type == android.media.AudioDeviceInfo.TYPE_REMOTE_SUBMIX ||
                        (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && type == android.media.AudioDeviceInfo.TYPE_HDMI_EARC) ->
                        Triple(prodName.ifBlank { "Connected TV / Cast" }, "TV / Screen Cast Output", "tv")

                    else -> continue
                }
                val key = label.lowercase(java.util.Locale.US)
                if (seenTitles.add(key)) {
                    val activeNow = (!userSelectedSpeaker) && out.none { it.isActive } && extDevices.isEmpty()
                    extDevices.add(AudioRouteOption("am_${d.id}", label, sub, kind, activeNow, deviceInfo = d))
                }
            }
        } catch (_: Throwable) {}

        out.addAll(extDevices)

        // 3. Always include Phone Speaker cleanly in standard stereo Media mode
        val anyExtActive = out.any { it.isActive }
        out.add(
            0,
            AudioRouteOption(
                id = "phone_speaker",
                title = "Phone Speaker",
                subtitle = "Media Stereo Speaker",
                kind = "speaker",
                isActive = userSelectedSpeaker || !anyExtActive,
                deviceInfo = speakerDevice
            )
        )
        return out
    }

    @Suppress("DEPRECATION")
    fun selectOutput(ctx: Context, opt: AudioRouteOption): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        return try {
            // CRITICAL: ALWAYS keep MODE_NORMAL & clear communication device so Android NEVER enters Call Mode / Earpiece / Call Volume!
            enforceNormalMediaMode(am)
            NeumorphStyle.unwrapActivity(ctx)?.let { act ->
                act.volumeControlStream = android.media.AudioManager.STREAM_MUSIC
            }

            if (opt.mediaRoute != null) {
                userSelectedSpeaker = false
                LocalAudioPlayer.setPreferredOutputDevice(null)
                val mr = ctx.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? android.media.MediaRouter
                val types = opt.mediaRoute.supportedTypes and
                    (android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO or android.media.MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
                mr?.selectRoute(if (types != 0) types else android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO, opt.mediaRoute)
                true
            } else if (opt.kind == "speaker") {
                userSelectedSpeaker = true
                try {
                    val mr = ctx.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? android.media.MediaRouter
                    mr?.defaultRoute?.let { mr.selectRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO, it) }
                } catch (_: Throwable) {}
                val spk = opt.deviceInfo ?: am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                LocalAudioPlayer.setPreferredOutputDevice(spk)
                // If an external Bluetooth/Wired device is connected, offer system Media Output switcher safely without entering Call Mode
                val hasExternal = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                            (it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER))
                }
                if (hasExternal && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    try {
                        ctx.startActivity(
                            Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
                                putExtra("package_name", ctx.packageName)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    } catch (_: Throwable) {}
                }
                true
            } else {
                userSelectedSpeaker = false
                LocalAudioPlayer.setPreferredOutputDevice(opt.deviceInfo)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    fun resetToDefault(ctx: Context) {
        try {
            userSelectedSpeaker = false
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            LocalAudioPlayer.setPreferredOutputDevice(null)
            enforceNormalMediaMode(am)
        } catch (_: Throwable) {}
    }

    fun show(ctx: Context, onDismiss: () -> Unit = {}) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(15), dp(14), dp(15), dp(16))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        }
        val hdrRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(icon(dp(18), p.textPrimary))
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) }
            })
            addView(TextView(ctx).apply {
                text = "Media Output"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = "Live Devices"; textSize = 10.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
            })
        }
        root.addView(hdrRow)

        val listCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
        }

        fun rebuild() {
            listCol.removeAllViews()
            val outputs = collectOutputs(ctx)
            outputs.forEach { opt ->
                val active = opt.isActive
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = if (active) {
                        NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
                    } else {
                        NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        selectOutput(ctx, opt)
                        Toast.makeText(ctx, "Audio output: ${opt.title}", Toast.LENGTH_SHORT).show()
                        rebuild()
                    }
                }
                val fg = if (active) p.chipSelText else p.textPrimary
                val subFg = if (active) p.chipSelText else p.textSecondary
                val devIcon = when (opt.kind) {
                    "tv" -> UiIcons.tvCast(dp(18), fg)
                    "bt" -> UiIcons.bluetooth(dp(18), fg)
                    else -> icon(dp(18), fg)
                }
                row.addView(ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(devIcon)
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
                })
                val txtCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(ctx).apply {
                        text = opt.title; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(fg)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(ctx).apply {
                        text = opt.subtitle; textSize = 10.5f; setTextColor(subFg)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                row.addView(txtCol)
                if (active) {
                    row.addView(ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER
                        setImageDrawable(UiIcons.check(dp(17), fg))
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                    })
                }
                listCol.addView(row)
            }
        }
        rebuild()
        root.addView(listCol)

        val castBtn = IconPillButton(ctx, "Cast / Smart View") {
            try {
                ctx.startActivity(Intent(android.provider.Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                dialog.dismiss()
            } catch (_: Exception) {
                Toast.makeText(ctx, "Connect TV from Quick Panel Smart View", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            gravity = Gravity.CENTER
            PremiumGlass.apply3d(this, 4f, p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            update(
                UiIcons.tvCast(dp(16), p.textPrimary),
                "Cast to TV / Wireless Display",
                p.textPrimary,
                PremiumGlass.squircle(p.iconTop, p.iconBot, p.iconStroke, dp(14).toFloat(), dp(1), p.isDark)
            )
        }
        root.addView(castBtn)

        val scroll = ScrollView(ctx).apply {
            clipChildren = false; clipToPadding = false
            addView(root)
        }
        dialog.setContentView(scroll)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
    }
}
