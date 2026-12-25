package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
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
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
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
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.ByteArrayInputStream
import java.util.Locale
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
    private lateinit var swipeHint: TextView
    private lateinit var searchRecycler: RecyclerView
    private lateinit var searchAdapter: SearchSuggestionAdapter

    private lateinit var playerContainer: FrameLayout
    private lateinit var watchShell: LinearLayout
    private lateinit var playerBox: WatchPlayerBox
    private lateinit var playerWebView: WebView
    private lateinit var watchDetailsPanel: LinearLayout
    private lateinit var watchMetaCard: LinearLayout
    private lateinit var watchAvatarBox: FrameLayout
    private lateinit var watchAvatarLetter: TextView
    private lateinit var watchAvatarImg: ImageView
    private lateinit var watchTitleView: TextView
    private lateinit var watchChannelView: TextView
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

    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fsGestures: FullscreenGestureController? = null
    private var lastSavedHistId = ""
    private var currentWatchVid = ""
    private var currentWatchTitle = ""
    private var relatedReqId = 0
    private val playQueue = mutableListOf<VideoItem>()
    private var btnWatchQueue: TextView? = null

    private var isPlayerVisible = false
    private var isPopupMode = false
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

        PlayBridge.commandListener = { cmd, argMs -> runOnUiThread { executeMediaCommand(cmd, argMs) } }
        fsGestures = FullscreenGestureController(
            this,
            onPinchStart = { playerWebView.evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null) },
            onZoomChanged = { zoomed -> applyFullscreenZoom(zoomed) }
        )

        AppPrefs.purgeAllHistory(this)
        applyTheme()
        loadChip("All")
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
        if (customFullscreenView != null && fsGestures?.onTouchEvent(ev) { super.dispatchTouchEvent(it) } == true) {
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
            setOnClickListener {
                PlayTubeSettingsSheet.show(
                    this@MainActivity,
                    onThemeChanged = { applyTheme() },
                    onSettingsChanged = {
                        val q = AppPrefs.getQuality(this@MainActivity)
                        val ms = AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L
                        playerWebView.evaluateJavascript("window.__ptPrefQuality='$q';window.__ptSleepMs=$ms;window.__ptLastAppliedVid='';", null)
                        PlayBridge.timerResetter?.invoke()
                    },
                    onOpenVideo = { url -> openVideoInPlayer(url) }
                )
            }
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
        videoAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item -> openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item) }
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

        // Medium Frosted Pill Seated Lower at Bottom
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
        if (customFullscreenView == null) {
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
        swipeHint.setTextColor(p.textMuted)

        watchDetailsPanel.setBackgroundColor(p.bg)
        watchMetaCard.background = AppTheme.glassRect(p.cardTop, p.cardBot, p.cardStroke, dp(18).toFloat(), dp(1))
        watchAvatarBox.setBackgroundColor(p.avatarBg)
        watchAvatarLetter.setTextColor(p.textPrimary)
        watchTitleView.setTextColor(p.textPrimary)
        watchChannelView.setTextColor(p.textSecondary)
        watchUpNextLabel.setTextColor(p.textSecondary)
        btnWatchQueue?.let { q -> q.setTextColor(p.textPrimary); q.background = AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(12).toFloat(), dp(1)) }
        btnWatchMinimize.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchMinimize.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        btnWatchShare.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchShare.setImageDrawable(AppIcons.share(dp(17), p.textPrimary))
        btnWatchClose.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(1))
        btnWatchClose.setImageDrawable(AppIcons.close(dp(16), p.textPrimary))

        videoAdapter.setDark(p.isDark)
        searchAdapter.setDark(p.isDark)
        watchRelatedAdapter.setDark(p.isDark)
        updateChipStyles()
        updateNavTabs(activeTab)
    }

    private fun updateNavTabs(tab: String) {
        activeTab = tab
        val p = AppTheme.of(this)
        val homeActive = (tab == "home")
        val shortsActive = (tab == "shorts")
        navHomeIcon.setImageDrawable(AppIcons.home(dp(22), homeActive, if (homeActive) p.textPrimary else p.textMuted))
        navHomeLabel.setTextColor(if (homeActive) p.textPrimary else p.textMuted)
        navHomeLabel.setTypeface(null, if (homeActive) Typeface.BOLD else Typeface.NORMAL)

        navShortsIcon.setImageDrawable(AppIcons.shorts(dp(22), shortsActive, if (shortsActive) p.textPrimary else p.textMuted))
        val popIcon = if (homeActive) navHomeIcon else navShortsIcon
        popIcon.animate().cancel(); popIcon.scaleX = 0.86f; popIcon.scaleY = 0.86f
        popIcon.animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).withLayer().start()
        navShortsLabel.setTextColor(if (shortsActive) p.textPrimary else p.textMuted)
        navShortsLabel.setTypeface(null, if (shortsActive) Typeface.BOLD else Typeface.NORMAL)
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

        swipeHint = TextView(this).apply {
            text = "Swipe left or right on history to delete permanently"
            textSize = 11f; setPadding(dp(16), dp(6), dp(16), dp(6)); visibility = View.GONE
        }
        searchOverlay.addView(swipeHint)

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
        searchOverlay.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(DecelerateInterpolator(1.6f)).withLayer().start()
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
        searchOverlay.animate().alpha(0f).translationY(dp(18).toFloat()).scaleX(0.96f).scaleY(0.96f).setDuration(155L).setInterpolator(DecelerateInterpolator(1.4f)).withLayer().withEndAction {
            searchOverlay.visibility = View.GONE; searchOverlay.alpha = 1f; searchOverlay.translationY = 0f; searchOverlay.scaleX = 1f; searchOverlay.scaleY = 1f
        }.start()
    }

    private fun refreshSearchList(query: String) {
        val q = query.trim()
        swipeHint.visibility = View.GONE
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
        mainHandler.postDelayed(r, 150L)
    }

    private fun submitSearch(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        currentSearchQuery = q
        closeSearchOverlay()
        runNativeSearch(q)
    }

    private fun updateChipStyles() {
        val p = AppTheme.of(this)
        chipViews.forEach { (name, tv) ->
            val selected = (currentSearchQuery.isBlank() && name == activeChip)
            tv.setTextColor(if (selected) p.chipSelText else p.textPrimary)
            tv.background = if (selected) {
                GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            } else {
                AppTheme.glassRect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1))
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
        activeChip = name; topTitle.text = "PlayTube"; updateChipStyles()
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
        topTitle.text = query; updateChipStyles()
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

        watchShell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        playerBox = WatchPlayerBox(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        playerWebView = createPlayerWebView().apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onVideoState(videoId: String, title: String, channel: String, playing: Boolean, posMs: Long, durMs: Long) {
                    PlayBridge.update(videoId, title, channel, playing, posMs, durMs)
                    if (videoId.length == 11 && videoId != lastSavedHistId && title.isNotBlank() && title != "PlayTube") {
                        lastSavedHistId = videoId; watchRelatedRecycler.recycledViewPool.clear()
                        
                    }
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
                            if (videoId != currentWatchVid) {
                                currentWatchVid = videoId
                                watchAvatarImg.setImageDrawable(null)
                                loadWatchRelated(videoId, currentWatchTitle)
                            }
                        }
                    }
                }
                @JavascriptInterface
                fun onVideoEnded() {
                    runOnUiThread { playNextFromQueue() }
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
                    fullscreenContainer.alpha = 0f; fullscreenContainer.visibility = View.VISIBLE; fullscreenContainer.bringToFront(); fullscreenContainer.animate().alpha(1f).setDuration(150L).withLayer().start()
                    fsGestures?.reset(); fsGestures?.attachHud(fullscreenContainer)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    applyFullscreenCutout(true)
                    keepVideoPlayingAfterRotate()
                }
                override fun onHideCustomView() = exitFullscreen()
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    return if (isAdOrTrackerUrl(u)) emptyResponse() else super.shouldInterceptRequest(view, request)
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                    isBlockedUrl(request?.url?.toString().orEmpty())
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank() && url != "about:blank") view?.evaluateJavascript(buildPlayerJs(), null)
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && url != "about:blank") view?.evaluateJavascript(buildPlayerJs(), null)
                }
            }

            var downY = 0f; var downX = 0f; var trackSwipe = false
            setOnTouchListener { _, ev ->
                val inShorts = url.orEmpty().contains("/shorts/")
                if (!isPopupMode && customFullscreenView == null && !inShorts) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { downY = ev.rawY; downX = ev.rawX; trackSwipe = true }
                        MotionEvent.ACTION_MOVE -> if (trackSwipe) {
                            val dy = ev.rawY - downY; val dx = abs(ev.rawX - downX)
                            if (dy > dp(72) && dy > dx * 1.4f) { trackSwipe = false; enterInAppPopup(); return@setOnTouchListener true }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> trackSwipe = false
                    }
                }
                false
            }
        }
        playerBox.addView(playerWebView)
        watchShell.addView(playerBox)

        // 100% Native Frosted Glass Watch Panel (Header inside RecyclerView -> Full 60fps Scroll!)
        watchDetailsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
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
        }
        watchMetaCard.addView(watchTitleView)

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
        metaRow.addView(btnWatchMinimize); metaRow.addView(btnWatchShare); metaRow.addView(btnWatchClose)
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
        watchShell.addView(watchDetailsPanel)
        playerContainer.addView(watchShell)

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
        val progressTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#55FFFFFF"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        popupProgressFill = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF2438")); pivotX = 0f; scaleX = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        progressTrack.addView(popupProgressFill)
        popupOverlay.addView(btnPopupPlayPause); popupOverlay.addView(btnClose); popupOverlay.addView(progressTrack)

        var dX = 0f; var dY = 0f; var sx = 0f; var sy = 0f; var moved = false
        popupOverlay.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dX = playerContainer.x - ev.rawX; dY = playerContainer.y - ev.rawY; sx = ev.rawX; sy = ev.rawY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - sx) > dp(6) || abs(ev.rawY - sy) > dp(6)) moved = true
                    val maxX = (rootContainer.width - playerContainer.width).toFloat().coerceAtLeast(0f)
                    val maxY = (rootContainer.height - playerContainer.height).toFloat().coerceAtLeast(0f)
                    playerContainer.x = (ev.rawX + dX).coerceIn(dp(6).toFloat(), (maxX - dp(6)).coerceAtLeast(0f))
                    val minPopY = dp(92).toFloat()
                    val maxPopY = (maxY - dp(88)).coerceAtLeast(minPopY)
                    playerContainer.y = (ev.rawY + dY).coerceIn(minPopY, maxPopY)
                }
                MotionEvent.ACTION_UP -> if (!moved) expandFromPopup() else AppPrefs.savePopupPos(this, playerContainer.x, playerContainer.y)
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

    private fun setPlayerBoxFull(full: Boolean) {
        playerBox.fillParent = full
        playerBox.layoutParams = if (full) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        watchDetailsPanel.visibility = if (full) View.GONE else View.VISIBLE
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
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
        if (isPlayerVisible) keepVideoPlayingAfterRotate()
        if (isPopupMode) {
            rootContainer.post {
                val maxX = (rootContainer.width - playerContainer.width).toFloat().coerceAtLeast(0f)
                val maxY = (rootContainer.height - playerContainer.height).toFloat().coerceAtLeast(0f)
                playerContainer.x = playerContainer.x.coerceIn(dp(6).toFloat(), (maxX - dp(6)).coerceAtLeast(0f))
                val minPopY = dp(92).toFloat()
                val maxPopY = (maxY - dp(88)).coerceAtLeast(minPopY)
                playerContainer.y = playerContainer.y.coerceIn(minPopY, maxPopY)
            }
        }
    }

    private fun keepVideoPlayingAfterRotate() {
        playerWebView.onResume()
        playerWebView.resumeTimers()
        playerWebView.requestLayout()
        val js = """(function(){
            window.__ptKeepPlayingUntil = Date.now() + 4500;
            if (window.__ptRotTimer) clearInterval(window.__ptRotTimer);
            var tries = 0, lastClick = 0;
            window.__ptRotTimer = setInterval(function(){
                tries++;
                if (!window.__ptKeepPlayingUntil || Date.now() > window.__ptKeepPlayingUntil || tries > 18) {
                    clearInterval(window.__ptRotTimer); window.__ptRotTimer = null; return;
                }
                var v = document.querySelector('video');
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (v && v.paused && !v.ended) {
                    v.muted = false;
                    if (p && typeof p.playVideo === 'function') { try { p.playVideo(); } catch(e) {} }
                    try { if (v.readyState >= 2 && isFinite(v.currentTime)) v.currentTime = v.currentTime + 0.001; } catch(e) {} v.play().catch(function(){});
                    var now = Date.now();
                    if (now - lastClick > 700) {
                        var btn = document.querySelector('#player-control-overlay button[aria-label="Play"], button[aria-label*="Play video"], .player-controls-middle button[aria-label*="Play"], .ytp-play-button[aria-label*="Play"]');
                        if (btn) { lastClick = now; try { btn.click(); } catch(e) {} }
                    }
                }
            }, 250);
        })();""".trimIndent()
        playerWebView.evaluateJavascript(js, null)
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
        if (customFullscreenView != null) exitFullscreen()
        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        val inShorts = fullUrl.contains("/shorts/")
        isPlayerVisible = true
        isPopupMode = false
        popupOverlay.visibility = View.GONE
        playerContainer.animate().cancel()
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        playerContainer.scaleX = 0.88f; playerContainer.scaleY = 0.88f; playerContainer.translationY = dp(36).toFloat(); playerContainer.alpha = 0.78f
        playerContainer.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.8f)).withLayer().start()
        setPlayerBoxFull(inShorts)

        if (!inShorts) {
            val vid = item?.id ?: try { Uri.parse(fullUrl).getQueryParameter("v").orEmpty() } catch (_: Exception) { "" }
            currentWatchVid = vid
            currentWatchTitle = item?.title.orEmpty()
            watchTitleView.text = item?.title?.ifBlank { "Loading..." } ?: "Loading..."
            watchChannelView.text = item?.meta?.ifBlank { item.channel } ?: "YouTube"
            watchAvatarLetter.text = item?.channel?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
            ThumbLoader.load(item?.channelThumbUrl.orEmpty(), watchAvatarImg)
            watchRelatedAdapter.submit(emptyList())
            if (vid.length == 11) loadWatchRelated(vid, currentWatchTitle)
        } else {
            currentWatchVid = ""
        }

        playerContainer.animate().cancel()
        playerContainer.alpha = 0f; playerContainer.translationY = dp(42).toFloat(); playerContainer.scaleX = 0.96f; playerContainer.scaleY = 0.96f
        playerContainer.visibility = View.VISIBLE
        playerContainer.elevation = dp(14).toFloat()
        playerContainer.bringToFront()
        playerContainer.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).withLayer().setDuration(150L).start()
        playerWebView.onResume()
        playerWebView.loadUrl(fullUrl)
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (customFullscreenView != null) exitFullscreen()
        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true; updateNavTabs("home")
        setPlayerBoxFull(true)
        val popW = dp(176); val popH = dp(100)
        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        val minPopX = dp(8).toFloat()
        val maxPopX = (rootContainer.width - popW - dp(8)).toFloat().coerceAtLeast(minPopX)
        val minPopY = dp(92).toFloat()
        val maxPopY = (rootContainer.height - popH - dp(88)).toFloat().coerceAtLeast(minPopY)
        val savedX = AppPrefs.getPopupX(this)
        val savedY = AppPrefs.getPopupY(this)
        val targetX = if (savedX >= 0f) savedX.coerceIn(minPopX, maxPopX) else (rootContainer.width - popW - dp(12)).toFloat().coerceAtLeast(minPopX)
        val targetY = if (savedY >= 0f) savedY.coerceIn(minPopY, maxPopY) else maxPopY
        playerContainer.animate().cancel()
        playerContainer.x = targetX
        playerContainer.y = (targetY - dp(24)).coerceAtLeast(minPopY)
        playerContainer.scaleX = 1.12f; playerContainer.scaleY = 1.12f; playerContainer.alpha = 0.72f
        playerContainer.invalidateOutline()
        playerContainer.animate().scaleX(1f).scaleY(1f).y(targetY).alpha(1f).setDuration(220L).setInterpolator(DecelerateInterpolator(1.8f)).withLayer().start()
        btnPopupPlayPause.setImageDrawable(if (wasPlaying) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
        popupOverlay.alpha = 0f; popupOverlay.visibility = View.VISIBLE; popupOverlay.bringToFront()
        popupOverlay.animate().alpha(1f).setDuration(180L).withLayer().start()
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)
        playerWebView.evaluateJavascript("(function(){window.__ptPopupLockUntil=Date.now()+2500;document.documentElement.classList.add('pt-popup-mode');window.scrollTo(0,0);})();", null)
        if (wasPlaying) {
            playerWebView.postDelayed({ playerWebView.evaluateJavascript("(function(){if(window.__ptSafePlay)window.__ptSafePlay();})();", null) }, 350L)
        }
    }

    private fun expandFromPopup() {
        isPopupMode = false; popupOverlay.visibility = View.GONE
        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        setPlayerBoxFull(inShorts)
        playerContainer.x = 0f; playerContainer.y = 0f; playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        val resetJs = "(function(){document.documentElement.classList.remove('pt-popup-mode');window.scrollTo(0,0);window.dispatchEvent(new Event('resize'));})();"
        playerWebView.evaluateJavascript(resetJs, null)
        playerContainer.requestLayout(); playerWebView.requestLayout()
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(resetJs, null) }, 160L)
    }

    private fun closePlayer() {
        if (customFullscreenView != null) exitFullscreen()
        isPlayerVisible = false; isPopupMode = false; currentWatchVid = ""; updateNavTabs("home")
        popupOverlay.visibility = View.GONE
        playerContainer.animate().cancel()
        playerContainer.animate().alpha(0f).scaleX(0.90f).scaleY(0.90f).translationY(dp(34).toFloat()).setDuration(165L).setInterpolator(DecelerateInterpolator(1.5f)).withLayer().withEndAction {
            if (!isPlayerVisible) {
                playerContainer.visibility = View.GONE
                playerContainer.alpha = 1f; playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.translationY = 0f
            }
        }.start()
        watchRelatedAdapter.submit(emptyList())
        playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})();", null)
        playerWebView.loadUrl("about:blank")
        playerWebView.onPause()
        PlayBridge.serviceRunning = false
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
        try { stopService(Intent(this, BackgroundPlayService::class.java)) } catch (_: Exception) {}
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "STOP" -> closePlayer()
            "PLAY" -> playerWebView.evaluateJavascript("(function(){if(window.__ptSafePlay){window.__ptSafePlay();}else{var v=document.querySelector('video');if(v){v.muted=false;v.play().catch(function(){});}}})();", null)
            "PAUSE" -> playerWebView.evaluateJavascript("(function(){window.__ptKeepPlayingUntil=0;window.__ptPopupLockUntil=0;window.__ptUserPaused=1;var v=document.querySelector('video');if(v){v.pause();}})();", null)
            "NEXT" -> playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();", null)
            "PREV" -> playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-prev-button, button[aria-label*=\"Previous\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v){v.currentTime=0;}}})();", null)
            "SEEK" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=${argMs / 1000.0};}})();", null)
            "FWD" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})();", null)
            "REW" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10);}})();", null)
        }
    }

    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }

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
        if (hasFocus && customFullscreenView != null) {
            applyFullscreenCutout(true)
            playerWebView.evaluateJavascript("(function(){if(window.__ptSyncUi)window.__ptSyncUi(true);})();", null)
        }
    }

    private fun exitFullscreen() {
        playerWebView.evaluateJavascript("(function(){window.__ptUserPaused=0;window.__ptKeepPlayingUntil=Date.now()+5000;})();", null)
        fullscreenContainer.removeAllViews(); fullscreenContainer.visibility = View.GONE
        fsGestures?.reset(); applyFullscreenZoom(false)
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        applyFullscreenCutout(false)
        playerWebView.onResume()
        playerWebView.resumeTimers()
        if (isPlayerVisible) {
            keepVideoPlayingAfterRotate()
            playerWebView.postDelayed({
                if (isPlayerVisible) {
                    playerWebView.onResume()
                    keepVideoPlayingAfterRotate()
                }
            }, 450L)
            playerWebView.postDelayed({
                if (isPlayerVisible) keepVideoPlayingAfterRotate()
            }, 950L)
        }
    }

    private fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun isBlockedUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.startsWith("intent://") || u.startsWith("vnd.youtube") || u.startsWith("market://") ||
            u.contains("accounts.google.com") || u.contains("/servicelogin")
    }

    private fun isAdOrTrackerUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.contains("doubleclick.net") || u.contains("googlesyndication.com") || u.contains("googleadservices.com") ||
            u.contains("adservice.google.") || u.contains("google-analytics.com") || u.contains("googletagmanager.com") ||
            u.contains("play.google.com/log") || u.contains("/youtubei/v1/log_event") || u.contains("/pagead/") ||
            u.contains("/api/stats/ads") || u.contains("/youtubei/v1/player/ad_break") || u.contains("/get_midroll_info") ||
            u.contains("/api/stats/qoe") || u.contains("/csi_204") || u.contains("/ptracking")
    }

    private fun buildPlayerJs(): String {
        val prefQ = AppPrefs.getQuality(this)
        val sleepMs = AppPrefs.getSleepMinutes(this) * 60_000L
        return """
        (function() {
            window.__ptPrefQuality = '$prefQ';
            window.__ptSleepMs = $sleepMs;
            if (window.__ptPlayerHooked) return;
            window.__ptPlayerHooked = true;
            window.__ptLastTouch = Date.now();
            document.addEventListener('touchstart', function() { window.__ptLastTouch = Date.now(); }, { passive: true, capture: true });
            document.addEventListener('touchend', function() { window.__ptLastTouch = Date.now(); }, { passive: true, capture: true });
            try {
                if (window.__ptPrefQuality !== 'auto') {
                    localStorage.setItem('yt-player-quality', JSON.stringify({ data: window.__ptPrefQuality, expiration: Date.now() + 31536000000, creation: Date.now() }));
                }
            } catch(e) {}
            try {
                Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
                window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
                function onFsCh(){ window.__ptKeepPlayingUntil = Date.now() + 4000; setTimeout(function(){ if(window.__ptSafePlay) window.__ptSafePlay(); }, 180); setTimeout(function(){ if(window.__ptSafePlay) window.__ptSafePlay(); }, 550); }
                document.addEventListener('fullscreenchange', onFsCh, true);
                document.addEventListener('webkitfullscreenchange', onFsCh, true);
            } catch(e) {}
            try {
                var ptTries = [];
                document.addEventListener('play', function() { window.__ptUserPaused = 0; }, true);
                document.addEventListener('pause', function(e) {
                    var v = e.target;
                    if (!v || v.tagName !== 'VIDEO' || v.ended || window.__ptUserPaused) return;
                    var inRotLock = window.__ptKeepPlayingUntil && Date.now() < window.__ptKeepPlayingUntil;
                    if (!inRotLock && Date.now() - (window.__ptLastTouch || 0) < 1500) return;
                    ptTries = ptTries.filter(function(t) { return Date.now() - t < 10000; });
                    if (ptTries.length >= 3) return;
                    ptTries.push(Date.now());
                    setTimeout(function() { if (v.paused && !v.ended && !window.__ptUserPaused) v.play().catch(function(){}); }, 300);
                }, true);
                var origPause = HTMLMediaElement.prototype.pause;
                HTMLMediaElement.prototype.pause = function() {
                    if ((window.__ptPopupLockUntil && Date.now() < window.__ptPopupLockUntil) || (window.__ptKeepPlayingUntil && Date.now() < window.__ptKeepPlayingUntil)) return;
                    return origPause.apply(this, arguments);
                };
                window.addEventListener('resize', function(e) {
                    if (document.documentElement.classList.contains('pt-popup-mode')) e.stopImmediatePropagation();
                }, true);
            } catch(e) {}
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
                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module { display: none !important; height: 0 !important; }' +
                    'html.pt-player-only, html.pt-player-only body, html.pt-player-only ytm-app { overflow: hidden !important; background: #000 !important; width: 100vw !important; height: 100vh !important; margin: 0 !important; padding: 0 !important; }' +
                    'html.pt-player-only .watch-below-the-player, html.pt-player-only ytm-single-column-watch-next-results-renderer, html.pt-player-only ytm-item-section-renderer, html.pt-player-only ytm-slim-video-metadata-section-renderer { display: none !important; }' +
                    'html.pt-player-only #player-container-id { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; margin: 0 !important; padding: 0 !important; background: #000 !important; z-index: 10 !important; }' +
                    'bottom-sheet-container, ytm-bottom-sheet-renderer, .dialog-container, tp-yt-paper-dialog, yt-bottom-sheet-view-model, .ytm-menu-overlay, ytm-popup-container { z-index: 99999 !important; pointer-events: auto !important; }' +
                    'html.pt-player-only #player, html.pt-player-only #movie_player, html.pt-player-only .html5-video-player, html.pt-player-only .html5-video-container { width: 100% !important; height: 100% !important; max-height: 100vh !important; }' +
                    'html.pt-player-only video, html.pt-player-only .html5-main-video { width: 100% !important; height: 100% !important; left: 0 !important; top: 0 !important; object-fit: contain !important; }' +
                    'html.pt-zoom-fill #player-container-id, html.pt-zoom-fill #movie_player, html.pt-zoom-fill .html5-video-player, html.pt-zoom-fill .html5-video-container { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; }' +
                    'html.pt-zoom-fill video, html.pt-zoom-fill .html5-main-video { position: fixed !important; top: 0 !important; left: 0 !important; margin: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; max-width: none !important; max-height: none !important; transform: none !important; }' +
                    'html.pt-popup-mode #player-control-overlay, html.pt-popup-mode .player-controls-content, html.pt-popup-mode .player-controls-background, html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode .ytp-chrome-bottom, html.pt-popup-mode .ytp-spinner { display: none !important; opacity: 0 !important; }' +
                    'html.pt-popup-mode video, html.pt-popup-mode .html5-main-video { object-fit: cover !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            document.addEventListener('DOMContentLoaded', injectCss);

            // 3-Second Hold-for-2x Speed
            var holdTimer = null, holdActive = false, prevRate = 1.0, hx = 0, hy = 0;
            function show2xBadge(show) {
                var b = document.getElementById('pt-2x-badge');
                if (show) {
                    if (!b && document.body) {
                        b = document.createElement('div');
                        b.id = 'pt-2x-badge';
                        b.textContent = '2x ⏩';
                        b.style.cssText = 'position:fixed;top:14px;left:50%;transform:translateX(-50%);z-index:999999;background:rgba(24,24,36,0.78);backdrop-filter:blur(12px);-webkit-backdrop-filter:blur(12px);color:#fff;padding:5px 14px;border-radius:18px;font-size:13px;font-weight:700;pointer-events:none;border:1px solid rgba(255,255,255,0.28);';
                        document.body.appendChild(b);
                    }
                    if (b) b.style.display = 'block';
                } else if (b) b.style.display = 'none';
            }
            window.__ptCancelHold = function() {
                if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
                if (holdActive) {
                    holdActive = false;
                    var v = document.querySelector('video');
                    if (v) try { v.playbackRate = prevRate || 1.0; } catch(ex) {}
                    show2xBadge(false);
                }
            };
            document.addEventListener('touchstart', function(e) {
                if (!e.touches || e.touches.length !== 1 || document.documentElement.classList.contains('pt-popup-mode')) { window.__ptCancelHold(); return; }
                var t = e.target;
                if (t && t.closest && t.closest('button, a, input, .progress-bar-line, ytm-progress-bar')) return;
                var v = document.querySelector('video');
                if (!v || v.paused || v.ended) return;
                hx = e.touches[0].clientX; hy = e.touches[0].clientY;
                if (holdTimer) clearTimeout(holdTimer);
                holdTimer = setTimeout(function() {
                    holdTimer = null;
                    if (v && !v.paused && !v.ended) {
                        holdActive = true;
                        prevRate = (v.playbackRate && v.playbackRate < 2.0) ? v.playbackRate : 1.0;
                        try { v.playbackRate = 2.0; } catch(ex) {}
                        show2xBadge(true);
                    }
                }, 3000);
            }, { passive: true, capture: true });
            document.addEventListener('touchmove', function(e) {
                if (!e.touches || e.touches.length !== 1) { window.__ptCancelHold(); return; }
                if (holdTimer && (Math.abs(e.touches[0].clientX - hx) > 12 || Math.abs(e.touches[0].clientY - hy) > 12)) { clearTimeout(holdTimer); holdTimer = null; }
            }, { passive: true, capture: true });
            function endHold() {
                var wasAct = holdActive;
                window.__ptCancelHold();
                if (wasAct) window.__ptBlockTapUntil = Date.now() + 260;
            }
            document.addEventListener('touchend', endHold, { passive: true, capture: true });
            document.addEventListener('touchcancel', endHold, { passive: true, capture: true });
            document.addEventListener('click', function(e) {
                if (window.__ptBlockTapUntil && Date.now() < window.__ptBlockTapUntil) { e.preventDefault(); e.stopImmediatePropagation(); }
            }, true);

            function unmuteVideo(v, p) {
                if (!v) return;
                try {
                    if (v.muted) v.muted = false;
                    if (v.volume === 0) v.volume = 1.0;
                    if (p && typeof p.unMute === 'function') p.unMute();
                    if (p && typeof p.setVolume === 'function') p.setVolume(100);
                } catch(e) {}
            }
            function safePlay(v, p) {
                try {
                    unmuteVideo(v, p);
                    if (v && v.paused && !v.ended) { if (p && typeof p.playVideo === 'function') { try { p.playVideo(); } catch(e) {} } v.play().catch(function(){}); }
                } catch(e) {}
            }
            window.__ptSafePlay = function() {
                var p = document.querySelector('#movie_player, .html5-video-player');
                var v = document.querySelector('video');
                if (v && !v.ended) safePlay(v, p);
            };
            window.__ptSyncUi = function(forceHide) {
                var p = document.querySelector('#movie_player, .html5-video-player');
                var v = document.querySelector('video');
                if (!v || v.paused || v.ended || v.readyState < 2) return;
                var stuckPlayBtn = document.querySelector('#player-control-overlay button[aria-label="Play"], #player-control-overlay button[aria-label*="Play video"], .player-controls-middle button[aria-label*="Play"]');
                if ((p && p.classList.contains('paused-mode')) || stuckPlayBtn) {
                    try {
                        if (p) { p.classList.remove('paused-mode'); p.classList.add('playing-mode'); }
                        v.dispatchEvent(new Event('playing'));
                    } catch(e) {}
                }
                if (forceHide || Date.now() - (window.__ptLastTouch || 0) > 2600) {
                    var ov = document.querySelector('#player-control-overlay');
                    if (ov && ov.classList.contains('fadein')) {
                        ov.classList.remove('fadein');
                        if (p) p.classList.add('ytp-autohide');
                    }
                }
            };

            var wasAd = false, lastSync = 0, lastUnmuteClick = 0;
            function applyQualityOnce(p, vid) {
                var q = window.__ptPrefQuality || 'tiny';
                if (!p || !vid || q === 'auto' || window.__ptLastAppliedVid === vid) return;
                try { if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(q); window.__ptLastAppliedVid = vid; } catch(e) {}
            }
            function hookVideo(v) {
                if (!v || v.__ptFast) return;
                v.__ptFast = true;
                v.addEventListener('ended', function() { if (window.PlayTubeBridge && location.pathname.indexOf('/shorts/') !== 0) PlayTubeBridge.onVideoEnded(); });
                v.addEventListener('play', function() { unmuteVideo(v, document.querySelector('#movie_player, .html5-video-player')); });
                v.addEventListener('pause', function() {
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && !v.ended && Date.now() < (window.__ptKeepPlayingUntil || 0)) {
                        setTimeout(function() { if (v.paused && !v.ended) safePlay(v, p); }, 150);
                    }
                });
                v.addEventListener('loadedmetadata', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    unmuteVideo(v, p);
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!isAd) { applyQualityOnce(p, vid); if (v.paused && !v.ended) safePlay(v, p); }
                });
            }

            setInterval(function() {
                injectCss();
                var inShorts = location.pathname.indexOf('/shorts/') === 0;
                var p = document.querySelector('#movie_player, .html5-video-player');
                if (inShorts) {
                    var vids = document.querySelectorAll('video');
                    for (var i = 0; i < vids.length; i++) {
                        hookVideo(vids[i]);
                        if (!vids[i].paused || vids[i].readyState >= 2) unmuteVideo(vids[i], p);
                    }
                    if (Date.now() - lastUnmuteClick > 1200) {
                        var ub = document.querySelector('button[aria-label*="Unmute"], button[aria-label*="unmute"], .ytm-mute-button, .ytp-unmute');
                        if (ub && ub.offsetParent !== null) { lastUnmuteClick = Date.now(); try { ub.click(); } catch(e) {} }
                    }
                } else {
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    var v = document.querySelector('video');
                    if (isAd) {
                        wasAd = true;
                        var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[class*="skip"]');
                        if (skip) try { skip.click(); } catch(e) {}
                        if (v && isFinite(v.duration) && v.duration > 0.2) { v.muted = true; try { v.currentTime = v.duration; v.playbackRate = 16.0; } catch(e) {} }
                    } else if (v) {
                        if (wasAd) {
                            wasAd = false;
                            try { v.playbackRate = 1.0; if (v.paused && !v.ended) safePlay(v, p); else unmuteVideo(v, p); } catch(e) {}
                        } else {
                            if (v.playbackRate >= 8.0) try { v.playbackRate = 1.0; } catch(e) {}
                            if (v.muted) unmuteVideo(v, p);
                        }
                        window.__ptSyncUi(false);
                    }
                    try {
                        window._lact = Date.now();
                        document.querySelectorAll('ytm-confirm-dialog-renderer, tp-yt-paper-dialog, .yt-confirm-dialog-renderer').forEach(function(d) {
                            var t = (d.innerText || '').toLowerCase();
                            if (t.indexOf('continue') !== -1 || t.indexOf('paused') !== -1 || t.indexOf('watching') !== -1) {
                                var b = d.querySelector('button[aria-label*="Yes"], button[aria-label*="Continue"], .yt-spec-button-shape-next--filled, button');
                                if (b) b.click();
                                if (v && v.paused && !v.ended) safePlay(v, p);
                            }
                        });
                        var limitMs = window.__ptSleepMs || 0;
                        if (limitMs > 0 && v && !v.paused && !v.ended) {
                            if (!window.__pt5hStart) window.__pt5hStart = Date.now();
                            if (Date.now() - window.__pt5hStart >= limitMs) { window.__pt5hStart = 0; window.__ptUserPaused = 1; v.pause(); }
                        } else window.__pt5hStart = 0;
                    } catch(e) {}
                }

                var v2 = document.querySelector('video');
                if (v2) hookVideo(v2);
                if (v2 && window.PlayTubeBridge) {
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (p && vid && !inShorts) applyQualityOnce(p, vid);
                    var now = Date.now(), playing = !v2.paused && !v2.ended;
                    if (window.__ptLastVid !== vid || window.__ptLastPlaying !== playing || (now - lastSync > 1000)) {
                        window.__ptLastVid = vid; window.__ptLastPlaying = playing; lastSync = now;
                        var tEl = document.querySelector('h2.slim-video-information-title, .slim-video-information-title, h1');
                        var cEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string, ytm-slim-owner-renderer a, ytm-video-owner-renderer .yt-core-attributed-string');
                        var title = tEl ? tEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                        var ch = (cEl && cEl.innerText.trim()) ? cEl.innerText.trim().split('\n')[0] : ((window.ytInitialPlayerResponse && ytInitialPlayerResponse.videoDetails && ytInitialPlayerResponse.videoDetails.author) ? ytInitialPlayerResponse.videoDetails.author : 'YouTube');
                        PlayTubeBridge.onVideoState(vid, title || 'PlayTube', ch || 'YouTube', playing, Math.floor((v2.currentTime || 0) * 1000), Math.floor((isFinite(v2.duration) ? v2.duration : 0) * 1000));
                    }
                }
            }, 650);
        })();
        """.trimIndent()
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
                android.widget.Toast.makeText(this, "Playing next: ${item.title}", android.widget.Toast.LENGTH_SHORT).show()
            },
            onAddQueue = {
                playQueue.removeAll { it.id == item.id }
                playQueue.add(item)
                updateQueueBadge()
                android.widget.Toast.makeText(this, "Added to Queue (${playQueue.size})", android.widget.Toast.LENGTH_SHORT).show()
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

class WatchPlayerBox(ctx: Context) : FrameLayout(ctx) {
    var fillParent: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (fillParent) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } else {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val maxH = (resources.displayMetrics.heightPixels * 0.62f).toInt().coerceAtLeast(1)
            val h = ((w * 9) / 16).coerceIn(1, maxH)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
        }
    }
}
