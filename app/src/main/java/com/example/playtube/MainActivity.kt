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
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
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

    private lateinit var playerContainer: FrameLayout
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
    private lateinit var btnWatchClose: ImageView
    private lateinit var watchUpNextLabel: TextView
    private lateinit var watchRelatedRecycler: RecyclerView
    private lateinit var watchRelatedAdapter: VideoFeedAdapter
    private lateinit var popupOverlay: FrameLayout
    private lateinit var btnPopupPlayPause: ImageView
    private lateinit var popupProgressFill: View
    private lateinit var fullscreenContainer: FrameLayout

    private var isNativeFullscreen = false
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fsGestures: FullscreenGestureController? = null

    private var currentWatchVid = ""
    private var currentWatchTitle = ""
    private var relatedReqId = 0
    private val playQueue = mutableListOf<VideoItem>()
    private var btnWatchQueue: TextView? = null

    private var isPlayerVisible = false
    private var isPopupMode = false
    private var isInPipMode = false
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

    private fun portraitVideoHeight(): Int {
        val w = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val h = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val maxH = (h * 0.62f).toInt().coerceAtLeast(1)
        return ((w * 9) / 16).coerceIn(1, maxH)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        setContentView(rootContainer)

        rootContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (isPlayerVisible && !isPopupMode && !inAnyFullscreen() && !isInPipMode &&
                !playerWebView.url.orEmpty().contains("/shorts/")
            ) {
                val targetTop = portraitVideoHeight()
                val lp = watchDetailsPanel.layoutParams as? FrameLayout.LayoutParams
                if (lp != null && lp.topMargin != targetTop) {
                    lp.topMargin = targetTop
                    watchDetailsPanel.layoutParams = lp
                }
            }
        }

        PlayBridge.commandListener = { cmd, argMs -> runOnUiThread { executeMediaCommand(cmd, argMs) } }
        fsGestures = FullscreenGestureController(
            this,
            onPinchStart = { playerWebView.evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null) },
            onZoomChanged = { zoomed -> applyFullscreenZoom(zoomed) }
        )

        AppPrefs.purgeAllHistory(this)
        applyTheme()
        loadChip("All")
        if (YoutubeLinkHelper.extractTarget(intent) == null) {
            playerWebView.postDelayed({
                if (!isPlayerVisible) playerWebView.loadUrl("https://m.youtube.com/generate_204")
            }, 300L)
        }
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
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

    private fun buildNativeBrowseUi() {
        val nativeShell = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
        contentCol.addView(topBar)

        chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(10), dp(4), dp(10), dp(6))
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
        contentCol.addView(chipScroll)

        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setColorSchemeColors(Color.RED, Color.parseColor("#6366F1"))
        }

        val feedBox = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        videoAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        feedRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = videoAdapter
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(72))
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
                if (dy <= 0 || isLoadingMore || nextContinuation.isNullOrBlank()) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                if (lm.itemCount > 0 && lm.findLastVisibleItemPosition() >= lm.itemCount - 5) loadMoreVideos()
            }
        })
        swipeRefresh.setOnRefreshListener {
            if (currentSearchQuery.isNotBlank()) runNativeSearch(currentSearchQuery)
            else loadChip(activeChip)
        }
        contentCol.addView(swipeRefresh)
        nativeShell.addView(contentCol)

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
        if (!inAnyFullscreen()) {
            window.statusBarColor = p.bg
            window.navigationBarColor = p.bg
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !p.isDark
                isAppearanceLightNavigationBars = !p.isDark
            }
        }
        rootContainer.setBackgroundColor(p.bg)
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
        btnWatchClose.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchClose.setImageDrawable(AppIcons.close(dp(16), p.textPrimary))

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
            popIcon.scaleX = 0.82f; popIcon.scaleY = 0.82f
            popIcon.animate().scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(OvershootInterpolator(1.8f)).start()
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
        searchOverlay.alpha = 0f; searchOverlay.translationY = dp(24).toFloat(); searchOverlay.scaleX = 0.96f; searchOverlay.scaleY = 0.96f
        searchOverlay.visibility = View.VISIBLE; searchOverlay.bringToFront()
        searchOverlay.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(DecelerateInterpolator(1.7f)).start()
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
        searchOverlay.animate().alpha(0f).translationY(dp(18).toFloat()).scaleX(0.96f).scaleY(0.96f).setDuration(155L).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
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
                tv.scaleX = 0.90f; tv.scaleY = 0.90f
                tv.animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(OvershootInterpolator(1.6f)).start()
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
        val minX = dp(8).toFloat()
        val maxX = (rootContainer.width - popW - dp(8)).toFloat().coerceAtLeast(minX)
        val topSafe = (chipScroll.bottom + dp(10)).coerceAtLeast(dp(112))
        val botSafe = if (bottomPill.top > 0) (bottomPill.top - popH - dp(12)) else (rootContainer.height - popH - dp(88))
        val minY = topSafe.toFloat()
        val maxY = botSafe.toFloat().coerceAtLeast(minY)
        return floatArrayOf(minX, maxX, minY, maxY)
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
        playerContainer = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            setBackgroundColor(Color.BLACK); elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, if (isPopupMode) dp(18).toFloat() else 0f)
                }
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Full-height WebView gives m.youtube.com true Portrait viewport dimensions (fixes portrait auto-pause!)
        playerWebView = createPlayerWebView().apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onVideoState(videoId: String, title: String, channel: String, playing: Boolean, posMs: Long, durMs: Long, avatarUrl: String, desc: String) {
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
                    runOnUiThread { toggleNativeFullscreen(enter) }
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
                    fullscreenContainer.animate().alpha(1f).setDuration(150L).start()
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
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        view?.evaluateJavascript(PlayerJsBuilder.build(AppPrefs.getQuality(this@MainActivity), AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L), null)
                    }
                }
            }

            // Button-Safe Swipe Gestures (top 48dp & bottom 52dp of the video stay 100% untouched)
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
                            canSwipe = (localY > dp(48) && localY < (vh - dp(52)))
                        }
                        MotionEvent.ACTION_MOVE -> if (canSwipe) {
                            val dy = ev.rawY - downY
                            val dx = abs(ev.rawX - downX)
                            if (inAnyFullscreen()) {
                                if (!swipedFs && dy > dp(76) && dy > dx * 1.8f) {
                                    swipedFs = true
                                    evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null)
                                    if (isNativeFullscreen) toggleNativeFullscreen(false) else exitLegacyCustomFullscreen()
                                    return@setOnTouchListener true
                                }
                            } else {
                                if (!dragging && !swipedFs && dy < -dp(68) && abs(dy) > dx * 1.8f) {
                                    swipedFs = true
                                    evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null)
                                    toggleNativeFullscreen(true)
                                    return@setOnTouchListener true
                                }
                                if (!dragging && !swipedFs && dy > dp(54) && dy > dx * 1.8f) {
                                    dragging = true
                                    evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null)
                                    val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                    v.onTouchEvent(cancelEv)
                                    cancelEv.recycle()
                                    playerContainer.animate().cancel()
                                }
                                if (dragging) {
                                    val clampedDy = (dy - dp(24)).coerceAtLeast(0f)
                                    val prog = (clampedDy / dp(200)).coerceIn(0f, 1f)
                                    playerContainer.translationY = clampedDy * 0.55f
                                    val sc = 1f - (prog * 0.16f)
                                    playerContainer.scaleX = sc; playerContainer.scaleY = sc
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
                                if (dy > dp(95)) {
                                    watchDetailsPanel.alpha = 1f
                                    enterInAppPopup()
                                } else {
                                    playerContainer.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(190L).setInterpolator(OvershootInterpolator(1.1f)).start()
                                    watchDetailsPanel.animate().alpha(1f).setDuration(160L).start()
                                }
                                return@setOnTouchListener true
                            }
                            swipedFs = false
                        }
                    }
                }
                false
            }
        }
        playerContainer.addView(playerWebView)

        // Native Frosted Glass Watch Panel positioned directly below the 16:9 video area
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
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                if (currentWatchVid.length == 11) {
                    val si = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$currentWatchVid") }
                    startActivity(Intent.createChooser(si, "Share Video"))
                }
            }
        }
        btnWatchClose = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            AppTheme.attachBounce(this); setOnClickListener { closePlayer() }
        }
        metaRow.addView(watchAvatarBox); metaRow.addView(watchChannelView)
        metaRow.addView(btnWatchSettings); metaRow.addView(btnWatchMinimize); metaRow.addView(btnWatchShare); metaRow.addView(btnWatchClose)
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

        // Popup Overlay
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
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = playerContainer.x - ev.rawX; dY = playerContainer.y - ev.rawY
                    sx = ev.rawX; sy = ev.rawY; moved = false
                    playerContainer.animate().scaleX(1.04f).scaleY(1.04f).setDuration(110L).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - sx) > dp(6) || abs(ev.rawY - sy) > dp(6)) moved = true
                    val b = popupBounds(playerContainer.width, playerContainer.height)
                    playerContainer.x = (ev.rawX + dX).coerceIn(b[0], b[1])
                    playerContainer.y = (ev.rawY + dY).coerceIn(b[2], b[3])
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    playerContainer.animate().scaleX(1f).scaleY(1f).setDuration(130L).start()
                    if (!moved && ev.actionMasked == MotionEvent.ACTION_UP) {
                        expandFromPopup()
                    } else if (moved) {
                        AppPrefs.savePopupPos(this, playerContainer.x, playerContainer.y)
                    }
                }
            }
            true
        }

        playerContainer.addView(popupOverlay)
        rootContainer.addView(playerContainer)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            setBackgroundColor(Color.BLACK); elevation = dp(24).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        rootContainer.addView(fullscreenContainer)
    }

    private fun toggleNativeFullscreen(enter: Boolean) {
        if (enter == isNativeFullscreen) return
        if (enter && isPopupMode) expandFromPopup()
        val wasPlaying = PlayBridge.isPlaying
        isNativeFullscreen = enter
        val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+1400;" else ""
        playerWebView.evaluateJavascript(
            "(function(){${lockJs}window.__ptFs=${if (enter) "true" else "false"};document.documentElement.classList.toggle('pt-native-fs',${if (enter) "true" else "false"});})();",
            null
        )

        if (enter) {
            updateWatchPanelLayout(true)
            fsGestures?.reset()
            fsGestures?.attachHud(playerContainer)
            applyFullscreenCutout(true)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            fsGestures?.reset()
            applyFullscreenZoom(false)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            applyFullscreenCutout(false)
            val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
            updateWatchPanelLayout(inShorts)
            if (!inShorts) {
                watchDetailsPanel.animate().cancel()
                watchDetailsPanel.alpha = 0f; watchDetailsPanel.translationY = dp(18).toFloat()
                watchDetailsPanel.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
            mainHandler.postDelayed({
                if (!inAnyFullscreen()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }, 1200L)
        }
        playerWebView.postDelayed({
            val playFix = if (wasPlaying) "if(window.__ptSafePlay)window.__ptSafePlay();" else ""
            playerWebView.evaluateJavascript("(function(){window.dispatchEvent(new Event('resize'));$playFix})();", null)
        }, 220L)
    }

    private fun exitLegacyCustomFullscreen() {
        val wasPlaying = PlayBridge.isPlaying
        fullscreenContainer.removeAllViews(); fullscreenContainer.visibility = View.GONE
        fsGestures?.reset(); applyFullscreenZoom(false)
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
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
                    isNativeFullscreen -> toggleNativeFullscreen(false)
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
        applyTheme()
        if (!isInPipMode && isPlayerVisible && !isPopupMode && !playerWebView.url.orEmpty().contains("/shorts/")) {
            val isLand = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
            if (isLand && !isNativeFullscreen) toggleNativeFullscreen(true)
            else if (!isLand && isNativeFullscreen) toggleNativeFullscreen(false)
            else if (!isLand) rootContainer.post { updateWatchPanelLayout(false) }
        }
        if (isPopupMode) {
            rootContainer.post {
                val b = popupBounds(playerContainer.width, playerContainer.height)
                playerContainer.x = playerContainer.x.coerceIn(b[0], b[1])
                playerContainer.y = playerContainer.y.coerceIn(b[2], b[3])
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
        if (isNativeFullscreen) toggleNativeFullscreen(false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        val inShorts = fullUrl.contains("/shorts/")
        isPlayerVisible = true
        isPopupMode = false
        popupOverlay.visibility = View.GONE

        playerContainer.animate().cancel()
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.x = 0f; playerContainer.y = 0f
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        updateWatchPanelLayout(inShorts)

        if (!inShorts) {
            val vid = item?.id ?: try { Uri.parse(fullUrl).getQueryParameter("v").orEmpty() } catch (_: Exception) { "" }
            currentWatchVid = vid
            currentWatchTitle = item?.title.orEmpty()
            watchTitleView.text = item?.title?.ifBlank { "Loading..." } ?: "Loading..."
            watchTitleView.maxLines = 2
            watchDescView.visibility = View.GONE
            watchChannelView.text = item?.meta?.ifBlank { item.channel } ?: "YouTube"
            watchAvatarLetter.text = item?.channel?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
            ThumbLoader.load(item?.channelThumbUrl.orEmpty(), watchAvatarImg)
            watchRelatedAdapter.submit(emptyList())
            if (vid.length == 11) loadWatchRelated(vid, currentWatchTitle)
        } else {
            currentWatchVid = ""
        }

        watchDetailsPanel.alpha = 1f; watchDetailsPanel.translationY = 0f
        playerContainer.alpha = 0.25f; playerContainer.translationY = dp(18).toFloat(); playerContainer.scaleX = 0.98f; playerContainer.scaleY = 0.98f
        playerContainer.visibility = View.VISIBLE
        playerContainer.elevation = dp(14).toFloat()
        playerContainer.bringToFront()
        playerContainer.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(105L).setInterpolator(DecelerateInterpolator(1.6f)).start()

        playerWebView.evaluateJavascript("(function(){window.__ptTransitionLockUntil=0;window.__ptInPip=false;window.__ptExplicitPause=false;window.__ptUserMuted=false;window.__ptUnmutedVid='';window.__ptUnmutedBtnVid='';document.documentElement.classList.remove('pt-popup-mode','pt-pip-mode','pt-native-fs');})();", null)
        playerWebView.onResume()
        playerWebView.loadUrl(fullUrl)
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (isNativeFullscreen) toggleNativeFullscreen(false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true; updateNavTabs("home")
        updateWatchPanelLayout(true)

        val fullW = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        val fullH = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val vidH = portraitVideoHeight()
        val popW = dp(176); val popH = (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val savedX = AppPrefs.getPopupX(this)
        val savedY = AppPrefs.getPopupY(this)
        val targetX = if (savedX >= 0f) savedX.coerceIn(b[0], b[1]) else b[1]
        val targetY = if (savedY >= 0f) savedY.coerceIn(b[2], b[3]) else b[3]

        // Keep WebView pixel size UNCHANGED and scale via GPU only -> zero surface reallocation, zero audio glitch!
        playerWebView.layoutParams = FrameLayout.LayoutParams(fullW, fullH)
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
        playerWebView.scaleX = popW.toFloat() / fullW.toFloat()
        playerWebView.scaleY = popH.toFloat() / vidH.toFloat()

        playerContainer.animate().cancel()
        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.x = targetX
        playerContainer.y = (targetY - dp(24)).coerceIn(b[2], b[3])
        playerContainer.scaleX = 1.10f; playerContainer.scaleY = 1.10f; playerContainer.alpha = 0.80f
        playerContainer.invalidateOutline()
        playerContainer.animate().scaleX(1f).scaleY(1f).y(targetY).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.8f)).start()

        btnPopupPlayPause.setImageDrawable(if (wasPlaying) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
        popupOverlay.alpha = 0f; popupOverlay.visibility = View.VISIBLE; popupOverlay.bringToFront()
        popupOverlay.animate().alpha(1f).setDuration(160L).start()
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)

        playerWebView.evaluateJavascript("document.documentElement.classList.add('pt-popup-mode');", null)
    }

    private fun expandFromPopup() {
        isPopupMode = false; popupOverlay.visibility = View.GONE
        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        updateWatchPanelLayout(inShorts)

        // Restore GPU scale to 1f without triggering WebView resize -> seamless audio!
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        playerContainer.animate().cancel()
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        playerContainer.scaleX = 0.92f; playerContainer.scaleY = 0.92f; playerContainer.translationY = dp(28).toFloat(); playerContainer.alpha = 0.84f
        playerContainer.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.8f)).start()

        playerWebView.evaluateJavascript("document.documentElement.classList.remove('pt-popup-mode');", null)
    }

    private fun closePlayer() {
        if (isNativeFullscreen) toggleNativeFullscreen(false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        isPlayerVisible = false; isPopupMode = false; currentWatchVid = ""; updateNavTabs("home")
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        popupOverlay.visibility = View.GONE
        playerContainer.animate().cancel()
        playerContainer.animate().alpha(0f).scaleX(0.90f).scaleY(0.90f).translationY(dp(34).toFloat()).setDuration(170L).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
            if (!isPlayerVisible) {
                playerContainer.visibility = View.GONE
                playerContainer.alpha = 1f; playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.translationY = 0f
            }
        }.start()
        watchRelatedAdapter.submit(emptyList())
        playerWebView.evaluateJavascript("(function(){window.__ptTransitionLockUntil=0;var v=document.querySelector('video');if(v)v.pause();})();", null)
        playerWebView.loadUrl("about:blank")
        playerWebView.onPause()
        PlayBridge.serviceRunning = false
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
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

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPlayerVisible && PlayBridge.isPlaying && !inShorts) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {}
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        val wasPlaying = PlayBridge.isPlaying
        if (isInPictureInPictureMode) {
            popupOverlay.visibility = View.GONE
            playerWebView.onResume(); playerWebView.resumeTimers()
            playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
            playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            playerContainer.x = 0f; playerContainer.y = 0f
            playerContainer.translationX = 0f; playerContainer.translationY = 0f
            playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
            playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            updateWatchPanelLayout(true)
            val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+2200;" else ""
            playerWebView.evaluateJavascript("(function(){window.__ptInPip=true;window.__ptExplicitPause=${if (wasPlaying) "false" else "true"};${lockJs}document.documentElement.classList.add('pt-pip-mode');})();", null)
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
            val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
            playerWebView.evaluateJavascript("(function(){window.__ptInPip=false;window.__ptExplicitPause=false;document.documentElement.classList.remove('pt-pip-mode');})();", null)
            if (isPopupMode) {
                enterInAppPopup()
            } else {
                updateWatchPanelLayout(inShorts || isNativeFullscreen)
                val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+1400;" else ""
                val playFix = if (wasPlaying) "if(window.__ptSafePlay)window.__ptSafePlay();" else ""
                playerWebView.evaluateJavascript("(function(){${lockJs}window.dispatchEvent(new Event('resize'));$playFix})();", null)
            }
        }
    }

    override fun onPause() { super.onPause(); if (isInPipMode) { playerWebView.onResume(); playerWebView.resumeTimers() }; CookieManager.getInstance().flush() }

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
        if (hasFocus && inAnyFullscreen()) applyFullscreenCutout(true)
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
        PlayBridge.commandListener = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
