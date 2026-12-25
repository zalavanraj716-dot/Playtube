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
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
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
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var feedRecycler: RecyclerView
    private lateinit var videoAdapter: VideoFeedAdapter
    private lateinit var statusLabel: TextView
    private lateinit var topTitle: TextView
    private lateinit var chipsRow: LinearLayout

    private lateinit var navHomeIcon: ImageView
    private lateinit var navHomeLabel: TextView
    private lateinit var navShortsIcon: ImageView
    private lateinit var navShortsLabel: TextView

    private lateinit var searchOverlay: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchClearX: ImageView
    private lateinit var swipeHint: TextView
    private lateinit var searchRecycler: RecyclerView
    private lateinit var searchAdapter: SearchSuggestionAdapter

    private lateinit var playerContainer: FrameLayout
    private lateinit var playerWebView: WebView
    private lateinit var popupOverlay: FrameLayout
    private lateinit var btnPopupPlayPause: ImageView
    private lateinit var popupProgressFill: View
    private lateinit var fullscreenContainer: FrameLayout

    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fsGestures: FullscreenGestureController? = null
    private var lastSavedHistId = ""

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
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        buildNativeBrowseUi()
        buildPlayerUi()
        buildNativeSearchOverlay()
        setupBackNavigation()

        setContentView(rootContainer)

        PlayBridge.commandListener = { cmd, argMs ->
            runOnUiThread { executeMediaCommand(cmd, argMs) }
        }

        fsGestures = FullscreenGestureController(this) { zoomed ->
            applyFullscreenZoom(zoomed)
        }
        updateNavTabs("home")
        loadChip("All")
        handleIncomingIntent(intent)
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

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#EB121218"))
            setPadding(dp(14), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54))
        }

        val logoImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.logo(dp(30)))
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(26)).apply { marginEnd = dp(8) }
        }

        topTitle = TextView(this).apply {
            text = "PlayTube"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                currentSearchQuery = ""
                loadChip("All")
            }
        }

        val btnSearch = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.search(dp(20)))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22FFFFFF"))
                setStroke(dp(1), Color.parseColor("#20FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { openSearchOverlay() }
        }

        topBar.addView(logoImg)
        topBar.addView(topTitle)
        val btnSettings = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.settings(dp(20)))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22FFFFFF"))
                setStroke(dp(1), Color.parseColor("#20FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(8) }
            setOnClickListener {
                PlayTubeSettingsSheet.show(
                    this@MainActivity,
                    onSettingsChanged = {
                        val q = AppPrefs.getQuality(this@MainActivity)
                        val ms = AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L
                        playerWebView.evaluateJavascript("window.__ptPrefQuality='$q';window.__ptSleepMs=$ms;window.__ptLastAppliedVid='';", null)
                    },
                    onOpenVideo = { url -> openVideoInPlayer(url) }
                )
            }
        }
        topBar.addView(btnSearch)
        topBar.addView(btnSettings)
        contentCol.addView(topBar)

        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipList.forEach { name ->
            val tv = TextView(this).apply {
                text = name
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    currentSearchQuery = ""
                    loadChip(name)
                }
            }
            chipViews[name] = tv
            chipsRow.addView(tv)
        }
        chipScroll.addView(chipsRow)
        contentCol.addView(chipScroll)

        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setColorSchemeColors(Color.RED, Color.WHITE)
            setProgressBackgroundColorSchemeColor(Color.parseColor("#202026"))
        }

        val feedBox = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        videoAdapter = VideoFeedAdapter { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}")
        }

        feedRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = videoAdapter
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(72))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        statusLabel = TextView(this).apply {
            text = "Loading..."
            textSize = 14f
            setTextColor(Color.parseColor("#AAAAAA"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        feedBox.addView(feedRecycler)
        feedBox.addView(statusLabel)
        swipeRefresh.addView(feedBox)
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> feedRecycler.canScrollVertically(-1) }
        feedRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoadingMore || nextContinuation.isNullOrBlank()) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val total = lm.itemCount
                if (total > 0 && lm.findLastVisibleItemPosition() >= total - 5) loadMoreVideos()
            }
        })
        swipeRefresh.setOnRefreshListener {
            if (currentSearchQuery.isNotBlank()) runNativeSearch(currentSearchQuery)
            else loadChip(activeChip)
        }
        contentCol.addView(swipeRefresh)
        nativeShell.addView(contentCol)

        val bottomBarWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        }
        bottomBarWrap.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EB121218"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58))
        }

        fun makeNavTab(label: String, onClick: () -> Unit): Triple<LinearLayout, ImageView, TextView> {
            val iconView = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            }
            val textView = TextView(this).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(2)
                }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                addView(iconView)
                addView(textView)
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
            if (currentSearchQuery.isNotBlank()) {
                currentSearchQuery = ""
                loadChip("All")
            } else {
                feedRecycler.smoothScrollToPosition(0)
            }
        }
        navHomeIcon = hIcon
        navHomeLabel = hLbl

        val (shortsTab, sIcon, sLbl) = makeNavTab("Shorts") {
            closeSearchOverlay()
            updateNavTabs("shorts")
            openVideoInPlayer("https://m.youtube.com/shorts/")
        }
        navShortsIcon = sIcon
        navShortsLabel = sLbl

        bottomBar.addView(homeTab)
        bottomBar.addView(shortsTab)
        bottomBarWrap.addView(bottomBar)
        nativeShell.addView(bottomBarWrap)
        rootContainer.addView(nativeShell)
    }

    private fun updateNavTabs(tab: String) {
        activeTab = tab
        val homeActive = (tab == "home")
        val shortsActive = (tab == "shorts")
        navHomeIcon.setImageDrawable(AppIcons.home(dp(23), homeActive, if (homeActive) Color.WHITE else Color.parseColor("#9A9AA6")))
        navHomeLabel.setTextColor(if (homeActive) Color.WHITE else Color.parseColor("#9A9AA6"))
        navHomeLabel.setTypeface(null, if (homeActive) Typeface.BOLD else Typeface.NORMAL)

        navShortsIcon.setImageDrawable(AppIcons.shorts(dp(23), shortsActive, if (shortsActive) Color.WHITE else Color.parseColor("#9A9AA6")))
        navShortsLabel.setTextColor(if (shortsActive) Color.WHITE else Color.parseColor("#9A9AA6"))
        navShortsLabel.setTypeface(null, if (shortsActive) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun buildNativeSearchOverlay() {
        searchOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            elevation = dp(20).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val searchTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#16161C"))
            setPadding(dp(8), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
        }

        val btnBack = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.back(dp(22)))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { closeSearchOverlay() }
        }

        searchInput = EditText(this).apply {
            hint = "Search YouTube"
            setHintTextColor(Color.parseColor("#888894"))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#25252E"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(6)
            }
            setOnEditorActionListener { _, actionId, ev ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)
                ) {
                    submitSearch(text.toString())
                    true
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
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(18), Color.parseColor("#CCCCCC")))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { searchInput.setText("") }
        }

        val btnGo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.search(dp(20)))
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { submitSearch(searchInput.text.toString()) }
        }

        searchTop.addView(btnBack)
        searchTop.addView(searchInput)
        searchTop.addView(searchClearX)
        searchTop.addView(btnGo)
        searchOverlay.addView(searchTop)

        swipeHint = TextView(this).apply {
            text = "Swipe left or right on history to delete permanently"
            textSize = 11f
            setTextColor(Color.parseColor("#787886"))
            setPadding(dp(16), dp(6), dp(16), dp(6))
            visibility = View.GONE
        }
        searchOverlay.addView(swipeHint)

        searchAdapter = SearchSuggestionAdapter(
            onSelect = { submitSearch(it) },
            onFill = {
                searchInput.setText(it)
                searchInput.setSelection(it.length)
            }
        )

        searchRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = searchAdapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val redPaint = Paint().apply { color = Color.parseColor("#DC2626") }
        val trashIcon = AppIcons.trash(dp(20), Color.WHITE)
        val iconSize = dp(20)
        val iconMargin = dp(20)
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val pos = vh.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || !searchAdapter.isHistoryAt(pos)) return 0
                return super.getSwipeDirs(rv, vh)
            }

            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false

            override fun onChildDraw(
                c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                val v = vh.itemView
                if (dX != 0f) {
                    val ratio = (abs(dX) / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    redPaint.alpha = (ratio * 225).toInt().coerceIn(50, 235)
                    val cy = (v.top + v.bottom) / 2
                    val top = cy - iconSize / 2
                    val bot = cy + iconSize / 2
                    if (dX > 0) {
                        c.drawRect(v.left.toFloat(), v.top.toFloat(), v.left + dX, v.bottom.toFloat(), redPaint)
                        if (dX > iconMargin + iconSize) {
                            trashIcon.setBounds(v.left + iconMargin, top, v.left + iconMargin + iconSize, bot)
                            trashIcon.draw(c)
                        }
                    } else {
                        c.drawRect(v.right + dX, v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat(), redPaint)
                        if (-dX > iconMargin + iconSize) {
                            trashIcon.setBounds(v.right - iconMargin - iconSize, top, v.right - iconMargin, bot)
                            trashIcon.draw(c)
                        }
                    }
                    v.alpha = (1f - ratio * 0.45f).coerceIn(0.35f, 1f)
                }
                super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.alpha = 1f
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.bindingAdapterPosition
                val item = searchAdapter.getItemAt(pos) ?: return
                SearchHistoryStore.remove(this@MainActivity, item.text)
                searchAdapter.removeAt(pos)
                if (SearchHistoryStore.getAll(this@MainActivity).isEmpty()) swipeHint.visibility = View.GONE
            }
        }).attachToRecyclerView(searchRecycler)

        searchOverlay.addView(searchRecycler)
        rootContainer.addView(searchOverlay)
    }

    private fun openSearchOverlay() {
        searchOverlay.visibility = View.VISIBLE
        searchOverlay.bringToFront()
        searchInput.setText(currentSearchQuery)
        searchInput.setSelection(searchInput.text.length)
        refreshSearchList(searchInput.text.toString())
        searchInput.post {
            searchInput.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeSearchOverlay() {
        if (searchOverlay.visibility != View.VISIBLE) return
        searchOverlay.visibility = View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    private fun refreshSearchList(query: String) {
        val q = query.trim()
        val history = SearchHistoryStore.getAll(this)
        val matchedHistory = if (q.isEmpty()) history else history.filter { it.contains(q, ignoreCase = true) }
        swipeHint.visibility = if (matchedHistory.isNotEmpty()) View.VISIBLE else View.GONE
        val baseRows = matchedHistory.map { SearchRow(it, true) }
        searchAdapter.submit(baseRows)

        suggestRunnable?.let { mainHandler.removeCallbacks(it) }
        if (q.isEmpty()) return
        val r = Runnable {
            NativeYouTubeApi.fetchSuggestions(q) { sugg ->
                if (searchInput.text.toString().trim() != q) return@fetchSuggestions
                val histSet = matchedHistory.map { it.lowercase(Locale.US) }.toHashSet()
                val merged = baseRows + sugg.filter { !histSet.contains(it.lowercase(Locale.US)) }.map { SearchRow(it, false) }
                searchAdapter.submit(merged)
            }
        }
        suggestRunnable = r
        mainHandler.postDelayed(r, 220L)
    }

    private fun submitSearch(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        SearchHistoryStore.add(this, q)
        currentSearchQuery = q
        closeSearchOverlay()
        runNativeSearch(q)
    }

    private fun updateChipStyles() {
        chipViews.forEach { (name, tv) ->
            val selected = (currentSearchQuery.isBlank() && name == activeChip)
            tv.setTextColor(if (selected) Color.parseColor("#0F0F0F") else Color.parseColor("#F1F1F1"))
            tv.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                if (selected) setColor(Color.WHITE)
                else {
                    setColor(Color.parseColor("#1FFFFFFF"))
                    setStroke(dp(1), Color.parseColor("#24FFFFFF"))
                }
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
                isLoadingMore = false
                nextContinuation = page.continuation
                if (page.items.isNotEmpty()) videoAdapter.append(page.items)
            }
        }
    }

    private fun loadChip(name: String) {
        activeChip = name
        topTitle.text = "PlayTube"
        updateChipStyles()
        swipeRefresh.isRefreshing = true
        statusLabel.visibility = View.GONE
        nextContinuation = null
        isLoadingMore = false
        val reqId = ++feedRequestId
        val onDone: (FeedPage) -> Unit = { page ->
            if (reqId == feedRequestId) {
                swipeRefresh.isRefreshing = false
                nextContinuation = page.continuation
                nextEndpoint = page.endpoint
                videoAdapter.submit(page.items)
                feedRecycler.scrollToPosition(0)
                statusLabel.text = if (page.items.isEmpty()) "No videos loaded. Pull to refresh." else ""
                statusLabel.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
        if (name == "All") NativeYouTubeApi.fetchHome(this, onDone)
        else NativeYouTubeApi.search(name, onDone)
    }

    private fun runNativeSearch(query: String) {
        topTitle.text = query
        updateChipStyles()
        swipeRefresh.isRefreshing = true
        statusLabel.visibility = View.GONE
        nextContinuation = null
        isLoadingMore = false
        val reqId = ++feedRequestId
        NativeYouTubeApi.search(query) { page ->
            if (reqId == feedRequestId) {
                swipeRefresh.isRefreshing = false
                nextContinuation = page.continuation
                nextEndpoint = page.endpoint
                videoAdapter.submit(page.items)
                feedRecycler.scrollToPosition(0)
                statusLabel.text = if (page.items.isEmpty()) "No results found." else ""
                statusLabel.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }


    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildPlayerUi() {
        playerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = if (isPopupMode) dp(16).toFloat() else 0f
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
                fun onVideoState(
                    videoId: String, title: String, channel: String,
                    playing: Boolean, posMs: Long, durMs: Long
                ) {
                    PlayBridge.update(videoId, title, channel, playing, posMs, durMs)
                    if (videoId.length == 11 && videoId != lastSavedHistId && title.isNotBlank() && title != "PlayTube") { lastSavedHistId = videoId; AppPrefs.addWatchHistory(this@MainActivity, videoId, title, channel) }
                    runOnUiThread {
                        btnPopupPlayPause.setImageDrawable(
                            if (playing) AppIcons.pause(dp(18)) else AppIcons.play(dp(18))
                        )
                        updatePopupProgress(posMs, durMs)
                        if (playing && isPlayerVisible && !PlayBridge.serviceRunning) {
                            startBackgroundService()
                        }
                    }
                }
            }, "PlayTubeBridge")

            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (isPopupMode) expandFromPopup()
                    if (customFullscreenView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customFullscreenView = view
                    customViewCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    fullscreenContainer.removeAllViews()
                    fullscreenContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    fullscreenContainer.visibility = View.VISIBLE
                    fullscreenContainer.bringToFront()
                    fsGestures?.reset()
                    fsGestures?.attachHud(fullscreenContainer)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                    keepVideoPlayingAfterRotate()
                }

                override fun onHideCustomView() = exitFullscreen()
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url?.toString().orEmpty()
                    if (isAdOrTrackerUrl(u)) return emptyResponse()
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    return isBlockedUrl(request?.url?.toString().orEmpty())
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    view?.evaluateJavascript(buildPlayerJs(), null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(buildPlayerJs(), null)
                }
            }

            var downY = 0f; var downX = 0f; var trackSwipe = false
            setOnTouchListener { _, ev ->
                val inShorts = url.orEmpty().contains("/shorts/")
                if (!isPopupMode && customFullscreenView == null && !inShorts) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY; downX = ev.rawX
                            trackSwipe = ev.y < dp(260)
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (trackSwipe) {
                                val dy = ev.rawY - downY
                                val dx = abs(ev.rawX - downX)
                                if (dy > dp(75) && dy > dx * 1.4f) {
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

        popupOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        fun makeCircleIconBtn(icon: android.graphics.drawable.Drawable, gravity: Int, onClick: () -> Unit): ImageView =
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(icon)
                background = GradientDrawable().apply {
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#AA000000"))
                }
                layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), gravity).apply {
                    setMargins(dp(8), dp(8), dp(8), dp(8))
                }
                setOnClickListener { onClick() }
            }

        btnPopupPlayPause = makeCircleIconBtn(AppIcons.pause(dp(18)), Gravity.TOP or Gravity.START) {
            executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
        }
        val btnClose = makeCircleIconBtn(AppIcons.close(dp(16)), Gravity.TOP or Gravity.END) { closePlayer() }

        val progressTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#55FFFFFF"))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
        }
        popupProgressFill = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF0000"))
            pivotX = 0f
            scaleX = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        progressTrack.addView(popupProgressFill)
        popupOverlay.addView(btnPopupPlayPause)
        popupOverlay.addView(btnClose)
        popupOverlay.addView(progressTrack)

        var dX = 0f; var dY = 0f; var sx = 0f; var sy = 0f; var moved = false
        popupOverlay.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = playerContainer.x - ev.rawX; dY = playerContainer.y - ev.rawY
                    sx = ev.rawX; sy = ev.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - sx) > dp(6) || abs(ev.rawY - sy) > dp(6)) moved = true
                    val maxX = (rootContainer.width - playerContainer.width).toFloat().coerceAtLeast(0f)
                    val maxY = (rootContainer.height - playerContainer.height).toFloat().coerceAtLeast(0f)
                    playerContainer.x = (ev.rawX + dX).coerceIn(dp(6).toFloat(), (maxX - dp(6)).coerceAtLeast(0f))
                    playerContainer.y = (ev.rawY + dY).coerceIn(dp(6).toFloat(), (maxY - dp(6)).coerceAtLeast(0f))
                }
                MotionEvent.ACTION_UP -> if (!moved) expandFromPopup()
            }
            true
        }

        playerContainer.addView(popupOverlay)
        rootContainer.addView(playerContainer)

        fullscreenContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            elevation = dp(24).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        rootContainer.addView(fullscreenContainer)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitFullscreen()
                    searchOverlay.visibility == View.VISIBLE -> closeSearchOverlay()
                    isPlayerVisible && !isPopupMode -> {
                        val curUrl = playerWebView.url.orEmpty()
                        if (curUrl.contains("/shorts/")) {
                            val hist = playerWebView.copyBackForwardList()
                            val prevUrl = if (hist.currentIndex > 0) hist.getItemAtIndex(hist.currentIndex - 1).url.orEmpty() else ""
                            if (prevUrl.contains("/watch")) {
                                playerWebView.evaluateJavascript("try{sessionStorage.setItem('pt_need_resume','1');}catch(e){}", null)
                                playerWebView.goBack()
                            } else closePlayer()
                        } else enterInAppPopup()
                    }
                    currentSearchQuery.isNotBlank() -> {
                        currentSearchQuery = ""
                        loadChip(activeChip)
                    }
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
        if (isPlayerVisible) keepVideoPlayingAfterRotate()
    }

    private fun keepVideoPlayingAfterRotate() {
        val js = "(function(){window.__ptKeepPlayingUntil=Date.now()+3500;var v=document.querySelector('video');if(v&&!v.ended){try{v.muted=false;v.playbackRate=1.0;}catch(e){}if(v.paused){v.play().catch(function(){});}}})();"
        playerWebView.evaluateJavascript(js, null)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 220L)
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(js, null) }, 650L)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPlayerWebView(): WebView = object : WebView(this) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        }
    }.apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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

    private fun openVideoInPlayer(url: String) {
        if (customFullscreenView != null) exitFullscreen()
        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        isPlayerVisible = true
        expandFromPopup()
        playerContainer.visibility = View.VISIBLE
        playerContainer.elevation = dp(14).toFloat()
        playerContainer.bringToFront()
        playerWebView.onResume()
        playerWebView.loadUrl(fullUrl)
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (customFullscreenView != null) exitFullscreen()
        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true
        updateNavTabs("home")
        val popW = dp(216); val popH = dp(122)
        playerContainer.layoutParams = FrameLayout.LayoutParams(popW, popH)
        playerContainer.x = (rootContainer.width - popW - dp(10)).toFloat().coerceAtLeast(0f)
        playerContainer.y = (rootContainer.height - popH - dp(68)).toFloat().coerceAtLeast(0f)
        playerContainer.invalidateOutline()
        btnPopupPlayPause.setImageDrawable(if (wasPlaying) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
        popupOverlay.visibility = View.VISIBLE
        popupOverlay.bringToFront()
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)
        playerWebView.evaluateJavascript(
            "(function(){window.__ptPopupLockUntil=Date.now()+2500;document.documentElement.classList.add('pt-popup-mode');window.scrollTo(0,0);})();",
            null
        )
        if (wasPlaying) {
            playerWebView.postDelayed({
                playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&v.paused&&!v.ended)v.play().catch(function(){});})();", null)
            }, 350L)
        }
    }

    private fun expandFromPopup() {
        isPopupMode = false
        popupOverlay.visibility = View.GONE
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        val resetJs = "(function(){document.documentElement.classList.remove('pt-popup-mode');var v=document.querySelector('video');if(v){v.style.width='100%';v.style.height='100%';v.style.left='0px';v.style.top='0px';}window.scrollTo(0,0);window.dispatchEvent(new Event('resize'));})();"
        playerWebView.evaluateJavascript(resetJs, null)
        playerContainer.requestLayout()
        playerWebView.requestLayout()
        playerWebView.postDelayed({ playerWebView.evaluateJavascript(resetJs, null) }, 160L)
    }

    private fun closePlayer() {
        if (customFullscreenView != null) exitFullscreen()
        isPlayerVisible = false
        isPopupMode = false
        updateNavTabs("home")
        popupOverlay.visibility = View.GONE
        playerContainer.visibility = View.GONE
        playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})();", null)
        playerWebView.loadUrl("about:blank")
        PlayBridge.serviceRunning = false
        PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
        try { stopService(Intent(this, BackgroundPlayService::class.java)) } catch (_: Exception) {}
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "STOP" -> closePlayer()
            "PLAY" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.muted=false;v.play().catch(function(){});}})();", null)
            "PAUSE" -> playerWebView.evaluateJavascript("(function(){window.__ptKeepPlayingUntil=0;window.__ptPopupLockUntil=0;var v=document.querySelector('video');if(v){v.pause();}})();", null)
            "NEXT" -> playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();", null)
            "PREV" -> playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-prev-button, button[aria-label*=\"Previous\"]');if(b){b.click();}else{var v=document.querySelector('video');if(v){v.currentTime=0;}}})();", null)
            "SEEK" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=${argMs / 1000.0};}})();", null)
            "FWD" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.min(v.duration,v.currentTime+10);}})();", null)
            "REW" -> playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10);}})();", null)
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    private fun startBackgroundService() {
        try {
            val i = Intent(this, BackgroundPlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, i)
            else startService(i)
            PlayBridge.serviceRunning = true
        } catch (_: Exception) {}
    }

    private fun exitFullscreen() {
        fullscreenContainer.removeAllViews()
        fullscreenContainer.visibility = View.GONE
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        playerWebView.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, 400L)
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        keepVideoPlayingAfterRotate()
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
            } catch(e) {}
            try {
                var origPause = HTMLMediaElement.prototype.pause;
                HTMLMediaElement.prototype.pause = function() {
                    if (window.__ptPopupLockUntil && Date.now() < window.__ptPopupLockUntil) return;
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
            function injectCss() {
                if (!document.head || document.getElementById('pt-player-css')) return;
                var s = document.createElement('style');
                s.id = 'pt-player-css';
                s.textContent =
                    'html { --ytm-header-height: 0px !important; }' +
                    'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, .sticky-player-spacer, ytm-pivot-bar-renderer, ytm-app-banner, .open-app-button, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer, ad-slot-renderer, .ad-showing .ytp-ad-overlay-container, .ytp-ad-module { display: none !important; height: 0 !important; }' +
                    'body, ytm-app, .page-container, ytm-watch, #player-container-id, .player-container { top: 0 !important; margin-top: 0 !important; padding-top: 0 !important; }' +
                    'ytm-video-with-context-renderer .media-item-thumbnail-container { border-radius: 12px !important; overflow: hidden !important; }' +
                    'html.pt-zoom-fill .html5-video-container { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; }' +
                    'html.pt-zoom-fill video, html.pt-zoom-fill .html5-main-video { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; max-width: none !important; max-height: none !important; }' +
                    'html.pt-popup-mode, html.pt-popup-mode body, html.pt-popup-mode ytm-app { overflow: hidden !important; background: #000 !important; width: 100vw !important; height: 100vh !important; }' +
                    'html.pt-popup-mode .watch-below-the-player, html.pt-popup-mode ytm-single-column-watch-next-results-renderer, html.pt-popup-mode #player-control-overlay, html.pt-popup-mode .player-controls-content, html.pt-popup-mode .player-controls-background, html.pt-popup-mode .player-controls-top, html.pt-popup-mode .ytp-chrome-top, html.pt-popup-mode .ytp-chrome-bottom, html.pt-popup-mode .ytp-spinner { display: none !important; opacity: 0 !important; }' +
                    'html.pt-popup-mode #player-container-id, html.pt-popup-mode #player, html.pt-popup-mode .html5-video-player, html.pt-popup-mode .html5-video-container { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; z-index: 9999 !important; background: #000 !important; }' +
                    'html.pt-popup-mode video { position: fixed !important; top: 0 !important; left: 0 !important; width: 100vw !important; height: 100vh !important; object-fit: cover !important; }';
                document.head.appendChild(s);
            }
            injectCss();
            document.addEventListener('DOMContentLoaded', injectCss);

            // Hold-for-2x Speed (like official YouTube)
            var holdTimer = null, holdActive = false, prevRate = 1.0, hx = 0, hy = 0;
            function show2xBadge(show) {
                var b = document.getElementById('pt-2x-badge');
                if (show) {
                    if (!b && document.body) {
                        b = document.createElement('div');
                        b.id = 'pt-2x-badge';
                        b.textContent = '2x ⏩';
                        b.style.cssText = 'position:fixed;top:16px;left:50%;transform:translateX(-50%);z-index:999999;background:rgba(16,16,22,0.85);color:#fff;padding:6px 14px;border-radius:18px;font-size:13px;font-weight:700;pointer-events:none;border:1px solid rgba(255,255,255,0.2);';
                        document.body.appendChild(b);
                    }
                    if (b) b.style.display = 'block';
                } else if (b) {
                    b.style.display = 'none';
                }
            }
            document.addEventListener('touchstart', function(e) {
                if (!e.touches || e.touches.length !== 1 || document.documentElement.classList.contains('pt-popup-mode')) {
                    if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
                    return;
                }
                var t = e.target;
                if (t && t.closest && t.closest('button, a, input, .progress-bar-line, ytm-progress-bar')) return;
                var v = document.querySelector('video');
                if (!v || v.paused || v.ended) return;
                var r = v.getBoundingClientRect();
                hx = e.touches[0].clientX; hy = e.touches[0].clientY;
                if (hy < r.top || hy > r.bottom) return;
                holdTimer = setTimeout(function() {
                    if (v && !v.paused && !v.ended) {
                        holdActive = true;
                        prevRate = (v.playbackRate && v.playbackRate < 2.0) ? v.playbackRate : 1.0;
                        try { v.playbackRate = 2.0; } catch(ex) {}
                        show2xBadge(true);
                    }
                }, 480);
            }, { passive: true, capture: true });
            document.addEventListener('touchmove', function(e) {
                if (holdTimer && e.touches && e.touches.length === 1) {
                    if (Math.abs(e.touches[0].clientX - hx) > 16 || Math.abs(e.touches[0].clientY - hy) > 16) {
                        clearTimeout(holdTimer); holdTimer = null;
                    }
                }
            }, { passive: true, capture: true });
            function endHold() {
                if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
                if (holdActive) {
                    holdActive = false;
                    var v = document.querySelector('video');
                    if (v) try { v.playbackRate = prevRate || 1.0; } catch(ex) {}
                    show2xBadge(false);
                    window.__ptBlockTapUntil = Date.now() + 260;
                }
            }
            document.addEventListener('touchend', endHold, { passive: true, capture: true });
            document.addEventListener('touchcancel', endHold, { passive: true, capture: true });
            document.addEventListener('click', function(e) {
                if (window.__ptBlockTapUntil && Date.now() < window.__ptBlockTapUntil) {
                    e.preventDefault(); e.stopImmediatePropagation();
                }
            }, true);

            function safePlay(v, p) {
                try {
                    if (p && typeof p.playVideo === 'function') p.playVideo();
                    if (v && v.paused && !v.ended) v.play().catch(function(){});
                } catch(e) {}
            }
            function unmuteVideo(v, p) {
                if (!v) return;
                try {
                    if (v.muted) v.muted = false;
                    if (v.volume === 0) v.volume = 1.0;
                    if (p && typeof p.unMute === 'function') p.unMute();
                    if (p && typeof p.setVolume === 'function') p.setVolume(100);
                } catch(e) {}
            }
            var wasAd = false, lastSync = 0, lastUnmuteClick = 0;
            function applyQualityOnce(p, vid) {
                var q = window.__ptPrefQuality || 'tiny';
                if (!p || !vid || q === 'auto' || window.__ptLastAppliedVid === vid) return;
                try { if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(q); window.__ptLastAppliedVid = vid; } catch(e) {}
            }
            function hookVideo(v) {
                if (!v || v.__ptFast) return;
                v.__ptFast = true;
                v.addEventListener('play', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    unmuteVideo(v, p);
                });
                v.addEventListener('pause', function() {
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    if (!isAd && !v.ended && Date.now() < (window.__ptKeepPlayingUntil || 0)) {
                        setTimeout(function() { if (v.paused && !v.ended) { unmuteVideo(v, p); safePlay(v, p); } }, 150);
                    }
                });
                v.addEventListener('loadedmetadata', function() {
                    var p = document.querySelector('#movie_player, .html5-video-player');
                    unmuteVideo(v, p);
                    if (location.pathname.indexOf('/shorts/') === 0) return;
                    var isAd = p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
                    var vid = '';
                    try { vid = new URL(location.href).searchParams.get('v') || ''; } catch(e) {}
                    if (!isAd) {
                        applyQualityOnce(p, vid);
                        if (v.paused && !v.ended) safePlay(v, p);
                    }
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
                            try { v.playbackRate = 1.0; unmuteVideo(v, p); if (v.paused && !v.ended) safePlay(v, p); } catch(e) {}
                        } else {
                            if (v.playbackRate >= 8.0) try { v.playbackRate = 1.0; } catch(e) {}
                            if (v.muted) unmuteVideo(v, p);
                        }
                        // Fix stuck Play icon & controls overlay while video is actually playing
                        if (!v.paused && !v.ended && v.readyState >= 2) {
                            if (p && p.classList.contains('paused-mode')) {
                                p.classList.remove('paused-mode');
                                p.classList.add('playing-mode');
                                try { if (typeof p.playVideo === 'function') p.playVideo(); } catch(e) {}
                            }
                            if (Date.now() - (window.__ptLastTouch || 0) > 3400) {
                                var ov = document.querySelector('#player-control-overlay');
                                if (ov && ov.classList.contains('fadein')) ov.classList.remove('fadein');
                            }
                        }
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
                            if (Date.now() - window.__pt5hStart >= limitMs) { window.__pt5hStart = 0; v.pause(); }
                        } else { window.__pt5hStart = 0; }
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
                        var cEl = document.querySelector('.slim-owner-channel-name, ytm-slim-owner-renderer .yt-core-attributed-string');
                        var title = tEl ? tEl.innerText.trim() : document.title.replace(' - YouTube', '').trim();
                        var ch = cEl ? cEl.innerText.trim() : 'YouTube';
                        PlayTubeBridge.onVideoState(vid, title || 'PlayTube', ch || 'YouTube', playing, Math.floor((v2.currentTime || 0) * 1000), Math.floor((isFinite(v2.duration) ? v2.duration : 0) * 1000));
                        if (location.pathname === '/watch' && vid) {
                            try {
                                if (sessionStorage.getItem('pt_need_resume') === '1' && sessionStorage.getItem('pt_resume_vid') === vid) {
                                    var st = parseFloat(sessionStorage.getItem('pt_resume_time') || '0');
                                    if (st > 2 && v2.readyState >= 1) {
                                        sessionStorage.removeItem('pt_need_resume');
                                        if (Math.abs(v2.currentTime - st) > 2) v2.currentTime = st;
                                        if (v2.paused && !v2.ended) safePlay(v2, p);
                                    }
                                } else if (v2.currentTime > 2) {
                                    sessionStorage.setItem('pt_resume_vid', vid);
                                    sessionStorage.setItem('pt_resume_time', String(v2.currentTime));
                                }
                            } catch(e) {}
                        }
                    }
                }
            }, 650);
        })();
        """.trimIndent()
    }

    override fun onDestroy() {
        PlayBridge.commandListener = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
