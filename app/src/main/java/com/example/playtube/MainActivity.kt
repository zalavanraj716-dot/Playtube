package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlin.math.abs

class PlayerHostLayout(ctx: Context) : FrameLayout(ctx) {
    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int
    ) {
        val lp = child.layoutParams
        if (lp.width > 0 && lp.height > 0) {
            child.measure(
                MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
            )
        } else {
            super.measureChildWithMargins(child, parentWidthMeasureSpec, widthUsed, parentHeightMeasureSpec, heightUsed)
        }
    }
}

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var nativeShell: FrameLayout
    private lateinit var browseHeaderBox: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var topTitle: TextView
    private lateinit var btnSearch: ImageView
    private lateinit var btnSettings: ImageView
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var chipsRow: LinearLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var feedRecycler: RecyclerView
    private lateinit var videoAdapter: VideoFeedAdapter
    private lateinit var statusLabel: TextView
    private lateinit var bottomPill: LinearLayout
    private lateinit var navHomeIcon: ImageView
    private lateinit var navHomeLabel: TextView
    private lateinit var navShortsIcon: ImageView
    private lateinit var navShortsLabel: TextView

    private lateinit var searchOverlay: LinearLayout
    private lateinit var searchTopBar: LinearLayout
    private lateinit var btnSearchBack: ImageView
    private lateinit var searchInput: EditText
    private lateinit var searchClearX: ImageView
    private lateinit var btnSearchGo: ImageView
    private lateinit var searchRecycler: RecyclerView
    private lateinit var searchAdapter: SearchSuggestionAdapter

    private lateinit var playerContainer: PlayerHostLayout
    private lateinit var playerWebView: WebView
    private lateinit var watchDetailsPanel: LinearLayout
    private lateinit var watchMetaCard: LinearLayout
    private lateinit var watchAvatarBox: FrameLayout
    private lateinit var watchAvatarLetter: TextView
    private lateinit var watchAvatarImg: ImageView
    private lateinit var watchTitleView: TextView
    private lateinit var watchChannelView: TextView
    private lateinit var watchDescView: TextView
    private lateinit var btnWatchSettings: ImageView
    private lateinit var btnWatchMinimize: ImageView
    private lateinit var btnWatchShare: ImageView
    private lateinit var watchUpNextLabel: TextView
    private lateinit var watchRelatedRecycler: RecyclerView
    private lateinit var watchRelatedAdapter: VideoFeedAdapter
    private lateinit var popupOverlay: FrameLayout
    private lateinit var btnPopupPlayPause: ImageView
    private lateinit var popupProgressFill: View
    private lateinit var popupDockTab: TextView
    private lateinit var fullscreenContainer: FrameLayout

    private var isNativeFullscreen = false
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fsGestures: FullscreenGestureController? = null
    private var orientationListener: OrientationEventListener? = null
    private var lastFsToggleMs = 0L
    private var fsEnteredByManual = false
    private var sawPhysicalLandInManualFs = false
    private var browseBarsVisible = true

    private var currentWatchVid = ""
    private var expectedWatchVid = ""
    private var videoSwitchUntilMs = 0L
    private var currentWatchTitle = ""
    private var relatedReqId = 0
    private val playQueue = mutableListOf<VideoItem>()
    private var btnWatchQueue: TextView? = null

    private var isPlayerVisible = false
    private var isPopupMode = false
    private var isPopupDocked = false
    private var popupDockedLeft = false
    private var isInPipMode = false
    private var wasPlayingBeforeStop = false
    private var activeTab = "home"
    private var activeChip = "All"
    private var currentSearchQuery = ""
    private var nextContinuation: String? = null
    private var nextEndpoint = "browse"
    private var isLoadingMore = false
    private var feedRequestId = 0

    private val chipList = listOf("All", "Music", "Mixes", "Gujarati", "Trending", "Live", "Gaming", "News")
    private val chipViews = LinkedHashMap<String, TextView>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var suggestRunnable: Runnable? = null

    private fun dp(v: Int): Int = AppTheme.dp(this, v)
    private fun inAnyFullscreen(): Boolean = isNativeFullscreen || customFullscreenView != null
    private fun isLandscapeNow(): Boolean = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun isSystemAutoRotateEnabled(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    } catch (_: Exception) { true }

    private fun portraitVideoHeight(): Int {
        val w = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val h = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val maxH = (h * 0.62f).toInt().coerceAtLeast(1)
        return ((w * 9) / 16).coerceIn(1, maxH)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        rootContainer = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        buildNativeBrowseUi()
        buildPlayerUi()
        buildNativeSearchOverlay()
        setupBackNavigation()
        setupOrientationSensor()
        setContentView(rootContainer)

        rootContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!isInPipMode && isPlayerVisible) {
                if (!isPopupMode && !inAnyFullscreen() && !isLandscapeNow() &&
                    !playerWebView.url.orEmpty().contains("/shorts/")
                ) {
                    val targetTop = portraitVideoHeight()
                    val lp = watchDetailsPanel.layoutParams as? FrameLayout.LayoutParams
                    if (lp != null && lp.topMargin != targetTop) {
                        lp.topMargin = targetTop
                        watchDetailsPanel.layoutParams = lp
                    }
                } else if (isPopupMode && !isPopupDocked) {
                    clampPopupWithinBounds()
                }
                updatePipParams()
            }
        }

        PlayBridge.commandListener = { cmd, argMs -> runOnUiThread { executeMediaCommand(cmd, argMs) } }
        PlayBridge.pipUpdater = { runOnUiThread { updatePipParams() } }
        fsGestures = FullscreenGestureController(
            this,
            onPinchStart = { playerWebView.evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null) },
            onZoomChanged = { zoomed -> applyFullscreenZoom(zoomed) }
        )

        AppPrefs.purgeAllHistory(this)
        applyTheme()
        updateBrowseLayoutForOrientation(isLandscapeNow(), animate = false)
        loadChip("All")
        if (YoutubeLinkHelper.extractTarget(intent) == null) {
            playerWebView.postDelayed({
                if (!isPlayerVisible) playerWebView.loadUrl("https://m.youtube.com/generate_204")
            }, 300L)
        }
        handleIncomingIntent(intent)
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val inShorts = ::playerWebView.isInitialized && playerWebView.url.orEmpty().contains("/shorts/")
        val canAutoPip = isPlayerVisible && PlayBridge.isPlaying && !inShorts
        try {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .setAutoEnterEnabled(canAutoPip)
                .setSeamlessResizeEnabled(true)
            val rootW = rootContainer.width
            val rootH = rootContainer.height
            if (canAutoPip && rootW > 0 && rootH > 0) {
                val rect = when {
                    isPopupMode && !isPopupDocked -> {
                        val l = playerContainer.x.toInt().coerceIn(0, rootW)
                        val t = playerContainer.y.toInt().coerceIn(0, rootH)
                        val r = (l + playerContainer.width).coerceAtMost(rootW)
                        val b = (t + playerContainer.height).coerceAtMost(rootH)
                        if (r > l && b > t) Rect(l, t, r, b) else null
                    }
                    inAnyFullscreen() || isLandscapeNow() -> Rect(0, 0, rootW, rootH)
                    else -> Rect(0, 0, rootW, portraitVideoHeight())
                }
                if (rect != null) builder.setSourceRectHint(rect)
            }
            setPictureInPictureParams(builder.build())
        } catch (_: Exception) {}
    }

    private fun setupOrientationSensor() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(angle: Int) {
                if (angle == ORIENTATION_UNKNOWN || isInPipMode) return
                if (!isSystemAutoRotateEnabled()) return
                val isPhysLand = (angle in 65..115) || (angle in 245..295)
                val isPhysPort = (angle <= 25) || (angle >= 335)

                if (isNativeFullscreen && fsEnteredByManual) {
                    if (isPhysLand && !sawPhysicalLandInManualFs) {
                        sawPhysicalLandInManualFs = true
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
                    } else if (sawPhysicalLandInManualFs && isPhysPort &&
                        SystemClock.uptimeMillis() - lastFsToggleMs > 700L
                    ) {
                        fsEnteredByManual = false
                        sawPhysicalLandInManualFs = false
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        orientationListener?.enable()
        isInPipMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) isInPictureInPictureMode else false
        reconcileUiState()
    }

    private fun reconcileUiState() {
        if (isInPipMode) return
        nativeShell.visibility = View.VISIBLE
        playerContainer.clipToOutline = true
        applyTheme()
        updateBrowseLayoutForOrientation(isLandscapeNow(), animate = false)

        if (!isPlayerVisible) {
            popupDockTab.visibility = View.GONE
            applyFullscreenCutout(false)
            updatePipParams()
            return
        }

        playerWebView.onResume()
        playerWebView.resumeTimers()

        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        val isLand = isLandscapeNow()

        if (isPopupMode) {
            isNativeFullscreen = false
            applyFullscreenCutout(false)
            updateWatchPanelLayout(true)
            playerWebView.evaluateJavascript(
                "(function(){window.__ptInPip=false;document.documentElement.classList.remove('pt-pip-mode','pt-native-fs','pt-zoom-fill');document.documentElement.classList.add('pt-popup-mode');})();",
                null
            )
            rootContainer.post {
                if (isPlayerVisible && isPopupMode && !isInPipMode) {
                    syncPopupGeometry(animate = false)
                }
            }
        } else {
            popupDockTab.visibility = View.GONE
            isPopupDocked = false
            popupOverlay.visibility = View.GONE
            playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
            playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            playerContainer.animate().cancel()
            playerContainer.x = 0f; playerContainer.y = 0f
            playerContainer.translationX = 0f; playerContainer.translationY = 0f
            playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 1f
            playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            playerContainer.invalidateOutline()

            if (!inShorts && isLand) {
                isNativeFullscreen = true
                updateWatchPanelLayout(true)
                applyFullscreenCutout(true)
                playerWebView.evaluateJavascript(
                    "(function(){window.__ptInPip=false;window.__ptFs=true;document.documentElement.classList.remove('pt-pip-mode','pt-popup-mode');document.documentElement.classList.add('pt-native-fs');window.dispatchEvent(new Event('resize'));})();",
                    null
                )
            } else {
                isNativeFullscreen = false
                updateWatchPanelLayout(inShorts)
                applyFullscreenCutout(false)
                playerWebView.evaluateJavascript(
                    "(function(){window.__ptInPip=false;window.__ptFs=false;document.documentElement.classList.remove('pt-pip-mode','pt-popup-mode','pt-native-fs','pt-zoom-fill');window.scrollTo(0,0);window.dispatchEvent(new Event('resize'));})();",
                    null
                )
            }
        }

        updatePipParams()
        if (wasPlayingBeforeStop) {
            wasPlayingBeforeStop = false
            playerWebView.postDelayed({
                if (isPlayerVisible && !isInPipMode) {
                    playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                }
            }, 180L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val target = YoutubeLinkHelper.extractTarget(intent) ?: return
        if (target.startsWith("SEARCH:")) {
            val q = target.removePrefix("SEARCH:").trim()
            if (q.isNotEmpty()) submitSearch(q)
        } else {
            openVideoInPlayer(target)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (inAnyFullscreen() && fsGestures?.onTouchEvent(ev) { super.dispatchTouchEvent(it) } == true) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun applyFullscreenZoom(zoomed: Boolean) {
        val flag = if (zoomed) "true" else "false"
        playerWebView.evaluateJavascript(
            "(function(){document.documentElement.classList.toggle('pt-zoom-fill',$flag);window.dispatchEvent(new Event('resize'));})();",
            null
        )
    }

    private fun openAppSettingsSheet() {
        PlayTubeSettingsSheet.show(
            this,
            onThemeChanged = { applyTheme() },
            onSettingsChanged = {
                val q = AppPrefs.getQuality(this)
                val ms = AppPrefs.getSleepMinutes(this) * 60_000L
                playerWebView.evaluateJavascript("window.__ptPrefQuality='$q';window.__ptSleepMs=$ms;window.__ptSleepStart=Date.now();window.__ptLastAppliedVid='';", null)
                PlayBridge.timerResetter?.invoke()
            },
            onOpenVideo = { url -> openVideoInPlayer(url) }
        )
    }

    private fun setBrowseBarsVisible(show: Boolean, animate: Boolean) {
        if (browseBarsVisible == show && animate) return
        browseBarsVisible = show
        val headerH = (if (browseHeaderBox.height > 0) browseHeaderBox.height else dp(112)).toFloat()
        browseHeaderBox.animate().cancel()
        bottomPill.animate().cancel()
        if (show) {
            browseHeaderBox.visibility = View.VISIBLE
            bottomPill.visibility = View.VISIBLE
            if (animate) {
                browseHeaderBox.animate().translationY(0f).alpha(1f).setDuration(240L).setInterpolator(DecelerateInterpolator(1.8f)).start()
                bottomPill.animate().translationY(0f).alpha(1f).setDuration(240L).setInterpolator(DecelerateInterpolator(1.8f)).start()
            } else {
                browseHeaderBox.translationY = 0f; browseHeaderBox.alpha = 1f
                bottomPill.translationY = 0f; bottomPill.alpha = 1f
            }
        } else {
            if (animate) {
                browseHeaderBox.animate().translationY(-headerH).alpha(0f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.6f)).withEndAction {
                    if (!browseBarsVisible) browseHeaderBox.visibility = View.INVISIBLE
                }.start()
                bottomPill.animate().translationY(dp(86).toFloat()).alpha(0f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.6f)).withEndAction {
                    if (!browseBarsVisible) bottomPill.visibility = View.INVISIBLE
                }.start()
            } else {
                browseHeaderBox.translationY = -headerH; browseHeaderBox.alpha = 0f; browseHeaderBox.visibility = View.INVISIBLE
                bottomPill.translationY = dp(86).toFloat(); bottomPill.alpha = 0f; bottomPill.visibility = View.INVISIBLE
            }
        }
    }

    private fun updateBrowseLayoutForOrientation(isLand: Boolean, animate: Boolean) {
        val prevPos = (feedRecycler.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
        val curLm = feedRecycler.layoutManager
        if (isLand) {
            if (curLm !is GridLayoutManager || curLm.spanCount != 2) {
                feedRecycler.layoutManager = GridLayoutManager(this, 2)
                if (prevPos > 0) feedRecycler.scrollToPosition(prevPos)
            }
            feedRecycler.setPadding(dp(6), dp(6), dp(6), dp(18))
            swipeRefresh.setProgressViewOffset(false, dp(8), dp(60))
            setBrowseBarsVisible(false, animate)
        } else {
            if (curLm == null || curLm is GridLayoutManager) {
                feedRecycler.layoutManager = LinearLayoutManager(this)
                if (prevPos > 0) feedRecycler.scrollToPosition(prevPos)
            }
            val applyPortPad = {
                val h = if (browseHeaderBox.height > 0) browseHeaderBox.height else dp(108)
                feedRecycler.setPadding(0, h, 0, dp(74))
                swipeRefresh.setProgressViewOffset(false, h, h + dp(52))
            }
            applyPortPad()
            browseHeaderBox.post { if (!isLandscapeNow()) applyPortPad() }
            setBrowseBarsVisible(true, animate)
        }
    }

    private fun buildNativeBrowseUi() {
        nativeShell = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setColorSchemeColors(Color.RED, Color.parseColor("#6366F1"))
        }

        val feedBox = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        videoAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        feedRecycler = RecyclerView(this).apply {
            layoutManager = if (isLandscapeNow()) GridLayoutManager(this@MainActivity, 2) else LinearLayoutManager(this@MainActivity)
            adapter = videoAdapter
            clipToPadding = false
            setPadding(0, dp(108), 0, dp(74))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        statusLabel = TextView(this).apply {
            text = "Loading..."; textSize = 14f; gravity = Gravity.CENTER; visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        feedBox.addView(feedRecycler); feedBox.addView(statusLabel)
        swipeRefresh.addView(feedBox)
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> feedRecycler.canScrollVertically(-1) }

        feedRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (isLandscapeNow()) {
                    if (dy > dp(4)) setBrowseBarsVisible(false, animate = true)
                    else if (dy < -dp(4)) setBrowseBarsVisible(true, animate = true)
                }
                if (dy <= 0 || isLoadingMore || nextContinuation.isNullOrBlank()) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                if (lm.itemCount > 0 && lm.findLastVisibleItemPosition() >= lm.itemCount - 5) loadMoreVideos()
            }
        })

        var feedDownY = 0f
        var feedLastY = 0f
        feedRecycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (isLandscapeNow()) {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { feedDownY = e.rawY; feedLastY = e.rawY }
                        MotionEvent.ACTION_MOVE -> {
                            val stepDy = e.rawY - feedLastY
                            val totalDy = e.rawY - feedDownY
                            if (stepDy > dp(12) || totalDy > dp(26)) {
                                setBrowseBarsVisible(true, animate = true)
                                feedDownY = e.rawY
                            } else if (stepDy < -dp(12) || totalDy < -dp(26)) {
                                setBrowseBarsVisible(false, animate = true)
                                feedDownY = e.rawY
                            }
                            feedLastY = e.rawY
                        }
                    }
                }
                return false
            }
        })

        swipeRefresh.setOnRefreshListener {
            if (currentSearchQuery.isNotBlank()) runNativeSearch(currentSearchQuery)
            else loadChip(activeChip)
        }
        nativeShell.addView(swipeRefresh)

        browseHeaderBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(10).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(6).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
                setMargins(dp(10), dp(6), dp(10), dp(4))
            }
        }

        val logoImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.logo(dp(30)))
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(28)).apply { marginEnd = dp(8) }
        }

        topTitle = TextView(this).apply {
            text = "PlayTube"; textSize = 19f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { openSearchOverlay() }
        }

        btnSearch = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this)
            setOnClickListener { openSearchOverlay() }
        }

        btnSettings = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { openAppSettingsSheet() }
        }

        topBar.addView(logoImg); topBar.addView(topTitle); topBar.addView(btnSearch); topBar.addView(btnSettings)
        topBar.setOnClickListener { openSearchOverlay() }
        logoImg.setOnClickListener { openSearchOverlay() }
        browseHeaderBox.addView(topBar)

        chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(10), dp(2), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipList.forEach { name ->
            val tv = TextView(this).apply {
                text = name; textSize = 13f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                AppTheme.attachBounce(this)
                setOnClickListener { currentSearchQuery = ""; loadChip(name) }
            }
            chipViews[name] = tv
            chipsRow.addView(tv)
        }
        chipScroll.addView(chipsRow)
        browseHeaderBox.addView(chipScroll)
        nativeShell.addView(browseHeaderBox)

        bottomPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            elevation = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(220), dp(52), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(6)
            }
        }

        fun makeNavTab(label: String, onClick: () -> Unit): Triple<LinearLayout, ImageView, TextView> {
            val iconView = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(23), dp(23))
            }
            val textView = TextView(this).apply {
                text = label; textSize = 11f; gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                addView(iconView); addView(textView)
                AppTheme.attachBounce(this)
                setOnClickListener { onClick() }
            }
            return Triple(col, iconView, textView)
        }

        val (homeTab, hIcon, hLbl) = makeNavTab("Home") {
            closeSearchOverlay()
            updateNavTabs("home")
            if (isPlayerVisible && !isPopupMode) {
                if (playerWebView.url.orEmpty().contains("/shorts/")) closePlayer()
                else enterInAppPopup()
            }
            if (currentSearchQuery.isNotBlank()) { currentSearchQuery = ""; loadChip("All") }
            else feedRecycler.smoothScrollToPosition(0)
        }
        navHomeIcon = hIcon; navHomeLabel = hLbl

        val (shortsTab, sIcon, sLbl) = makeNavTab("Shorts") {
            closeSearchOverlay()
            updateNavTabs("shorts")
            openVideoInPlayer("https://m.youtube.com/shorts/")
        }
        navShortsIcon = sIcon; navShortsLabel = sLbl

        bottomPill.addView(homeTab); bottomPill.addView(shortsTab)
        nativeShell.addView(bottomPill)
        rootContainer.addView(nativeShell)
    }

    private fun applyTheme() {
        val p = AppTheme.of(this)
        if (!inAnyFullscreen() && !isInPipMode) {
            window.statusBarColor = p.bg
            window.navigationBarColor = p.bg
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !p.isDark
                isAppearanceLightNavigationBars = !p.isDark
            }
        }
        rootContainer.setBackgroundColor(if (isInPipMode) Color.BLACK else p.bg)
        browseHeaderBox.setBackgroundColor(if (isLandscapeNow()) Color.TRANSPARENT else p.bg)
        topBar.background = AppTheme.glassRect(p.barTop, p.barBot, p.barStroke, dp(22).toFloat(), dp(1))
        topTitle.setTextColor(p.textPrimary)
        btnSearch.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnSearch.setImageDrawable(AppIcons.search(dp(19), p.textPrimary))
        btnSettings.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnSettings.setImageDrawable(AppIcons.settings(dp(19), p.textPrimary))
        chipScroll.setBackgroundColor(Color.TRANSPARENT)
        swipeRefresh.setProgressBackgroundColorSchemeColor(if (p.isDark) Color.parseColor("#20202C") else Color.WHITE)
        statusLabel.setTextColor(p.textSecondary)
        bottomPill.background = AppTheme.glassRect(p.barTop, p.barBot, p.barStroke, dp(26).toFloat(), dp(1))

        searchOverlay.setBackgroundColor(p.bg)
        searchTopBar.background = AppTheme.glassRect(p.barTop, p.barBot, p.barStroke, dp(20).toFloat(), dp(1))
        btnSearchBack.setImageDrawable(AppIcons.back(dp(21), p.textPrimary))
        searchInput.setTextColor(p.textPrimary)
        searchInput.setHintTextColor(p.textMuted)
        searchInput.background = AppTheme.glassRect(p.inputBg, p.inputBg, p.chipStroke, dp(18).toFloat(), dp(1))
        searchClearX.setImageDrawable(AppIcons.close(dp(17), p.textSecondary))
        btnSearchGo.setImageDrawable(AppIcons.search(dp(19), p.textPrimary))

        watchDetailsPanel.setBackgroundColor(p.bg)
        watchMetaCard.background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(18).toFloat(), dp(1))
        watchAvatarBox.setBackgroundColor(p.avatarBg)
        watchAvatarLetter.setTextColor(p.textPrimary)
        watchTitleView.setTextColor(p.textPrimary)
        watchChannelView.setTextColor(p.textSecondary)
        watchDescView.setTextColor(p.textSecondary)
        watchUpNextLabel.setTextColor(p.textSecondary)
        btnWatchQueue?.let { q -> q.setTextColor(p.textPrimary); q.background = AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(12).toFloat(), dp(1)) }
        btnWatchSettings.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchSettings.setImageDrawable(AppIcons.settings(dp(17), p.textPrimary))
        btnWatchMinimize.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchMinimize.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        btnWatchShare.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchShare.setImageDrawable(AppIcons.share(dp(17), p.textPrimary))

        videoAdapter.setDark(p.isDark)
        searchAdapter.setDark(p.isDark)
        watchRelatedAdapter.setDark(p.isDark)
        updateChipStyles(animate = false)
        updateNavTabs(activeTab, animate = false)
    }

    private fun updateNavTabs(tab: String, animate: Boolean = true) {
        activeTab = tab
        val p = AppTheme.of(this)
        val homeActive = (tab == "home")
        val shortsActive = (tab == "shorts")
        navHomeIcon.setImageDrawable(AppIcons.home(dp(22), homeActive, if (homeActive) p.textPrimary else p.textMuted))
        navHomeLabel.setTextColor(if (homeActive) p.textPrimary else p.textMuted)
        navHomeLabel.setTypeface(null, if (homeActive) Typeface.BOLD else Typeface.NORMAL)

        navShortsIcon.setImageDrawable(AppIcons.shorts(dp(22), shortsActive, if (shortsActive) p.textPrimary else p.textMuted))
        navShortsLabel.setTextColor(if (shortsActive) p.textPrimary else p.textMuted)
        navShortsLabel.setTypeface(null, if (shortsActive) Typeface.BOLD else Typeface.NORMAL)

        if (animate) {
            val popIcon = if (homeActive) navHomeIcon else navShortsIcon
            popIcon.animate().cancel()
            popIcon.scaleX = 0.78f; popIcon.scaleY = 0.78f
            popIcon.animate().scaleX(1f).scaleY(1f).setDuration(240L).setInterpolator(OvershootInterpolator(2.0f)).start()
        }
    }

    private fun buildNativeSearchOverlay() {
        searchOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            isClickable = true; isFocusable = true; elevation = dp(20).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        searchTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; elevation = dp(6).toFloat()
            setPadding(dp(8), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { setMargins(dp(10), dp(6), dp(10), dp(4)) }
        }
        btnSearchBack = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this)
            setOnClickListener { closeSearchOverlay() }
        }
        searchInput = EditText(this).apply {
            hint = "Search YouTube"; textSize = 15f; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(4); marginEnd = dp(6) }
            setOnEditorActionListener { _, actionId, ev ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                    submitSearch(text.toString()); true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val q = s?.toString().orEmpty()
                    searchClearX.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE
                    refreshSearchList(q)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        searchClearX = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER; visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            AppTheme.attachBounce(this); setOnClickListener { searchInput.setText("") }
        }
        btnSearchGo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener { submitSearch(searchInput.text.toString()) }
        }
        searchTopBar.addView(btnSearchBack); searchTopBar.addView(searchInput)
        searchTopBar.addView(searchClearX); searchTopBar.addView(btnSearchGo)
        searchOverlay.addView(searchTopBar)

        searchAdapter = SearchSuggestionAdapter(
            onSelect = { submitSearch(it) },
            onFill = { searchInput.setText(it); searchInput.setSelection(it.length) }
        )
        searchRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity); adapter = searchAdapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        searchOverlay.addView(searchRecycler)
        rootContainer.addView(searchOverlay)
    }

    private fun openSearchOverlay() {
        searchOverlay.animate().cancel()
        searchOverlay.alpha = 0f; searchOverlay.translationY = dp(42).toFloat(); searchOverlay.scaleX = 0.94f; searchOverlay.scaleY = 0.94f
        searchOverlay.visibility = View.VISIBLE; searchOverlay.bringToFront()
        searchOverlay.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(250L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        searchInput.setText(currentSearchQuery); searchInput.setSelection(searchInput.text.length)
        refreshSearchList(searchInput.text.toString())
        searchInput.post {
            searchInput.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeSearchOverlay() {
        if (searchOverlay.visibility != View.VISIBLE) return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchOverlay.animate().cancel()
        searchOverlay.animate().alpha(0f).translationY(dp(34).toFloat()).scaleX(0.95f).scaleY(0.95f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.6f)).withEndAction {
            searchOverlay.visibility = View.GONE; searchOverlay.alpha = 1f; searchOverlay.translationY = 0f; searchOverlay.scaleX = 1f; searchOverlay.scaleY = 1f
        }.start()
    }

    private fun refreshSearchList(query: String) {
        val q = query.trim()
        suggestRunnable?.let { mainHandler.removeCallbacks(it) }
        if (q.isEmpty()) {
            searchAdapter.submit(emptyList())
            return
        }
        val r = Runnable {
            NativeYouTubeApi.fetchSuggestions(q) { sugg ->
                if (searchInput.text.toString().trim() != q) return@fetchSuggestions
                searchAdapter.submit(sugg.map { SearchRow(it, false) })
            }
        }
        suggestRunnable = r
        mainHandler.postDelayed(r, 140L)
    }

    private fun submitSearch(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        currentSearchQuery = q
        closeSearchOverlay()
        runNativeSearch(q)
    }

    private fun updateChipStyles(animate: Boolean = true) {
        val p = AppTheme.of(this)
        chipViews.forEach { (name, tv) ->
            val selected = (currentSearchQuery.isBlank() && name == activeChip)
            tv.setTextColor(if (selected) p.chipSelText else p.textPrimary)
            tv.background = if (selected) {
                GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            } else {
                AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1))
            }
            if (animate && selected) {
                tv.animate().cancel()
                tv.scaleX = 0.88f; tv.scaleY = 0.88f
                tv.animate().scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(OvershootInterpolator(1.7f)).start()
            }
        }
    }

    private fun loadMoreVideos() {
        val token = nextContinuation ?: return
        if (isLoadingMore) return
        isLoadingMore = true
        val reqId = feedRequestId
        NativeYouTubeApi.fetchNextPage(nextEndpoint, token) { page ->
            if (reqId == feedRequestId) {
                isLoadingMore = false; nextContinuation = page.continuation
                if (page.items.isNotEmpty()) videoAdapter.append(page.items)
            }
        }
    }

    private fun loadChip(name: String) {
        activeChip = name; topTitle.text = "PlayTube"; updateChipStyles(animate = true)
        swipeRefresh.isRefreshing = true; statusLabel.visibility = View.GONE
        nextContinuation = null; isLoadingMore = false
        val reqId = ++feedRequestId
        val onDone: (FeedPage) -> Unit = { page ->
            if (reqId == feedRequestId) {
                swipeRefresh.isRefreshing = false; nextContinuation = page.continuation; nextEndpoint = page.endpoint
                videoAdapter.submit(page.items); feedRecycler.scrollToPosition(0)
                statusLabel.text = if (page.items.isEmpty()) "No videos loaded. Pull to refresh." else ""
                statusLabel.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
        if (name == "All") NativeYouTubeApi.fetchHome(this, onDone) else NativeYouTubeApi.search(name, onDone)
    }

    private fun runNativeSearch(query: String) {
        topTitle.text = query; updateChipStyles(animate = false)
        swipeRefresh.isRefreshing = true; statusLabel.visibility = View.GONE
        nextContinuation = null; isLoadingMore = false
        val reqId = ++feedRequestId
        NativeYouTubeApi.search(query) { page ->
            if (reqId == feedRequestId) {
                swipeRefresh.isRefreshing = false; nextContinuation = page.continuation; nextEndpoint = page.endpoint
                videoAdapter.submit(page.items); feedRecycler.scrollToPosition(0)
                statusLabel.text = if (page.items.isEmpty()) "No results found." else ""
                statusLabel.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun loadWatchRelated(videoId: String, titleHint: String) {
        if (videoId.length != 11) return
        val rid = ++relatedReqId
        NativeYouTubeApi.fetchRelated(videoId, titleHint) { page ->
            if (rid == relatedReqId && isPlayerVisible) {
                watchRelatedAdapter.submit(page.items)
                watchRelatedRecycler.scrollToPosition(0)
            }
        }
    }

    private fun popupBounds(popW: Int, popH: Int): FloatArray {
        val rootW = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val rootH = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val minX = dp(8).toFloat()
        val maxX = (rootW - popW - dp(8)).toFloat().coerceAtLeast(minX)
        val topSafe = if (isLandscapeNow() && !browseBarsVisible) dp(10)
        else (browseHeaderBox.bottom + dp(8)).coerceAtLeast(dp(116))
        val botSafe = if (isLandscapeNow() && !browseBarsVisible) (rootH - popH - dp(12))
        else if (bottomPill.top > dp(200)) (bottomPill.top - popH - dp(12)) else (rootH - popH - dp(82))
        val minY = topSafe.toFloat()
        val maxY = botSafe.toFloat().coerceAtLeast(minY)
        return floatArrayOf(minX, maxX, minY, maxY)
    }

    private fun clampPopupWithinBounds() {
        val popW = playerContainer.layoutParams?.width?.takeIf { it > 0 } ?: dp(176)
        val popH = playerContainer.layoutParams?.height?.takeIf { it > 0 } ?: (popW * 9) / 16
        val b = popupBounds(popW, popH)
        playerContainer.x = playerContainer.x.coerceIn(b[0], b[1])
        playerContainer.y = playerContainer.y.coerceIn(b[2], b[3])
    }

    private fun syncPopupGeometry(animate: Boolean) {
        val fullW = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val fullH = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val popW = dp(176); val popH = (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val savedX = AppPrefs.getPopupX(this)
        val savedY = AppPrefs.getPopupY(this)
        val targetX = if (savedX >= 0f) savedX.coerceIn(b[0], b[1]) else b[1]
        val targetY = if (savedY >= 0f) savedY.coerceIn(b[2], b[3]) else b[3]

        // Uniform GPU scale (exact 16:9 in BOTH portrait and landscape, zero WebView resize!)
        val uniScale = if (isLandscapeNow()) {
            (popH.toFloat() / fullH.toFloat()).coerceAtLeast(popW.toFloat() / fullW.toFloat())
        } else {
            popW.toFloat() / fullW.toFloat()
        }
        playerWebView.layoutParams = FrameLayout.LayoutParams(fullW, fullH)
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
        playerWebView.scaleX = uniScale
        playerWebView.scaleY = uniScale

        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.invalidateOutline()

        if (isPopupDocked) {
            dockPopupToSide(popupDockedLeft, targetY, animate = false)
            return
        }

        popupDockTab.visibility = View.GONE
        playerContainer.visibility = View.VISIBLE
        if (animate) {
            playerContainer.animate().cancel()
            playerContainer.x = (targetX * 0.60f).coerceIn(b[0], b[1])
            playerContainer.y = (targetY - dp(68)).coerceAtLeast(b[2])
            playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 0.65f
            playerContainer.animate().x(targetX).y(targetY).alpha(1f).setDuration(260L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        } else {
            playerContainer.x = targetX
            playerContainer.y = targetY
            playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 1f
        }
        popupOverlay.visibility = View.VISIBLE
        popupOverlay.alpha = 1f
        popupOverlay.bringToFront()
        updatePipParams()
    }

    private fun styleDockTab(leftSide: Boolean) {
        val r = dp(18).toFloat()
        val radii = if (leftSide) floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f) else floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        popupDockTab.text = if (leftSide) "▶" else "◀"
        popupDockTab.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#E6242434"), Color.parseColor("#E614141E"))
        ).apply {
            cornerRadii = radii
            setStroke(dp(1), Color.parseColor("#55FFFFFF"))
        }
    }

    private fun dockPopupToSide(leftSide: Boolean, yPos: Float, animate: Boolean = true) {
        val rootW = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val popW = playerContainer.layoutParams?.width?.takeIf { it > 0 } ?: dp(176)
        val popH = playerContainer.layoutParams?.height?.takeIf { it > 0 } ?: (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val clampedY = yPos.coerceIn(b[2], b[3])

        isPopupDocked = true
        popupDockedLeft = leftSide
        val offX = if (leftSide) -(popW + dp(14)).toFloat() else (rootW + dp(14)).toFloat()

        playerContainer.animate().cancel()
        if (animate) {
            playerContainer.animate().x(offX).y(clampedY).alpha(0.3f)
                .setDuration(220L).setInterpolator(DecelerateInterpolator(1.8f)).start()
        } else {
            playerContainer.x = offX; playerContainer.y = clampedY; playerContainer.alpha = 0.3f
        }

        val tabW = dp(32)
        val tabH = dp(58)
        styleDockTab(leftSide)
        popupDockTab.layoutParams = FrameLayout.LayoutParams(tabW, tabH)
        val tabX = if (leftSide) 0f else (rootW - tabW).toFloat()
        val tabY = (clampedY + (popH - tabH) / 2f).coerceIn(b[2], (b[3] + popH - tabH).coerceAtLeast(b[2]))
        popupDockTab.animate().cancel()
        popupDockTab.x = if (animate) (if (leftSide) -tabW.toFloat() else rootW.toFloat()) else tabX
        popupDockTab.y = tabY
        popupDockTab.alpha = if (animate) 0f else 1f
        popupDockTab.visibility = View.VISIBLE
        popupDockTab.bringToFront()
        if (animate) {
            popupDockTab.animate().x(tabX).alpha(1f).setStartDelay(65L).setDuration(200L).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
        updatePipParams()
    }

    private fun undockPopupFromSide() {
        if (!isPopupMode || !isPopupDocked) return
        val popW = playerContainer.layoutParams?.width?.takeIf { it > 0 } ?: dp(176)
        val popH = playerContainer.layoutParams?.height?.takeIf { it > 0 } ?: (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val targetX = if (popupDockedLeft) b[0] else b[1]
        val targetY = (popupDockTab.y - (popH - popupDockTab.height) / 2f).coerceIn(b[2], b[3])

        isPopupDocked = false
        popupDockTab.animate().cancel()
        popupDockTab.animate().alpha(0f).setDuration(130L).withEndAction {
            if (!isPopupDocked) popupDockTab.visibility = View.GONE
        }.start()

        playerContainer.animate().cancel()
        playerContainer.visibility = View.VISIBLE
        playerContainer.bringToFront()
        playerContainer.animate().x(targetX).y(targetY).alpha(1f)
            .setDuration(240L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        AppPrefs.savePopupPos(this, targetX, targetY)
        updatePipParams()
    }

    private fun updateWatchPanelLayout(full: Boolean) {
        if (full) {
            watchDetailsPanel.visibility = View.GONE
        } else {
            val lp = (watchDetailsPanel.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            lp.topMargin = portraitVideoHeight()
            watchDetailsPanel.layoutParams = lp
            watchDetailsPanel.visibility = View.VISIBLE
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildPlayerUi() {
        playerContainer = PlayerHostLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            setBackgroundColor(Color.BLACK); elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = if (isPopupMode && !isInPipMode) dp(18).toFloat() else 0f
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        playerWebView = createPlayerWebView().apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onVideoState(videoId: String, title: String, channel: String, playing: Boolean, posMs: Long, durMs: Long, avatarUrl: String, desc: String) {
                    // Ignore stale state updates from the previous video while switching to a newly tapped video!
                    val switching = expectedWatchVid.length == 11 && SystemClock.uptimeMillis() < videoSwitchUntilMs
                    if (switching && videoId != expectedWatchVid) return
                    if (videoId == expectedWatchVid && expectedWatchVid.isNotEmpty()) {
                        videoSwitchUntilMs = 0L
                    }

                    PlayBridge.update(videoId, title, channel, playing, posMs, durMs)
                    runOnUiThread {
                        btnPopupPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
                        updatePopupProgress(posMs, durMs)
                        if (playing && isPlayerVisible && !isPopupMode && !PlayBridge.serviceRunning) startBackgroundService()
                        if (isPlayerVisible && !isPopupMode && !url.orEmpty().contains("/shorts/") && videoId.length == 11) {
                            if (title.isNotBlank() && title != "PlayTube" && title != "YouTube") {
                                currentWatchTitle = title
                                watchTitleView.text = title
                            }
                            if (channel.isNotBlank() && channel != "YouTube") {
                                watchChannelView.text = channel
                                watchAvatarLetter.text = channel.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
                            }
                            if (avatarUrl.startsWith("http")) {
                                ThumbLoader.load(avatarUrl, watchAvatarImg)
                            }
                            if (desc.isNotBlank()) {
                                watchDescView.text = desc
                            }
                            if (videoId != currentWatchVid) {
                                currentWatchVid = videoId
                                expectedWatchVid = videoId
                                watchDescView.visibility = View.GONE
                                watchTitleView.maxLines = 2
                                if (!avatarUrl.startsWith("http")) watchAvatarImg.setImageDrawable(null)
                                loadWatchRelated(videoId, currentWatchTitle)
                            }
                        }
                    }
                }

                @JavascriptInterface
                fun onVideoEnded() {
                    runOnUiThread { playNextFromQueue() }
                }

                @JavascriptInterface
                fun toggleFullscreen(enter: Boolean) {
                    runOnUiThread { toggleNativeFullscreen(enter, fromAutoRotate = false) }
                }

                @JavascriptInterface
                fun openAudioOutput() {
                    runOnUiThread {
                        AudioOutputSheet.show(this@MainActivity) {
                            if (inAnyFullscreen()) applyFullscreenCutout(true)
                        }
                    }
                }

                @JavascriptInterface
                fun openVideoSettings(levelsCsv: String, curQ: String, speedStr: String, loop: Boolean) {
                    runOnUiThread {
                        val levels = levelsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        val speed = speedStr.toFloatOrNull() ?: 1.0f
                        VideoSettingsSheet.show(
                            this@MainActivity,
                            availableLevels = levels,
                            currentQuality = curQ,
                            currentSpeed = speed,
                            loopEnabled = loop,
                            onSelectQuality = { q ->
                                playerWebView.evaluateJavascript("window.__ptSetQuality&&window.__ptSetQuality('$q');", null)
                                Toast.makeText(this@MainActivity, "Quality: ${VideoSettingsSheet.qualityLabel(q)}", Toast.LENGTH_SHORT).show()
                            },
                            onSelectSpeed = { sp ->
                                playerWebView.evaluateJavascript("window.__ptSetSpeed&&window.__ptSetSpeed($sp);", null)
                                Toast.makeText(this@MainActivity, "Speed: ${sp}x", Toast.LENGTH_SHORT).show()
                            },
                            onToggleLoop = { on ->
                                playerWebView.evaluateJavascript("window.__ptSetLoop&&window.__ptSetLoop($on);", null)
                                Toast.makeText(this@MainActivity, if (on) "Loop ON" else "Loop OFF", Toast.LENGTH_SHORT).show()
                            },
                            onToggleCaptions = {
                                playerWebView.evaluateJavascript("window.__ptToggleCaptions&&window.__ptToggleCaptions();", null)
                            },
                            onRunControl = { cmd ->
                                if (cmd == "next" && playQueue.isNotEmpty()) {
                                    playNextFromQueue()
                                } else {
                                    playerWebView.evaluateJavascript("window.__ptRunControl&&window.__ptRunControl('$cmd');", null)
                                }
                            },
                            onOpenAudioOutput = {
                                AudioOutputSheet.show(this@MainActivity) {
                                    if (inAnyFullscreen()) applyFullscreenCutout(true)
                                }
                            },
                            onOpenAppSettings = { openAppSettingsSheet() },
                            onDismiss = { if (inAnyFullscreen()) applyFullscreenCutout(true) }
                        )
                    }
                }
            }, "PlayTubeBridge")

            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (isPopupMode) expandFromPopup()
                    if (customFullscreenView != null) { callback?.onCustomViewHidden(); return }
                    customFullscreenView = view; customViewCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    fullscreenContainer.removeAllViews()
                    fullscreenContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    fullscreenContainer.alpha = 0f; fullscreenContainer.visibility = View.VISIBLE; fullscreenContainer.bringToFront()
                    fullscreenContainer.animate().alpha(1f).setDuration(200L).start()
                    fsGestures?.reset(); fsGestures?.attachHud(fullscreenContainer)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    applyFullscreenCutout(true)
                }
                override fun onHideCustomView() = exitLegacyCustomFullscreen()
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    return if (PlayTubeAdBlocker.isAdOrTrackerUrl(u)) PlayTubeAdBlocker.emptyResponse() else super.shouldInterceptRequest(view, request)
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                    PlayTubeAdBlocker.isBlockedNavigation(request?.url?.toString().orEmpty())
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank() && url != "about:blank" && !url.endsWith("/generate_204")) {
                        view?.evaluateJavascript(PlayerJsBuilder.build(AppPrefs.getQuality(this@MainActivity), AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L), null)
                    }
                }
                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    if (!url.isNullOrBlank() && url != "about:blank" && !url.endsWith("/generate_204")) {
                        view?.evaluateJavascript(PlayerJsBuilder.build(AppPrefs.getQuality(this@MainActivity), AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L), null)
                    }
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && url != "about:blank" && !url.endsWith("/generate_204")) {
                        view?.evaluateJavascript(PlayerJsBuilder.build(AppPrefs.getQuality(this@MainActivity), AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L), null)
                    }
                }
            }

            var downY = 0f; var downX = 0f; var canSwipe = false; var dragging = false; var swipedFs = false
            setOnTouchListener { v, ev ->
                val inShorts = url.orEmpty().contains("/shorts/")
                if (!isPopupMode && !inShorts && !isInPipMode) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY; downX = ev.rawX
                            dragging = false; swipedFs = false
                            val vh = if (inAnyFullscreen()) v.height else portraitVideoHeight()
                            val localY = ev.y
                            canSwipe = (localY > dp(46) && localY < (vh - dp(50)))
                        }
                        MotionEvent.ACTION_MOVE -> if (canSwipe) {
                            val dy = ev.rawY - downY
                            val dx = abs(ev.rawX - downX)
                            if (inAnyFullscreen()) {
                                if (!swipedFs && dy > dp(74) && dy > dx * 1.6f) {
                                    swipedFs = true
                                    val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                    v.onTouchEvent(cancelEv)
                                    cancelEv.recycle()
                                    if (isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
                                    else exitLegacyCustomFullscreen()
                                    return@setOnTouchListener true
                                }
                            } else {
                                if (!dragging && !swipedFs && dy < -dp(62) && abs(dy) > dx * 1.6f) {
                                    swipedFs = true
                                    val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                    v.onTouchEvent(cancelEv)
                                    cancelEv.recycle()
                                    toggleNativeFullscreen(true, fromAutoRotate = false)
                                    return@setOnTouchListener true
                                }
                                if (!dragging && !swipedFs && dy > dp(46) && dy > dx * 1.7f) {
                                    dragging = true
                                    val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                    v.onTouchEvent(cancelEv)
                                    cancelEv.recycle()
                                    playerContainer.animate().cancel()
                                }
                                if (dragging) {
                                    val clampedDy = (dy - dp(20)).coerceAtLeast(0f)
                                    val prog = (clampedDy / dp(200)).coerceIn(0f, 1f)
                                    playerContainer.translationY = clampedDy * 0.62f
                                    watchDetailsPanel.alpha = (1f - prog * 1.6f).coerceIn(0f, 1f)
                                    return@setOnTouchListener true
                                }
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            canSwipe = false
                            if (dragging) {
                                dragging = false
                                val dy = ev.rawY - downY
                                if (dy > dp(90)) {
                                    watchDetailsPanel.alpha = 1f
                                    enterInAppPopup()
                                } else {
                                    playerContainer.animate().translationY(0f).setDuration(220L).setInterpolator(OvershootInterpolator(1.1f)).start()
                                    watchDetailsPanel.animate().alpha(1f).setDuration(190L).start()
                                }
                                return@setOnTouchListener true
                            }
                            if (swipedFs) {
                                swipedFs = false
                                return@setOnTouchListener true
                            }
                        }
                    }
                }
                false
            }
        }
        playerContainer.addView(playerWebView)

        watchDetailsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true; isFocusable = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = portraitVideoHeight()
            }
        }
        val watchHeaderBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        watchMetaCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(8), dp(10), dp(4))
            }
        }
        watchTitleView = TextView(this).apply {
            text = "Loading..."; textSize = 15f; setTypeface(null, Typeface.BOLD)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener {
                if (watchDescView.text.isNotBlank()) {
                    val show = watchDescView.visibility != View.VISIBLE
                    watchDescView.visibility = if (show) View.VISIBLE else View.GONE
                    maxLines = if (show) 6 else 2
                }
            }
        }
        watchDescView = TextView(this).apply {
            text = ""; textSize = 12f; visibility = View.GONE
            setPadding(0, dp(6), 0, dp(2))
            maxLines = 8; ellipsize = TextUtils.TruncateAt.END
        }
        watchMetaCard.addView(watchTitleView)
        watchMetaCard.addView(watchDescView)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        watchAvatarBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
            }
            clipToOutline = true
        }
        watchAvatarLetter = TextView(this).apply {
            text = "Y"; textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        watchAvatarImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        watchAvatarBox.addView(watchAvatarLetter); watchAvatarBox.addView(watchAvatarImg)

        watchChannelView = TextView(this).apply {
            text = "YouTube"; textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        }
        btnWatchSettings = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                playerWebView.evaluateJavascript("window.__ptOpenNativeSettings&&window.__ptOpenNativeSettings();", null)
            }
        }
        btnWatchMinimize = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this); setOnClickListener { enterInAppPopup() }
        }
        btnWatchShare = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            AppTheme.attachBounce(this)
            setOnClickListener {
                if (currentWatchVid.length == 11) {
                    val si = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$currentWatchVid") }
                    startActivity(Intent.createChooser(si, "Share Video"))
                }
            }
        }
        metaRow.addView(watchAvatarBox); metaRow.addView(watchChannelView)
        metaRow.addView(btnWatchSettings); metaRow.addView(btnWatchMinimize); metaRow.addView(btnWatchShare)
        watchMetaCard.addView(metaRow)
        watchHeaderBox.addView(watchMetaCard)

        val upNextRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(12), dp(2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        watchUpNextLabel = TextView(this).apply {
            text = "Up Next"; textSize = 12f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnWatchQueue = TextView(this).apply {
            text = "Queue (0)"; textSize = 11f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            AppTheme.attachBounce(this)
            setOnClickListener { openQueuePopup() }
        }
        upNextRow.addView(watchUpNextLabel); upNextRow.addView(btnWatchQueue)
        watchHeaderBox.addView(upNextRow)

        watchRelatedAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        watchRelatedAdapter.setHeaderView(watchHeaderBox)
        watchRelatedRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity); adapter = watchRelatedAdapter
            clipToPadding = false; setPadding(0, 0, 0, dp(20))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        watchDetailsPanel.addView(watchRelatedRecycler)
        playerContainer.addView(watchDetailsPanel)

        // Popup Overlay with Side-Edge Docking Gesture
        popupOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        fun makeGlassPopupBtn(icon: Drawable, gravity: Int, onClick: () -> Unit): ImageView =
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER; setImageDrawable(icon)
                background = AppTheme.glassOval(Color.parseColor("#B8242432"), Color.parseColor("#B812121A"), Color.parseColor("#55FFFFFF"), dp(1))
                layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), gravity).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
                AppTheme.attachBounce(this); setOnClickListener { onClick() }
            }

        btnPopupPlayPause = makeGlassPopupBtn(AppIcons.pause(dp(18)), Gravity.TOP or Gravity.START) {
            executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
        }
        val btnClose = makeGlassPopupBtn(AppIcons.close(dp(16)), Gravity.TOP or Gravity.END) { closePlayer() }
        val btnPopupNext = TextView(this).apply {
            text = "⏭"; textSize = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = AppTheme.glassOval(Color.parseColor("#B8242432"), Color.parseColor("#B812121A"), Color.parseColor("#55FFFFFF"), dp(1))
            layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(6), dp(6), dp(6), dp(8)) }
            AppTheme.attachBounce(this); setOnClickListener { executeMediaCommand("NEXT", 0L) }
        }
        val progressTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#55FFFFFF"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        popupProgressFill = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF2438")); pivotX = 0f; scaleX = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        progressTrack.addView(popupProgressFill)
        popupOverlay.addView(btnPopupPlayPause); popupOverlay.addView(btnClose); popupOverlay.addView(btnPopupNext); popupOverlay.addView(progressTrack)

        var dX = 0f; var dY = 0f; var sx = 0f; var sy = 0f; var moved = false
        popupOverlay.setOnTouchListener { _, ev ->
            val rootW = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
            val popW = playerContainer.width.takeIf { it > 0 } ?: dp(176)
            val popH = playerContainer.height.takeIf { it > 0 } ?: (popW * 9) / 16
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = playerContainer.x - ev.rawX; dY = playerContainer.y - ev.rawY
                    sx = ev.rawX; sy = ev.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - sx) > dp(6) || abs(ev.rawY - sy) > dp(6)) moved = true
                    val b = popupBounds(popW, popH)
                    val rawX = (ev.rawX + dX).coerceIn(-popW * 0.55f, rootW - popW * 0.45f)
                    playerContainer.x = rawX
                    playerContainer.y = (ev.rawY + dY).coerceIn(b[2], b[3])
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved && ev.actionMasked == MotionEvent.ACTION_UP) {
                        expandFromPopup()
                    } else if (moved) {
                        val b = popupBounds(popW, popH)
                        val curX = playerContainer.x
                        val dockThreshold = dp(22).toFloat()
                        when {
                            curX < -dockThreshold -> dockPopupToSide(leftSide = true, yPos = playerContainer.y, animate = true)
                            curX > (rootW - popW + dockThreshold) -> dockPopupToSide(leftSide = false, yPos = playerContainer.y, animate = true)
                            else -> {
                                val finalX = curX.coerceIn(b[0], b[1])
                                val finalY = playerContainer.y.coerceIn(b[2], b[3])
                                playerContainer.animate().x(finalX).y(finalY).setDuration(160L).setInterpolator(DecelerateInterpolator(1.6f)).start()
                                AppPrefs.savePopupPos(this, finalX, finalY)
                            }
                        }
                    }
                }
            }
            true
        }

        playerContainer.addView(popupOverlay)
        rootContainer.addView(playerContainer)

        popupDockTab = TextView(this).apply {
            text = "◀"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            visibility = View.GONE
            elevation = dp(18).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(58))
        }
        var tabDownY = 0f; var tabStartY = 0f; var tabMoved = false
        popupDockTab.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tabDownY = ev.rawY; tabStartY = popupDockTab.y; tabMoved = false
                    popupDockTab.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90L).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - tabDownY
                    if (abs(dy) > dp(8)) tabMoved = true
                    if (tabMoved) {
                        val b = popupBounds(dp(176), (dp(176) * 9) / 16)
                        popupDockTab.y = (tabStartY + dy).coerceIn(b[2], (b[3] + dp(40)).coerceAtLeast(b[2]))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    popupDockTab.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                    if (!tabMoved && ev.actionMasked == MotionEvent.ACTION_UP) {
                        undockPopupFromSide()
                    }
                }
            }
            true
        }
        rootContainer.addView(popupDockTab)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            setBackgroundColor(Color.BLACK); elevation = dp(24).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        rootContainer.addView(fullscreenContainer)
    }

    private fun toggleNativeFullscreen(enter: Boolean, fromAutoRotate: Boolean = false) {
        if (enter == isNativeFullscreen) return
        if (enter && isPopupMode) expandFromPopup()
        val wasPlaying = PlayBridge.isPlaying
        lastFsToggleMs = SystemClock.uptimeMillis()
        isNativeFullscreen = enter
        fsEnteredByManual = enter && !fromAutoRotate
        sawPhysicalLandInManualFs = false

        val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+1600;" else ""
        playerWebView.evaluateJavascript(
            "(function(){${lockJs}window.__ptFs=${if (enter) "true" else "false"};document.documentElement.classList.toggle('pt-native-fs',${if (enter) "true" else "false"});if(!${if (enter) "true" else "false"})document.documentElement.classList.remove('pt-zoom-fill');})();",
            null
        )

        if (enter) {
            updateWatchPanelLayout(true)
            fsGestures?.reset()
            fsGestures?.attachHud(playerContainer)
            applyFullscreenCutout(true)
            if (!fromAutoRotate) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else {
            fsGestures?.reset()
            applyFullscreenZoom(false)
            applyFullscreenCutout(false)
            if (!fromAutoRotate) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                mainHandler.postDelayed({
                    if (!inAnyFullscreen()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
                }, 1000L)
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
            }
            val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
            updateWatchPanelLayout(inShorts)
            if (!inShorts) {
                watchDetailsPanel.animate().cancel()
                watchDetailsPanel.alpha = 0f; watchDetailsPanel.translationY = dp(42).toFloat()
                watchDetailsPanel.animate().alpha(1f).translationY(0f).setDuration(240L).setInterpolator(DecelerateInterpolator(2.0f)).start()
            }
        }
        updatePipParams()
        playerWebView.postDelayed({
            val playFix = if (wasPlaying) "if(window.__ptSafePlay)window.__ptSafePlay();" else ""
            playerWebView.evaluateJavascript("(function(){window.dispatchEvent(new Event('resize'));$playFix})();", null)
        }, 220L)
    }

    private fun exitLegacyCustomFullscreen() {
        val wasPlaying = PlayBridge.isPlaying
        lastFsToggleMs = SystemClock.uptimeMillis()
        fullscreenContainer.removeAllViews(); fullscreenContainer.visibility = View.GONE
        fsGestures?.reset(); applyFullscreenZoom(false)
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        mainHandler.postDelayed({
            if (!inAnyFullscreen()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        }, 1000L)
        applyFullscreenCutout(false)
        playerWebView.onResume()
        if (wasPlaying) {
            playerWebView.postDelayed({
                playerWebView.evaluateJavascript("window.__ptSafePlay&&window.__ptSafePlay();", null)
            }, 220L)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isNativeFullscreen -> toggleNativeFullscreen(false, fromAutoRotate = false)
                    customFullscreenView != null -> exitLegacyCustomFullscreen()
                    searchOverlay.visibility == View.VISIBLE -> closeSearchOverlay()
                    isPlayerVisible && !isPopupMode -> {
                        val curUrl = playerWebView.url.orEmpty()
                        if (curUrl.contains("/shorts/")) closePlayer() else enterInAppPopup()
                    }
                    currentSearchQuery.isNotBlank() -> { currentSearchQuery = ""; loadChip(activeChip) }
                    else -> moveTaskToBack(true)
                }
            }
        })
    }

    private fun updatePopupProgress(posMs: Long, durMs: Long) {
        if (!isPopupMode || durMs <= 0L) return
        popupProgressFill.pivotX = 0f
        popupProgressFill.scaleX = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isInPipMode) return
        val isLand = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        applyTheme()
        updateBrowseLayoutForOrientation(isLand, animate = true)

        if (isPlayerVisible && !isPopupMode && !playerWebView.url.orEmpty().contains("/shorts/")) {
            if (isLand && !isNativeFullscreen) {
                toggleNativeFullscreen(true, fromAutoRotate = true)
            } else if (!isLand && isNativeFullscreen) {
                toggleNativeFullscreen(false, fromAutoRotate = true)
            } else if (!isLand) {
                rootContainer.post { updateWatchPanelLayout(false) }
            }
        }
        if (isPopupMode) {
            rootContainer.post {
                if (isPlayerVisible && isPopupMode && !isInPipMode) {
                    syncPopupGeometry(animate = false)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPlayerWebView(): WebView = object : WebView(this) {
        override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(View.VISIBLE) }
    }.apply {
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false; settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT; settings.useWideViewPort = true; settings.loadWithOverviewMode = true
        settings.setSupportZoom(false)
        settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }

    private fun openVideoInPlayer(url: String, item: VideoItem? = null) {
        closeSearchOverlay()
        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        val inShorts = fullUrl.contains("/shorts/")
        val targetVid = item?.id?.takeIf { it.length == 11 }
            ?: try { Uri.parse(fullUrl).getQueryParameter("v").orEmpty() } catch (_: Exception) { "" }

        // Resume same video without restarting ONLY if it's genuinely the same active videoId
        if (isPlayerVisible && !inShorts && targetVid.length == 11 && targetVid == currentWatchVid &&
            playerWebView.url.orEmpty().contains(targetVid)
        ) {
            if (isPopupMode) expandFromPopup()
            if (isLandscapeNow() && !isNativeFullscreen) toggleNativeFullscreen(true, fromAutoRotate = true)
            return
        }

        if (customFullscreenView != null) exitLegacyCustomFullscreen()
        isPlayerVisible = true
        isPopupMode = false
        isPopupDocked = false
        popupDockTab.visibility = View.GONE
        popupOverlay.visibility = View.GONE

        val startLandFs = !inShorts && isLandscapeNow()
        isNativeFullscreen = startLandFs
        fsEnteredByManual = false

        playerContainer.animate().cancel()
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        updateWatchPanelLayout(inShorts || startLandFs)
        applyFullscreenCutout(startLandFs)

        if (!inShorts) {
            currentWatchVid = targetVid
            expectedWatchVid = targetVid
            videoSwitchUntilMs = SystemClock.uptimeMillis() + 5000L
            currentWatchTitle = item?.title.orEmpty()
            watchTitleView.text = item?.title?.ifBlank { "Loading..." } ?: "Loading..."
            watchTitleView.maxLines = 2
            watchDescView.visibility = View.GONE
            watchChannelView.text = item?.meta?.ifBlank { item.channel } ?: "YouTube"
            watchAvatarLetter.text = item?.channel?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
            ThumbLoader.load(item?.channelThumbUrl.orEmpty(), watchAvatarImg)
            watchRelatedAdapter.submit(emptyList())
            if (targetVid.length == 11) loadWatchRelated(targetVid, currentWatchTitle)
        } else {
            currentWatchVid = ""
            expectedWatchVid = ""
            videoSwitchUntilMs = 0L
        }

        // Glitch-free slide-up open animation (no scale distortion on hardware WebView!)
        playerContainer.alpha = 0.2f; playerContainer.translationY = dp(110).toFloat()
        playerContainer.visibility = View.VISIBLE
        playerContainer.elevation = dp(14).toFloat()
        playerContainer.bringToFront()
        playerContainer.animate().alpha(1f).translationY(0f).setDuration(260L).setInterpolator(DecelerateInterpolator(2.1f)).start()

        if (!inShorts && !startLandFs) {
            watchDetailsPanel.animate().cancel()
            watchDetailsPanel.alpha = 0f; watchDetailsPanel.translationY = dp(48).toFloat()
            watchDetailsPanel.animate().alpha(1f).translationY(0f).setStartDelay(45L).setDuration(260L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        }

        // Stop & clear old video IMMEDIATELY so newly tapped video NEVER gets stuck on previous video!
        val fsClassJs = if (startLandFs) "document.documentElement.classList.add('pt-native-fs');" else "document.documentElement.classList.remove('pt-native-fs');"
        playerWebView.stopLoading()
        playerWebView.evaluateJavascript(
            "(function(){try{window.__ptTransitionLockUntil=0;window.__ptInPip=false;window.__ptExplicitPause=false;window.__ptLastNonPauseTap=0;window.__ptUserMuted=false;window.__ptUnmutedVid='';window.__ptFs=${if (startLandFs) "true" else "false"};document.documentElement.classList.remove('pt-popup-mode','pt-pip-mode','pt-zoom-fill');$fsClassJs var v=document.querySelector('video');if(v){v.style.opacity='0';v.pause();v.removeAttribute('src');v.load();}}catch(e){}})();",
            null
        )
        playerWebView.onResume()
        playerWebView.resumeTimers()
        playerWebView.loadUrl(fullUrl)
        updatePipParams()
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true
        isPopupDocked = false
        popupDockTab.visibility = View.GONE
        updateNavTabs("home")
        updateWatchPanelLayout(true)

        btnPopupPlayPause.setImageDrawable(if (wasPlaying) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)
        syncPopupGeometry(animate = true)

        popupOverlay.animate().cancel()
        popupOverlay.alpha = 0f; popupOverlay.visibility = View.VISIBLE; popupOverlay.bringToFront()
        popupOverlay.animate().alpha(1f).setStartDelay(65L).setDuration(200L).start()

        playerWebView.evaluateJavascript("document.documentElement.classList.add('pt-popup-mode');", null)
        updatePipParams()
    }

    private fun expandFromPopup() {
        val fromY = if (isPopupDocked) popupDockTab.y else playerContainer.y
        isPopupMode = false
        isPopupDocked = false
        popupDockTab.visibility = View.GONE
        popupOverlay.visibility = View.GONE

        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        val landFs = !inShorts && isLandscapeNow()
        isNativeFullscreen = landFs
        updateWatchPanelLayout(inShorts || landFs)
        applyFullscreenCutout(landFs)

        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        playerContainer.animate().cancel()
        playerContainer.visibility = View.VISIBLE
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        playerContainer.translationX = 0f
        playerContainer.translationY = (fromY * 0.22f).coerceIn(dp(44).toFloat(), dp(120).toFloat())
        playerContainer.alpha = 0.72f
        playerContainer.animate().translationY(0f).alpha(1f).setDuration(250L).setInterpolator(DecelerateInterpolator(2.1f)).start()

        if (!inShorts && !landFs) {
            watchDetailsPanel.animate().cancel()
            watchDetailsPanel.alpha = 0f; watchDetailsPanel.translationY = dp(52).toFloat()
            watchDetailsPanel.animate().alpha(1f).translationY(0f).setStartDelay(40L).setDuration(250L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        }

        val fsJs = if (landFs) "document.documentElement.classList.add('pt-native-fs');window.__ptFs=true;" else "document.documentElement.classList.remove('pt-native-fs','pt-zoom-fill');window.__ptFs=false;"
        playerWebView.evaluateJavascript("(function(){document.documentElement.classList.remove('pt-popup-mode','pt-pip-mode');$fsJs window.dispatchEvent(new Event('resize'));})();", null)
        updatePipParams()
    }

    private fun closePlayer() {
        if (isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        isPlayerVisible = false
        isPopupMode = false
        isPopupDocked = false
        wasPlayingBeforeStop = false
        currentWatchVid = ""
        expectedWatchVid = ""
        videoSwitchUntilMs = 0L
        popupDockTab.visibility = View.GONE
        updateNavTabs("home")
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        popupOverlay.visibility = View.GONE
        playerContainer.animate().cancel()
        playerContainer.animate().alpha(0f).translationY(dp(150).toFloat()).setDuration(240L).setInterpolator(DecelerateInterpolator(1.7f)).withEndAction {
            if (!isPlayerVisible) {
                playerContainer.visibility = View.GONE
                playerContainer.alpha = 1f; playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.translationY = 0f; playerContainer.translationX = 0f
            }
        }.start()
        watchRelatedAdapter.submit(emptyList())
        playerWebView.stopLoading()
        playerWebView.evaluateJavascript("(function(){window.__ptTransitionLockUntil=0;window.__ptInPip=false;window.__ptExplicitPause=true;var v=document.querySelector('video');if(v)v.pause();})();", null)
        playerWebView.loadUrl("about:blank")
        playerWebView.onPause()
        PlayBridge.serviceRunning = false
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
        updatePipParams()
        try { stopService(Intent(this, BackgroundPlayService::class.java)) } catch (_: Exception) {}
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "STOP" -> closePlayer()
            "PLAY" -> {
                playerWebView.onResume()
                playerWebView.resumeTimers()
                playerWebView.evaluateJavascript("(function(){window.__ptExplicitPause=false;window.__ptTransitionLockUntil=Date.now()+2000;if(window.__ptSafePlay)window.__ptSafePlay();})();", null)
            }
            "PAUSE" -> playerWebView.evaluateJavascript("(function(){window.__ptExplicitPause=true;window.__ptTransitionLockUntil=0;var p=document.querySelector('#movie_player,.html5-video-player');if(p&&typeof p.pauseVideo==='function'){try{p.pauseVideo();return;}catch(e){}}var v=document.querySelector('video');if(v)v.pause();})();", null)
            "NEXT" -> if (playQueue.isNotEmpty()) playNextFromQueue() else playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();", null)
            "PREV" -> playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-prev-button, button[aria-label*=\"Previous\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v){v.currentTime=0;}}})();", null)
            "SEEK" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=${argMs / 1000.0};}})();", null)
            "FWD" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})();", null)
            "REW" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10);}})();", null)
        }
    }

    private fun prepareFullBleedPipSurface(wasPlaying: Boolean) {
        nativeShell.visibility = View.GONE
        popupDockTab.visibility = View.GONE
        isPopupDocked = false
        popupOverlay.visibility = View.GONE
        watchDetailsPanel.visibility = View.GONE
        rootContainer.setBackgroundColor(Color.BLACK)
        applyFullscreenCutout(true)

        playerContainer.animate().cancel()
        playerContainer.clipToOutline = false
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 1f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.visibility = View.VISIBLE

        val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+2200;" else ""
        playerWebView.evaluateJavascript("(function(){window.__ptInPip=true;window.__ptExplicitPause=${if (wasPlaying) "false" else "true"};${lockJs}document.documentElement.classList.remove('pt-popup-mode','pt-zoom-fill');document.documentElement.classList.add('pt-pip-mode');})();", null)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ uses auto-enter PiP via updatePipParams(); this handles Android 8-11
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
            if (isPlayerVisible && PlayBridge.isPlaying && !inShorts) {
                try {
                    prepareFullBleedPipSurface(wasPlaying = true)
                    val params = PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                    enterPictureInPictureMode(params)
                } catch (_: Exception) {}
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        val wasPlaying = PlayBridge.isPlaying
        if (isInPictureInPictureMode) {
            playerWebView.onResume(); playerWebView.resumeTimers()
            prepareFullBleedPipSurface(wasPlaying)
            if (wasPlaying) {
                playerWebView.postDelayed({
                    if (isInPipMode) {
                        playerWebView.onResume(); playerWebView.resumeTimers()
                        playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                    }
                }, 160L)
                playerWebView.postDelayed({
                    if (isInPipMode) {
                        playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                    }
                }, 520L)
            }
        } else if (isPlayerVisible) {
            val isDismissedToBg = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            wasPlayingBeforeStop = wasPlaying
            val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+2500;" else ""
            val playFix = if (wasPlaying) "if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();" else ""
            playerWebView.evaluateJavascript("(function(){window.__ptInPip=false;${lockJs}document.documentElement.classList.remove('pt-pip-mode');$playFix})();", null)

            if (isDismissedToBg) {
                playerWebView.onResume()
                playerWebView.resumeTimers()
                if (wasPlaying) {
                    playerWebView.postDelayed({
                        if (isPlayerVisible) {
                            playerWebView.onResume(); playerWebView.resumeTimers()
                            playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                        }
                    }, 260L)
                }
            } else {
                reconcileUiState()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        orientationListener?.disable()
        if (isPlayerVisible && (isInPipMode || PlayBridge.isPlaying)) {
            wasPlayingBeforeStop = PlayBridge.isPlaying
            playerWebView.onResume()
            playerWebView.resumeTimers()
        }
        CookieManager.getInstance().flush()
    }

    override fun onStop() {
        super.onStop()
        if (isPlayerVisible && PlayBridge.isPlaying) {
            wasPlayingBeforeStop = true
            playerWebView.onResume()
            playerWebView.resumeTimers()
        }
    }

    private fun startBackgroundService() {
        try {
            val i = Intent(this, BackgroundPlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, i) else startService(i)
            PlayBridge.serviceRunning = true
        } catch (_: Exception) {}
    }

    private fun applyFullscreenCutout(enable: Boolean) {
        WindowCompat.setDecorFitsSystemWindows(window, !enable)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (enable) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            }
        }
        val isDark = AppPrefs.isDarkMode(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (enable) {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            } else {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
                show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (inAnyFullscreen() || isInPipMode)) applyFullscreenCutout(true)
    }

    private fun updateQueueBadge() {
        btnWatchQueue?.text = "Queue (${playQueue.size})"
    }

    private fun showVideoOptions(item: VideoItem) {
        VideoOptionsSheet.show(
            this,
            item,
            onPlayNext = {
                playQueue.removeAll { it.id == item.id }
                playQueue.add(0, item)
                updateQueueBadge()
                Toast.makeText(this, "Playing next: ${item.title}", Toast.LENGTH_SHORT).show()
            },
            onAddQueue = {
                playQueue.removeAll { it.id == item.id }
                playQueue.add(item)
                updateQueueBadge()
                Toast.makeText(this, "Added to Queue (${playQueue.size})", Toast.LENGTH_SHORT).show()
            },
            onShare = {
                val si = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${item.id}") }
                startActivity(Intent.createChooser(si, "Share Video"))
            }
        )
    }

    private fun openQueuePopup() {
        QueueSheet.show(
            this,
            playQueue,
            onPlayItem = { idx ->
                if (idx in playQueue.indices) {
                    val v = playQueue.removeAt(idx)
                    updateQueueBadge()
                    openVideoInPlayer("https://m.youtube.com/watch?v=${v.id}", v)
                }
            },
            onRemoveItem = { idx ->
                if (idx in playQueue.indices) {
                    playQueue.removeAt(idx)
                    updateQueueBadge()
                }
            },
            onClearAll = {
                playQueue.clear()
                updateQueueBadge()
            }
        )
    }

    private fun playNextFromQueue() {
        if (playQueue.isEmpty()) return
        val next = playQueue.removeAt(0)
        updateQueueBadge()
        openVideoInPlayer("https://m.youtube.com/watch?v=${next.id}", next)
    }

    override fun onDestroy() {
        orientationListener?.disable()
        AudioOutputSheet.resetToDefault(this)
        PlayBridge.commandListener = null
        PlayBridge.pipUpdater = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
