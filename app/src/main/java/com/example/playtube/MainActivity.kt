package com.example.playtube
import androidx.core.view.ViewCompat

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
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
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
import android.widget.SeekBar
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
import kotlin.math.min
import kotlin.random.Random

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

    companion object {
        private const val ACTION_PIP_PREV = "com.example.playtube.PIP_PREV"
        private const val ACTION_PIP_PLAY_PAUSE = "com.example.playtube.PIP_PLAY_PAUSE"
        private const val ACTION_PIP_NEXT = "com.example.playtube.PIP_NEXT"
    }

    private lateinit var rootContainer: FrameLayout
    private lateinit var nativeShell: FrameLayout
    private lateinit var browseHeaderBox: LinearLayout
    private lateinit var topBar: GlassBlurLinearLayout
    private lateinit var topTitle: TextView
    private lateinit var btnNowPlayingBg: ImageView
    private lateinit var btnExitSearch: ImageView
    private lateinit var btnFavorites: ImageView
    private lateinit var btnTempUpdate: TempUpdateBadgeButton
    private lateinit var btnSearch: ImageView
    private lateinit var btnSettings: ImageView
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var chipsRow: LinearLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var feedRecycler: RecyclerView
    private lateinit var feedShimmer: PremiumShimmerView
    private lateinit var videoAdapter: VideoFeedAdapter
    private lateinit var statusLabel: TextView
    private lateinit var bottomPill: LinearLayout
    private lateinit var navHomeTab: LinearLayout
    private lateinit var navMusicTab: LinearLayout
    private lateinit var navDownloadTab: LinearLayout
    private lateinit var navHomeIcon: ImageView
    private lateinit var navHomeLabel: TextView
    private lateinit var navMusicIcon: ImageView
    private lateinit var navMusicLabel: TextView
    private lateinit var navDownloadIcon: ImageView
    private lateinit var navDownloadLabel: TextView
    private lateinit var downloadHubPanel: DownloadHubPanelView
    private lateinit var nativeVideoControls: NativeVideoControlsOverlay
    private lateinit var skeletonFeedView: SkeletonFeedView
    private val watchDlProgressListener: () -> Unit = { updateWatchDownloadRing() }
    private lateinit var localMusicPanel: LocalMusicPanelView
    private lateinit var localMiniBar: GlassBlurLinearLayout
    private lateinit var localMiniArt: ImageView
    private lateinit var localMiniTitle: TextView
    private lateinit var localMiniArtist: TextView
    private lateinit var localMiniPlayPause: ImageView
    private lateinit var localMiniNext: ImageView
    private lateinit var localMiniClose: ImageView
    private lateinit var localMiniShadow: View
    private lateinit var localMiniProgress: View

    private lateinit var searchOverlay: LinearLayout
    private lateinit var searchTopBar: LinearLayout
    private lateinit var btnSearchBack: ImageView
    private lateinit var searchInput: EditText
    private lateinit var searchClearX: ImageView
    private lateinit var btnSearchGo: ImageView
    private lateinit var searchSuggestionsBox: LinearLayout
    private lateinit var searchPreviewLabel: TextView
    private lateinit var searchPreviewShimmer: PremiumShimmerView
    private lateinit var searchPreviewRecycler: RecyclerView
    private lateinit var searchPreviewAdapter: VideoFeedAdapter

    private lateinit var playerContainer: PlayerHostLayout
    private lateinit var playerWebView: WebView
    private lateinit var playerPulseLoader: LiquidGlassVideoLoaderView
    private lateinit var watchDetailsPanel: FrameLayout
    private lateinit var watchHeaderBox: LinearLayout
    private lateinit var btnExpandWatchHeader: GlassBlurLinearLayout
    private lateinit var btnExpandWatchLabel: TextView
    private lateinit var btnExpandWatchIcon: ImageView
    private var watchHeaderVisible = true
    private var watchExpandPillVisible = false
    private var watchHeaderPinnedOpen = false
    private var lastCutoutEnable: Boolean? = null
    private var lastStatusLight: Boolean? = null
    private lateinit var watchAmbientGlow: View
    private lateinit var watchMetaCard: GlassBlurLinearLayout
    private lateinit var watchAvatarBox: FrameLayout
    private lateinit var watchAvatarLetter: TextView
    private lateinit var watchAvatarImg: ImageView
    private lateinit var watchTitleView: TextView
    private lateinit var watchChannelView: TextView
    private lateinit var watchDescView: TextView
    private lateinit var btnWatchSettings: ImageView
    private lateinit var btnWatchMinimize: ImageView
    private lateinit var btnWatchDownload: CircularDownloadButton
    private lateinit var btnWatchMusic: ImageView
    private lateinit var btnWatchShare: ImageView
    private lateinit var pillMusicMode: IconPillButton
    private lateinit var pillDownload: IconPillButton
    private lateinit var pillFavorite: IconPillButton
    private lateinit var pillEq: IconPillButton
    private lateinit var pillShuffle: IconPillButton
    private lateinit var pillRepeat: IconPillButton
    private lateinit var pillAutoplay: IconPillButton
    private lateinit var pillSleep: IconPillButton
    private lateinit var watchUpNextLabel: TextView
    private lateinit var watchRelatedRecycler: RecyclerView
    private lateinit var watchRelatedAdapter: VideoFeedAdapter

    private lateinit var musicModeView: MusicModeView
    private lateinit var btnFsLock: ImageView
    private lateinit var fsLockShield: FrameLayout
    private lateinit var fsUnlockPill: IconPillButton

    private lateinit var popupOverlay: FrameLayout
    private lateinit var btnPopupPlayPause: ImageView
    private lateinit var popupProgressFill: View
    private lateinit var popupDockTab: ImageView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var waterRippleOverlay: GeminiSparkleOverlayView

    private var isNativeFullscreen = false
    private var isFsScreenLocked = false
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fsGestures: FullscreenGestureController? = null
    private var orientationListener: OrientationEventListener? = null
    private var lastFsToggleMs = 0L
    private var fsEnteredByManual = false
    private var sawPhysicalLandInManualFs = false
    private var browseBarsVisible = true
    private var sysTopInset = 0
    private var sysBotInset = 0
    private var sysRightInset = 0
    private var lastRootW = -1
    private var lastRootH = -1

    private var isMusicMode = false
    private var returnToMusicOnExpand = false
    private var isShuffleEnabled = false
    private var repeatMode = RepeatMode.OFF
    private var isAutoPlayEnabled = true
    private var captionsActiveNow = false
    private var captionReqGen = 0
    private var pendingSeekVid = ""
    private var pendingSeekTargetMs = -1L

    private var currentWatchVid = ""
    private val autoResumedVids = HashSet<String>()
    private var lastProgressSaveMs = 0L
    private var expectedWatchVid = ""
    private var videoSwitchUntilMs = 0L
    private var currentWatchTitle = ""
    private var currentWatchItem: VideoItem? = null
    private var relatedReqId = 0
    private val currentRelatedItems = mutableListOf<VideoItem>()
    private val sessionHistory = ArrayDeque<VideoItem>()
    private val playQueue = mutableListOf<VideoItem>()
    private var btnWatchQueue: TextView? = null

    private var isPlayerVisible = false
    private var isPopupMode = false
    private var isHiddenBgAudio = false
    private var isPlayingLocalAudio = false
    private var isLocalMiniHidden = false
    private val localPlaylist = mutableListOf<LocalSong>()
    private var localCurrentIdx = -1
    private val capturedStreamUrls = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var nativeSleepRunnable: Runnable? = null
    private val localNextQueue = kotlin.collections.ArrayDeque<LocalSong>()
    private var resumeLocalAfterYtQueue = false
    private var savedLocalResumeIdx = -1
    private var savedLocalWasMusicMode = true
    private var prefetchRunnable: Runnable? = null
    private val REQ_DELETE_LOCAL_SONG = 4412
    private var pendingDeleteSong: LocalSong? = null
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
    private var userPullRefreshing = false
    private val refreshSafetyRunnable = Runnable {
        userPullRefreshing = false
        if (::swipeRefresh.isInitialized) swipeRefresh.isRefreshing = false
    }
    private val loadedFeedIds = HashSet<String>()
    private var infinitePageStep = 0
    private var loadMoreStartedAtMs = 0L
    private var liveSearchPreviewReqId = 0

    private val chipList = listOf("All", "Watch Later", "Music", "Mixes", "Gujarati", "Trending", "Live", "Gaming", "News")
    private val chipViews = LinkedHashMap<String, TextView>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var suggestRunnable: Runnable? = null
    private var previewRunnable: Runnable? = null
    private var loaderHideRunnable: Runnable? = null
    private var lockDimRunnable: Runnable? = null
    private var unlockHideRunnable: Runnable? = null

    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (isPlayingLocalAudio && LocalAudioPlayer.isPlaying()) {
                    LocalAudioPlayer.pause()
                    refreshMusicAndActionUi()
                } else if (isPlayerVisible && PlayBridge.isPlaying) {
                    executeMediaCommand("PAUSE", 0L)
                }
            }
        }
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PREV -> executeMediaCommand("PREV", 0L)
                ACTION_PIP_PLAY_PAUSE -> executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
                ACTION_PIP_NEXT -> executeMediaCommand("NEXT", 0L)
            }
        }
    }


    private fun tagButtonSounds() {
        if (::navHomeTab.isInitialized) TouchSoundEngine.tagSound(navHomeTab, TouchSoundEngine.SoundType.NAV_TAB)
        if (::navMusicTab.isInitialized) TouchSoundEngine.tagSound(navMusicTab, TouchSoundEngine.SoundType.NAV_TAB)
        if (::navDownloadTab.isInitialized) TouchSoundEngine.tagSound(navDownloadTab, TouchSoundEngine.SoundType.NAV_TAB)
        if (::btnFavorites.isInitialized) TouchSoundEngine.tagSound(btnFavorites, TouchSoundEngine.SoundType.HEART)
        if (::pillFavorite.isInitialized) TouchSoundEngine.tagSound(pillFavorite, TouchSoundEngine.SoundType.HEART)
        if (::btnWatchDownload.isInitialized) TouchSoundEngine.tagSound(btnWatchDownload, TouchSoundEngine.SoundType.DOWNLOAD)
        if (::pillDownload.isInitialized) TouchSoundEngine.tagSound(pillDownload, TouchSoundEngine.SoundType.DOWNLOAD)
        if (::btnTempUpdate.isInitialized) TouchSoundEngine.tagSound(btnTempUpdate, TouchSoundEngine.SoundType.DOWNLOAD)
        if (::btnWatchMusic.isInitialized) TouchSoundEngine.tagSound(btnWatchMusic, TouchSoundEngine.SoundType.PLAY_PAUSE)
        if (::pillMusicMode.isInitialized) TouchSoundEngine.tagSound(pillMusicMode, TouchSoundEngine.SoundType.PLAY_PAUSE)
        if (::localMiniPlayPause.isInitialized) TouchSoundEngine.tagSound(localMiniPlayPause, TouchSoundEngine.SoundType.PLAY_PAUSE)
        if (::btnPopupPlayPause.isInitialized) TouchSoundEngine.tagSound(btnPopupPlayPause, TouchSoundEngine.SoundType.PLAY_PAUSE)
        if (::localMiniNext.isInitialized) TouchSoundEngine.tagSound(localMiniNext, TouchSoundEngine.SoundType.SKIP)
        if (::pillShuffle.isInitialized) TouchSoundEngine.tagSound(pillShuffle, TouchSoundEngine.SoundType.SKIP)
        if (::pillRepeat.isInitialized) TouchSoundEngine.tagSound(pillRepeat, TouchSoundEngine.SoundType.SKIP)
        if (::localMiniClose.isInitialized) TouchSoundEngine.tagSound(localMiniClose, TouchSoundEngine.SoundType.TOGGLE_OFF)
        if (::btnExitSearch.isInitialized) TouchSoundEngine.tagSound(btnExitSearch, TouchSoundEngine.SoundType.TOGGLE_OFF)
        if (::searchClearX.isInitialized) TouchSoundEngine.tagSound(searchClearX, TouchSoundEngine.SoundType.TOGGLE_OFF)
        if (::btnSearchBack.isInitialized) TouchSoundEngine.tagSound(btnSearchBack, TouchSoundEngine.SoundType.TOGGLE_OFF)
        if (::btnWatchMinimize.isInitialized) TouchSoundEngine.tagSound(btnWatchMinimize, TouchSoundEngine.SoundType.TOGGLE_OFF)
        if (::btnSearch.isInitialized) TouchSoundEngine.tagSound(btnSearch, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::btnSettings.isInitialized) TouchSoundEngine.tagSound(btnSettings, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::btnWatchSettings.isInitialized) TouchSoundEngine.tagSound(btnWatchSettings, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::btnWatchShare.isInitialized) TouchSoundEngine.tagSound(btnWatchShare, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::pillEq.isInitialized) TouchSoundEngine.tagSound(pillEq, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::pillSleep.isInitialized) TouchSoundEngine.tagSound(pillSleep, TouchSoundEngine.SoundType.SHEET_OPEN)
        if (::pillAutoplay.isInitialized) TouchSoundEngine.tagSound(pillAutoplay, TouchSoundEngine.SoundType.TOGGLE_ON)
        chipViews.values.forEach { TouchSoundEngine.tagSound(it, TouchSoundEngine.SoundType.CHIP) }
    }

    private fun dp(v: Int): Int = AppTheme.dp(this, v)

    private fun parseDurationLabelMs(label: String?): Long {
        val clean = label?.trim().orEmpty()
        if (clean.isBlank() || !clean.contains(':')) return 0L
        val parts = clean.split(':').mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }
    private fun inAnyFullscreen(): Boolean = isNativeFullscreen || customFullscreenView != null
    private fun isLandscapeNow(cfg: Configuration = resources.configuration): Boolean {
        val inMultiWin = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode
        if (inMultiWin && ::rootContainer.isInitialized && rootContainer.width > 0 && rootContainer.height > 0) {
            return rootContainer.width > dp(520) && rootContainer.width > rootContainer.height * 1.15f
        }
        return cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
    }
    private fun isCurrentlyInPip(): Boolean = isInPipMode || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode)

    private fun isSystemAutoRotateEnabled(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    } catch (_: Exception) { true }

    private fun rootW(): Int = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
    private fun rootH(): Int = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels

    private fun portraitVideoHeight(): Int {
        val w = rootW()
        val h = rootH()
        val maxH = (h * 0.62f).toInt().coerceAtLeast(1)
        return ((w * 9) / 16).coerceIn(1, maxH)
    }

    private fun landscapeSplitVideoWidth(): Int = (rootW() * 0.58f).toInt().coerceAtLeast(1)

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPrefs.syncGlassCache(this)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        AudioOutputSheet.resetToDefault(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        isAutoPlayEnabled = MusicPrefs.isAutoPlayEnabled(this)
        SoundEffectsEngine.init(this)
        TouchSoundEngine.init(this)
        YtDlpEngine.warmup(this)
        setupLocalAudioCallbacks()
        DownloadProgressBus.addListener(watchDlProgressListener)
        BlockedContentStore.onChanged = {
            mainHandler.post {
                videoAdapter.removeBlocked(this@MainActivity)
                watchRelatedAdapter.removeBlocked(this@MainActivity)
                currentRelatedItems.removeAll { BlockedContentStore.isBlocked(this@MainActivity, it) }
            }
        }

        AppPermissionsManager.requestAllOnStartup(this)

        val pipFilter = IntentFilter().apply {
            addAction(ACTION_PIP_PREV)
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_NEXT)
        }
        ContextCompat.registerReceiver(this, pipActionReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, noisyAudioReceiver, IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)

        rootContainer = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        buildNativeBrowseUi()
        buildPlayerUi()
        buildNativeSearchOverlay()
        tagButtonSounds()

        waterRippleOverlay = GeminiSparkleOverlayView(this).apply {
            elevation = dp(32).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        waterRippleOverlay.elevation = dp(96).toFloat()
        waterRippleOverlay.translationZ = dp(96).toFloat()
        rootContainer.addView(waterRippleOverlay)

        setupBackNavigation()
        setupOrientationSensor()
        setContentView(rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val sb = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            val nb = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            if (!inAnyFullscreen() && !isCurrentlyInPip()) {
                val inMultiWin = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode
                sysTopInset = if (inMultiWin) sb.top else if (sb.top > 0) sb.top else 0
                sysBotInset = nb.bottom
                sysRightInset = sb.right
            }
            applySystemBarInsets()
            insets
        }
        ViewCompat.requestApplyInsets(rootContainer)

        rootContainer.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val nw = r - l
            val nh = b - t
            if (nw > 0 && nh > 0 && (nw != lastRootW || nh != lastRootH)) {
                lastRootW = nw
                lastRootH = nh
                if (!isCurrentlyInPip()) {
                    applyResponsiveWindowLayout(nw, nh)
                }
            }
            if (!isCurrentlyInPip() && isPlayerVisible) {
                val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
                if (!isPopupMode && !inAnyFullscreen() && !isMusicMode && !inShorts) {
                    val landNow = isLandscapeNow()
                    updateWatchPanelLayout(hidePanel = false, forceLand = landNow)
                    syncWebLayoutClasses(inShorts = false, isLand = landNow)
                } else if (isPopupMode && !isPopupDocked) {
                    clampPopupWithinBounds()
                    syncNativeVideoControlsLayout()
                } else {
                    syncNativeVideoControlsLayout()
                }
                updatePipParams()
            }
        }

        PlayBridge.commandListener = { cmd, argMs -> runOnUiThread { executeMediaCommand(cmd, argMs) } }
        PlayBridge.pipUpdater = { runOnUiThread { updatePipParams() } }
        fsGestures = FullscreenGestureController(
            this,
            onPinchStart = { playerWebView.evaluateJavascript("window.__ptCancelHold&&window.__ptCancelHold();", null) },
            onZoomChanged = { zoomed -> applyFullscreenZoom(zoomed) },
            onZoomLevelChanged = { level -> applyFullscreenZoomLevel(level) },
            onContinuousZoom = { level, scale -> applyNativeVideoZoom(level, scale) }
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

    private fun buildPipRemoteActions(): List<RemoteAction> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        fun makeAction(actionStr: String, reqCode: Int, iconRes: Int, title: String): RemoteAction {
            val pi = PendingIntent.getBroadcast(
                this,
                reqCode,
                Intent(actionStr).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi)
        }
        val playPauseIcon = if (PlayBridge.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseLabel = if (PlayBridge.isPlaying) "Pause" else "Play"
        return listOf(
            makeAction(ACTION_PIP_PREV, 201, android.R.drawable.ic_media_previous, "Previous"),
            makeAction(ACTION_PIP_PLAY_PAUSE, 202, playPauseIcon, playPauseLabel),
            makeAction(ACTION_PIP_NEXT, 203, android.R.drawable.ic_media_next, "Next")
        )
    }

    private fun buildPipParams(canAutoPip: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(buildPipRemoteActions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(canAutoPip)
            builder.setSeamlessResizeEnabled(false)
        }
        val rw = rootContainer.width; val rh = rootContainer.height
        if (canAutoPip && rw > 0 && rh > 0 && !isCurrentlyInPip()) {
            val loc = IntArray(2); playerContainer.getLocationOnScreen(loc)
            val bx = loc[0].coerceAtLeast(0); val by = loc[1].coerceAtLeast(0)
            val rect = when {
                isPopupMode && !isPopupDocked -> {
                    val r = Rect()
                    if (playerContainer.getGlobalVisibleRect(r) && r.width() > 40 && r.height() > 40) r else null
                }
                inAnyFullscreen() || isMusicMode -> Rect(bx, by, bx + rw, by + rh)
                isLandscapeNow() -> Rect(bx, by, bx + landscapeSplitVideoWidth(), by + rh)
                else -> {
                    val topOff = watchTopInset()
                    Rect(bx, by + topOff, bx + rw, by + topOff + portraitVideoHeight())
                }
            }
            if (rect != null) builder.setSourceRectHint(rect)
        }
        return builder.build()
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val inShorts = ::playerWebView.isInitialized && playerWebView.url.orEmpty().contains("/shorts/")
        val canAutoPip = isPlayerVisible && PlayBridge.isPlaying && !inShorts && !isHiddenBgAudio
        try {
            buildPipParams(canAutoPip)?.let { setPictureInPictureParams(it) }
        } catch (_: Exception) {}
    }

    private fun setupOrientationSensor() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(angle: Int) {
                if (angle == ORIENTATION_UNKNOWN || isCurrentlyInPip() || isFsScreenLocked) return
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

    private fun syncWebLayoutClasses(inShorts: Boolean, isLand: Boolean) {
        val js = when {
            isCurrentlyInPip() -> "window.__ptInPip=true;window.__ptFs=false;document.documentElement.classList.remove('pt-popup-mode','pt-native-fs','pt-land-split','pt-zoom-fill');document.documentElement.classList.add('pt-pip-mode');"
            isPopupMode -> "window.__ptInPip=false;window.__ptFs=false;document.documentElement.classList.remove('pt-pip-mode','pt-native-fs','pt-land-split','pt-zoom-fill');document.documentElement.classList.add('pt-popup-mode');"
            isNativeFullscreen -> "window.__ptInPip=false;window.__ptFs=true;document.documentElement.classList.remove('pt-pip-mode','pt-popup-mode','pt-land-split');document.documentElement.classList.add('pt-native-fs');window.dispatchEvent(new Event('resize'));"
            !inShorts && isLand -> "window.__ptInPip=false;window.__ptFs=false;document.documentElement.classList.remove('pt-pip-mode','pt-popup-mode','pt-native-fs','pt-zoom-fill');document.documentElement.classList.add('pt-land-split');window.dispatchEvent(new Event('resize'));setTimeout(function(){window.dispatchEvent(new Event('resize'));},120);"
            else -> "window.__ptInPip=false;window.__ptFs=false;document.documentElement.classList.remove('pt-pip-mode','pt-popup-mode','pt-native-fs','pt-land-split','pt-zoom-fill');window.scrollTo(0,0);window.dispatchEvent(new Event('resize'));setTimeout(function(){window.dispatchEvent(new Event('resize'));},120);"
        }
        playerWebView.evaluateJavascript("(function(){$js})();", null)
    }

    private fun reconcileUiState() {
        if (isCurrentlyInPip()) return
        nativeShell.visibility = View.VISIBLE
        playerContainer.clipToOutline = (isPopupMode && !isCurrentlyInPip())
        applyTheme()
        updateBrowseLayoutForOrientation(isLandscapeNow(), animate = false)

        if (!isPlayerVisible) {
            popupDockTab.visibility = View.GONE
            setFsLockUiVisible(false)
            applyFullscreenCutout(false)
            if (isPlayingLocalAudio) {
                playerWebView.visibility = View.GONE
                if (isMusicMode) {
                    playerContainer.visibility = View.VISIBLE
                    playerContainer.alpha = 1f
                    playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    musicModeView.visibility = View.VISIBLE
                    musicModeView.bringToFront()
                    waterRippleOverlay.bringToFront()
                } else {
                    FluidTransitions.collapseToBottom(musicModeView)
                    playerContainer.visibility = View.GONE
                    if (!isLocalMiniHidden) {
                        localMiniShadow.visibility = View.VISIBLE; localMiniShadow.bringToFront()
                        localMiniBar.visibility = View.VISIBLE; localMiniBar.bringToFront()
                        bottomPill.bringToFront()
                    }
                }
                refreshMusicAndActionUi()
            } else {
                FluidTransitions.collapseToBottom(musicModeView)
            }
            updatePipParams()
            return
        }

        playerWebView.onResume()
        playerWebView.resumeTimers()
        if (PlayBridge.isPlaying) hidePulseLoader()
        playerWebView.evaluateJavascript(
            "(function(){window.__ptInBackground=false;window.__ptInPip=false;if(window.__ptResyncUi)window.__ptResyncUi(true);})();",
            null
        )
        playerWebView.postDelayed({
            if (isPlayerVisible && !isCurrentlyInPip()) {
                playerWebView.evaluateJavascript("window.__ptResyncUi&&window.__ptResyncUi(true);", null)
            }
        }, 280L)
        playerWebView.postDelayed({
            if (isPlayerVisible && !isCurrentlyInPip()) {
                playerWebView.evaluateJavascript("window.__ptResyncUi&&window.__ptResyncUi(false);", null)
            }
        }, 780L)

        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        val isLand = isLandscapeNow()

        if (isHiddenBgAudio) {
            btnNowPlayingBg.visibility = View.VISIBLE
            popupDockTab.visibility = View.GONE
            popupOverlay.visibility = View.GONE
            watchDetailsPanel.visibility = View.GONE
            FluidTransitions.collapseToBottom(musicModeView)
            setFsLockUiVisible(false)
            applyFullscreenCutout(false)
            playerContainer.isClickable = false
            playerContainer.isFocusable = false
            playerContainer.alpha = 0f
            playerContainer.x = -dp(20).toFloat()
            playerContainer.y = -dp(20).toFloat()
            playerContainer.layoutParams = FrameLayout.LayoutParams(1, 1)
            playerContainer.visibility = View.VISIBLE
            updatePipParams()
            return
        }
        if (isPopupMode) {
            isNativeFullscreen = false
            isMusicMode = false
            FluidTransitions.collapseToBottom(musicModeView)
            setFsLockUiVisible(false)
            applyFullscreenCutout(false)
            updateWatchPanelLayout(hidePanel = true)
            syncWebLayoutClasses(inShorts, isLand)
            rootContainer.post {
                if (isPlayerVisible && isPopupMode && !isCurrentlyInPip()) {
                    syncPopupGeometry(animate = false)
                }
            }
        } else {
            popupDockTab.visibility = View.GONE
            isPopupDocked = false
            popupOverlay.visibility = View.GONE
            playerWebView.scaleX = 1f; playerWebView.scaleY = 1f; playerWebView.translationX = 0f; playerWebView.translationY = 0f; currentZoomScale = 1f; currentZoomLevel = 0; videoPanX = 0f; videoPanY = 0f
            playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { topMargin = watchTopInset() }
            playerContainer.animate().cancel()
            playerContainer.x = 0f; playerContainer.y = 0f
            playerContainer.translationX = 0f; playerContainer.translationY = 0f
            playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 1f
            playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            playerContainer.invalidateOutline()

            if (!isLand && isNativeFullscreen && !isFsScreenLocked) isNativeFullscreen = false
            musicModeView.visibility = if (isMusicMode && !inShorts) View.VISIBLE else View.GONE
            if (!inShorts && !isNativeFullscreen && !isMusicMode) setWatchHeaderVisible(true, animate = false)
            updateWatchPanelLayout(hidePanel = inShorts || isNativeFullscreen || isMusicMode)
            applyFullscreenCutout(isNativeFullscreen && !isMusicMode)
            setFsLockUiVisible(isNativeFullscreen && !isMusicMode)
            syncWebLayoutClasses(inShorts, isLand)
            refreshMusicAndActionUi()
        }

        updatePipParams()
        if (wasPlayingBeforeStop) {
            wasPlayingBeforeStop = false
            playerWebView.postDelayed({
                if (isPlayerVisible && !isCurrentlyInPip()) {
                    playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                }
            }, 180L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("pt_open_player", false)) {
            if (isPlayingLocalAudio) openLocalMusicFullPanel()
            else if (isPlayerVisible && (isHiddenBgAudio || isPopupMode)) {
                if (isHiddenBgAudio) restoreFromHiddenBgAudio() else expandFromPopup()
            }
        }
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val dUri = intent?.data
        val dType = intent?.type.orEmpty()
        if (intent?.action == Intent.ACTION_VIEW && dUri != null &&
            (dType.startsWith("audio/") || dUri.toString().lowercase(java.util.Locale.US).let { u ->
                u.endsWith(".mp3") || u.endsWith(".m4a") || u.endsWith(".wav") || u.endsWith(".flac") || u.endsWith(".opus") || u.endsWith(".aac")
            })) {
            playExternalAudioUri(dUri)
            return
        }
        val target = YoutubeLinkHelper.extractTarget(intent) ?: return
        if (target.startsWith("SEARCH:")) {
            val q = target.removePrefix("SEARCH:").trim()
            if (q.isNotEmpty()) submitSearch(q)
        } else {
            openVideoInPlayer(target)
        }
    }

    private val hitLoc = IntArray(2)
    private fun findInteractiveHitView(view: View, rawX: Float, rawY: Float): View? {
        if (view.visibility != View.VISIBLE || view === waterRippleOverlay) return null
        view.getLocationOnScreen(hitLoc)
        val x = rawX - hitLoc[0]
        val y = rawY - hitLoc[1]
        if (x < 0f || y < 0f || x > view.width || y > view.height) return null
        if (view === playerWebView) return null
        if (view is ViewGroup) {
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i)
                if (child.visibility == View.VISIBLE) {
                    child.getLocationOnScreen(hitLoc)
                    val cx = rawX - hitLoc[0]
                    val cy = rawY - hitLoc[1]
                    if (cx >= 0f && cy >= 0f && cx <= child.width && cy <= child.height) {
                        findInteractiveHitView(child, rawX, rawY)?.let { return it }
                        if (child === searchOverlay || child === musicModeView || child === playerContainer ||
                            child === watchDetailsPanel || child === fsLockShield || child === fullscreenContainer
                        ) {
                            return null
                        }
                    }
                }
            }
        }
        val interactive = (view.isClickable || view is SeekBar || view is EditText || view is IconPillButton || view is SquashToggleSwitch || view is HoldToConfirmButton) &&
            view !== rootContainer && view !== nativeShell && view !== playerContainer &&
            view !== watchDetailsPanel && view !== searchOverlay && view !== musicModeView &&
            view !== fsLockShield && view !== fullscreenContainer
        return if (interactive) view else null
    }

    private fun findInteractiveHit(view: View, rawX: Float, rawY: Float): Boolean =
        findInteractiveHitView(view, rawX, rawY) != null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && !isCurrentlyInPip() && ::waterRippleOverlay.isInitialized) {
            val hitView = findInteractiveHitView(rootContainer, ev.rawX, ev.rawY)
            if (hitView != null) {
                TouchSoundEngine.playForView(hitView)
                waterRippleOverlay.bringToFront()
                waterRippleOverlay.spawn(ev.rawX, ev.rawY)
            }
        }
        val inVideoArea = isPlayerVisible && !isPopupMode && !isMusicMode && !isCurrentlyInPip() && !isPlayingLocalAudio &&
            (inAnyFullscreen() || ev.rawY <= (if (isLandscapeNow()) rootH().toFloat() else (portraitVideoHeight() + dp(36)).toFloat()))
        if (inVideoArea && !isFsScreenLocked && fsGestures?.onTouchEvent(ev) { super.dispatchTouchEvent(it) } == true) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun applyFullscreenZoom(zoomed: Boolean) {
        applyFullscreenZoomLevel(if (zoomed) 1 else 0)
    }

    private var currentZoomLevel = 0
    private var currentZoomScale = 1f
    private var videoPanX = 0f
    private var videoPanY = 0f

    private fun activeVideoBoxSize(): Pair<Float, Float> {
        return when {
            inAnyFullscreen() -> rootW().toFloat().coerceAtLeast(1f) to rootH().toFloat().coerceAtLeast(1f)
            isLandscapeNow() -> landscapeSplitVideoWidth().toFloat().coerceAtLeast(1f) to rootH().toFloat().coerceAtLeast(1f)
            else -> rootW().toFloat().coerceAtLeast(1f) to portraitVideoHeight().toFloat().coerceAtLeast(1f)
        }
    }

    private fun applyNativeVideoTransform() {
        if (!::playerWebView.isInitialized) return
        val (vw, vh) = activeVideoBoxSize()
        playerWebView.pivotX = vw * 0.5f
        playerWebView.pivotY = vh * 0.5f
        val sc = currentZoomScale.coerceIn(1f, 3.5f)
        val maxX = ((vw * (sc - 1f)) * 0.5f).coerceAtLeast(0f)
        val maxY = ((vh * (sc - 1f)) * 0.5f).coerceAtLeast(0f)
        videoPanX = if (sc <= 1.01f) 0f else videoPanX.coerceIn(-maxX, maxX)
        videoPanY = if (sc <= 1.01f) 0f else videoPanY.coerceIn(-maxY, maxY)
        playerWebView.scaleX = sc
        playerWebView.scaleY = sc
        playerWebView.translationX = videoPanX
        playerWebView.translationY = videoPanY
    }

    private fun applyNativeVideoZoom(level: Int, scale: Float) {
        val prevLevel = currentZoomLevel
        currentZoomLevel = level.coerceIn(0, 2)
        currentZoomScale = if (currentZoomLevel >= 2) scale.coerceIn(1.05f, 3.5f) else 1f
        if (currentZoomScale <= 1.01f) {
            videoPanX = 0f
            videoPanY = 0f
        }
        if (::nativeVideoControls.isInitialized) {
            nativeVideoControls.setZoomLevel(currentZoomLevel, currentZoomScale)
        }
        applyNativeVideoTransform()
        val fillNow = currentZoomLevel >= 1
        val fillPrev = prevLevel >= 1
        if (fillNow != fillPrev || currentZoomLevel == 0) {
            val flag = if (fillNow) "true" else "false"
            playerWebView.evaluateJavascript(
                "(function(){var d=document.documentElement.classList;d.toggle('pt-zoom-fill',$flag);d.remove('pt-zoom-deep');window.dispatchEvent(new Event('resize'));})();",
                null
            )
        }
    }

    private fun applyFullscreenZoomLevel(level: Int) {
        applyNativeVideoZoom(level, if (level >= 2) currentZoomScale.coerceAtLeast(1.5f) else 1f)
    }

    private fun openAppSettingsSheet() {
        PlayTubeSettingsSheet.show(
            this,
            onThemeChanged = { applyTheme() },
            onSettingsChanged = {
                val q = AppPrefs.getQuality(this)
                val ms = AppPrefs.getSleepMinutes(this) * 60_000L
                playerWebView.evaluateJavascript("window.__ptPrefQuality='$q';window.__ptSleepMs=$ms;window.__ptSleepStart=Date.now();window.__ptLastAppliedVid='';", null)
                scheduleNativeSleepTimer(AppPrefs.getSleepMinutes(this))
                PlayBridge.timerResetter?.invoke()
                refreshMusicAndActionUi()
                if (FeedPersonalizer.consumeResetFlag()) { currentSearchQuery = ""; loadChip("All", forceRefresh = true) }
            },
            onOpenVideo = { url -> openVideoInPlayer(url) }
        )
    }

    private fun setBrowseBarsVisible(show: Boolean, animate: Boolean) {
        if (activeTab == "music" || activeTab == "download") return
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
        // Keep undocked popup safely clear of top/bottom bars whenever landscape bars show/hide!
        if (isPlayerVisible && isPopupMode && !isPopupDocked && !isCurrentlyInPip()) {
            val popW = playerContainer.layoutParams?.width?.takeIf { it > 0 } ?: dp(176)
            val popH = playerContainer.layoutParams?.height?.takeIf { it > 0 } ?: (popW * 9) / 16
            val b = popupBounds(popW, popH)
            val safeY = playerContainer.y.coerceIn(b[2], b[3])
            if (abs(safeY - playerContainer.y) > 2f) {
                playerContainer.animate().y(safeY).setDuration(200L).start()
            }
        }
    }

    private fun updateBrowseLayoutForOrientation(isLand: Boolean, animate: Boolean) {
        val prevPos = (feedRecycler.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
        val curLm = feedRecycler.layoutManager
        feedShimmer.isGridMode = isLand
        if (isLand) {
            if (curLm !is GridLayoutManager || curLm.spanCount != 2) {
                feedRecycler.layoutManager = GridLayoutManager(this, 2)
                if (prevPos > 0) feedRecycler.scrollToPosition(prevPos)
            }
            feedRecycler.setPadding(dp(6), dp(6) + sysTopInset, dp(6), dp(18) + sysBotInset)
            feedShimmer.setPadding(0, dp(6) + sysTopInset, 0, 0)
            swipeRefresh.setProgressViewOffset(false, dp(8), dp(60))
            if (activeTab != "music" && activeTab != "download") setBrowseBarsVisible(false, animate)
        } else {
            if (curLm == null || curLm is GridLayoutManager) {
                feedRecycler.layoutManager = LinearLayoutManager(this)
                if (prevPos > 0) feedRecycler.scrollToPosition(prevPos)
            }
            val applyPortPad = {
                val h = if (browseHeaderBox.height > 0) browseHeaderBox.height else (dp(120) + sysTopInset)
                feedRecycler.setPadding(0, h, 0, dp(74) + sysBotInset)
                feedShimmer.setPadding(0, h, 0, 0)
                swipeRefresh.setProgressViewOffset(true, h + dp(4), h + dp(66))
            }
            applyPortPad()
            browseHeaderBox.post { if (!isLandscapeNow()) applyPortPad() }
            if (activeTab != "music" && activeTab != "download") setBrowseBarsVisible(true, animate)
        }
    }

    private fun setFeedLoading(loading: Boolean) {
        if (!loading) {
            userPullRefreshing = false
            mainHandler.removeCallbacks(refreshSafetyRunnable)
        }
        swipeRefresh.isRefreshing = loading && (userPullRefreshing || videoAdapter.itemCount > 0)
        if (loading && videoAdapter.itemCount == 0) {
            feedShimmer.animate().cancel()
            feedShimmer.alpha = 1f
            feedShimmer.visibility = View.VISIBLE
            statusLabel.visibility = View.GONE
        } else if (!loading && feedShimmer.visibility == View.VISIBLE) {
            feedShimmer.animate().cancel()
            feedShimmer.animate().alpha(0f).setDuration(200L).withEndAction {
                feedShimmer.visibility = View.GONE
                feedShimmer.alpha = 1f
            }.start()
        }
    }

    private fun openFavoritesSheet() {
        FavoritesSheet.show(
            this,
            onPlayAll = { list, shuffle ->
                if (list.isNotEmpty()) {
                    val ordered = if (shuffle) list.shuffled() else list
                    isShuffleEnabled = shuffle
                    playQueue.clear()
                    if (ordered.size > 1) playQueue.addAll(ordered.subList(1, ordered.size))
                    updateQueueBadge()
                    openVideoInPlayer("https://m.youtube.com/watch?v=${ordered[0].id}", ordered[0])
                    setMusicMode(true)
                }
            },
            onPlayItem = { item ->
                openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
            },
            onChanged = { refreshMusicAndActionUi() }
        )
    }

    private fun buildNativeBrowseUi() {
        nativeShell = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        swipeRefresh = SwipeRefreshLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setColorSchemeColors(Color.parseColor("#0A84FF"), Color.parseColor("#5AC8FA"), Color.parseColor("#34C759"))
            setSlingshotDistance(dp(84))
            setDistanceToTriggerSync(dp(64))
        }

        val feedBox = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        videoAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        feedRecycler = RecyclerView(this).apply {
            setHasFixedSize(true)
            setItemViewCacheSize(12)
            recycledViewPool.setMaxRecycledViews(1, 16)
            layoutManager = if (isLandscapeNow()) GridLayoutManager(this@MainActivity, 2) else LinearLayoutManager(this@MainActivity)
            adapter = videoAdapter
            clipToPadding = false
            setPadding(0, dp(108), 0, dp(74))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        feedShimmer = PremiumShimmerView(this).apply {
            visibility = View.GONE
            setPadding(0, dp(108), 0, 0)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        statusLabel = TextView(this).apply {
            text = ""; textSize = 14f; gravity = Gravity.CENTER; visibility = View.GONE
            setPadding(dp(24), dp(14), dp(24), dp(14))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener {
                if (currentSearchQuery.isNotBlank()) runNativeSearch(currentSearchQuery)
                else loadChip(activeChip, forceRefresh = true)
            }
        }

        feedBox.addView(feedRecycler); feedBox.addView(feedShimmer); feedBox.addView(statusLabel)
        swipeRefresh.addView(feedBox)
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> activeTab != "home" || feedRecycler.canScrollVertically(-1) }

        feedRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (isLandscapeNow()) {
                    if (dy > dp(4)) setBrowseBarsVisible(false, animate = true)
                    else if (dy < -dp(4)) setBrowseBarsVisible(true, animate = true)
                }
                if (dy <= 0) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                if (lm.itemCount > 0 && lm.findLastVisibleItemPosition() >= lm.itemCount - 6) loadMoreVideos()
            }
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE && !rv.canScrollVertically(1) && videoAdapter.itemCount > 0) {
                    loadMoreVideos()
                }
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
            userPullRefreshing = true
            swipeRefresh.isRefreshing = true
            mainHandler.removeCallbacks(refreshSafetyRunnable)
            mainHandler.postDelayed(refreshSafetyRunnable, 12_000L)
            if (currentSearchQuery.isNotBlank()) runNativeSearch(currentSearchQuery)
            else loadChip(activeChip, forceRefresh = true)
        }
        nativeShell.addView(swipeRefresh)

        browseHeaderBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(10).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }

        topBar = GlassBlurLinearLayout(this).apply {
            blurCornerDp = 26f
            blurRadiusDp = 18f
            blurSourcesProvider = { listOf(swipeRefresh) }
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
                setMargins(dp(10), dp(6), dp(10), dp(4))
            }
        }

        val logoImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(ExtraIcons.appLogo(dp(30)))
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(28)).apply { marginEnd = dp(8) }
        }

        topTitle = TextView(this).apply {
            text = "PlayTube"; textSize = 19f; setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { v -> IconMicroAnim.softPop(v); openSearchOverlay() }
        }

        btnFavorites = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { v -> IconMicroAnim.heartPop(v); openFavoritesSheet() }
        }

        btnSearch = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this)
            setOnClickListener { v -> IconMicroAnim.softPop(v); openSearchOverlay() }
        }

        btnSettings = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { openAppSettingsSheet() }
        }

        btnNowPlayingBg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { if (isPlayingLocalAudio) openLocalMusicFullPanel() else restoreFromHiddenBgAudio() }
        }
        topBar.addView(logoImg); topBar.addView(topTitle); topBar.addView(btnNowPlayingBg);         btnExitSearch = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                currentSearchQuery = ""
                visibility = View.GONE
                loadChip("All")
            }
        }
        topBar.addView(btnExitSearch)
        TempPatchManager.init(this)
        btnTempUpdate = TempUpdateBadgeButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            setOnClickListener {
                spinIcon()
                TempHotUpdater.show(this@MainActivity) {
                    setHasUpdate(false)
                    val hpJs = TempPatchManager.buildWebHotPatchScript()
                    if (hpJs.isNotEmpty() && ::playerWebView.isInitialized) playerWebView.evaluateJavascript(hpJs, null)
                }
            }
            post {
                TempPatchManager.checkPatchSilent(this@MainActivity) { hasNew ->
                    setHasUpdate(hasNew)
                }
            }
        }
        topBar.addView(btnTempUpdate)
        topBar.addView(btnFavorites); topBar.addView(btnSearch); topBar.addView(btnSettings)
        topBar.setOnClickListener { v -> IconMicroAnim.softPop(v); openSearchOverlay() }
        logoImg.setOnClickListener { v -> IconMicroAnim.softPop(v); openSearchOverlay() }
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
                setPadding(dp(15), dp(10), dp(15), dp(10)); minimumHeight = dp(40)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                AppTheme.attachBounce(this)
                setOnClickListener { if (name == "Watch Later") { WatchLaterSheet.show(this@MainActivity) { vid -> openVideoInPlayer("https://m.youtube.com/watch?v=$vid") } } else { currentSearchQuery = ""; loadChip(name) } }
            }
            chipViews[name] = tv
            chipsRow.addView(tv)
        }
        chipScroll.addView(chipsRow)
        browseHeaderBox.addView(chipScroll)
        nativeShell.addView(browseHeaderBox)
        browseHeaderBox.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (!isLandscapeNow() && v.height > 0) {
                val h = v.height
                if (feedRecycler.paddingTop != h) {
                    feedRecycler.setPadding(0, h, 0, dp(74))
                    feedShimmer.setPadding(0, h, 0, 0)
                }
                swipeRefresh.setProgressViewOffset(true, h + dp(4), h + dp(66))
            }
        }

        localMusicPanel = LocalMusicPanelView(
            ctx = this,
            onSongSelected = { song, list -> playLocalSong(song, list, openFullPanel = true) },
            onShuffleAll = { list ->
                if (list.isNotEmpty()) {
                    isShuffleEnabled = true
                    val pick = list[Random.nextInt(list.size)]
                    playLocalSong(pick, list, openFullPanel = true)
                }
            },
            onOrderChanged = { list ->
                val curId = LocalAudioPlayer.currentSong()?.id
                localPlaylist.clear()
                localPlaylist.addAll(list)
                if (curId != null) localCurrentIdx = localPlaylist.indexOfFirst { it.id == curId }
            },
            onRequestPermission = { requestLocalAudioPermission() },
            onPlayNextSong = { song ->
                localNextQueue.removeAll { it.id == song.id }
                localNextQueue.addFirst(song)
                Toast.makeText(this@MainActivity, "Playing next: ${song.title}", Toast.LENGTH_SHORT).show()
            },
            onDeleteSong = { song -> deleteLocalSongFromPhone(song) }
        ).apply {
            visibility = View.GONE
            elevation = dp(9).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        nativeShell.addView(localMusicPanel)

        downloadHubPanel = DownloadHubPanelView(
            ctx = this,
            onAudioSaved = { if (hasLocalAudioPermission()) localMusicPanel.reloadSongs() },
            onPlayYouTubeUrl = { ytUrl ->
                showHomeTabUi()
                updateNavTabs("home")
                openVideoInPlayer(ytUrl)
            },
            onPlayLocalAudio = { uri, title ->
                playExternalAudioUri(uri, title)
            }
        ).apply {
            visibility = View.GONE
            elevation = dp(9).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        nativeShell.addView(downloadHubPanel)

        skeletonFeedView = SkeletonFeedView(this).apply {
            visibility = View.GONE
            elevation = dp(4).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        nativeShell.addView(skeletonFeedView)

        // Soft shadow scrim behind bottom mini-player so it visually pops over the light/dark song list!
        localMiniShadow = View(this).apply {
            visibility = View.GONE
            elevation = dp(12).toFloat()
            isClickable = false; isFocusable = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(138), Gravity.BOTTOM)
        }
        nativeShell.addView(localMiniShadow)

        // Elevated Shadowed Mini-Player Card with Live Progress Strip

        localMiniBar = GlassBlurLinearLayout(this).apply {
            blurCornerDp = 26f
            blurRadiusDp = 18f
            blurSourcesProvider = { listOf(swipeRefresh, localMusicPanel, downloadHubPanel) }
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            elevation = dp(18).toFloat()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineAmbientShadowColor = Color.parseColor("#88000000")
                outlineSpotShadowColor = Color.parseColor("#AA000000")
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(20).toFloat()) }
            }
            clipToOutline = true
            setPadding(dp(9), dp(7), dp(8), dp(9))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60), Gravity.BOTTOM).apply {
                setMargins(dp(12), 0, dp(12), dp(64))
            }
            AppTheme.attachBounce(this)
            setOnClickListener { openLocalMusicFullPanel() }
        }
        val miniArtWrap = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(11).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) }
        }
        localMiniArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        miniArtWrap.addView(localMiniArt)

        val miniInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        }
        localMiniTitle = TextView(this).apply {
            text = "Music"; textSize = 13f; setTypeface(null, Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        localMiniArtist = TextView(this).apply {
            text = "Playing"; textSize = 10.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        val miniProgTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#288888AA"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply { topMargin = dp(4) }
        }
        localMiniProgress = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF3B5C"))
            pivotX = 0f; scaleX = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        miniProgTrack.addView(localMiniProgress)
        miniInfo.addView(localMiniTitle); miniInfo.addView(localMiniArtist); miniInfo.addView(miniProgTrack)

        localMiniPlayPause = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(4) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                val playingNow = if (isPlayingLocalAudio) LocalAudioPlayer.isPlaying() else PlayBridge.isPlaying
                executeMediaCommand(if (playingNow) "PAUSE" else "PLAY", 0L)
            }
        }
        localMiniNext = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(4) }
            AppTheme.attachBounce(this)
            setOnClickListener { executeMediaCommand("NEXT", 0L) }
        }
        localMiniClose = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            AppTheme.attachBounce(this)
            setOnClickListener {
                LocalAudioPlayer.stop()
                isPlayingLocalAudio = false
                isLocalMiniHidden = false
                isMusicMode = false
                PlayBridge.updatePlayStateImmediate(false)
                try { startService(Intent(this@MainActivity, BackgroundPlayService::class.java).setAction(BackgroundPlayService.ACTION_STOP)) } catch (_: Throwable) {}
                try { stopService(Intent(this@MainActivity, BackgroundPlayService::class.java)) } catch (_: Throwable) {}
                localMiniBar.visibility = View.GONE
                localMiniShadow.visibility = View.GONE
                if (::localMusicPanel.isInitialized) {
                    localMusicPanel.setPlayingSongId(-1L)
                    localMusicPanel.setPlaybackPlaying(false)
                }
                if (::btnNowPlayingBg.isInitialized) btnNowPlayingBg.visibility = View.GONE
                refreshMusicAndActionUi()
            }
        }
        localMiniBar.addView(miniArtWrap); localMiniBar.addView(miniInfo)
        localMiniBar.addView(localMiniPlayPause); localMiniBar.addView(localMiniNext); localMiniBar.addView(localMiniClose)
        nativeShell.addView(localMiniBar)

        bottomPill = ElasticLiquidNavContainer(this).apply {
            blurCornerDp = 28f
            blurRadiusDp = 18f
            blurSourcesProvider = { listOf(swipeRefresh, localMusicPanel, downloadHubPanel) }
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            elevation = dp(16).toFloat()
            setPadding(dp(5), dp(4), dp(5), dp(4))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineAmbientShadowColor = Color.parseColor("#66000000")
                outlineSpotShadowColor = Color.parseColor("#88000000")
            }
            layoutParams = FrameLayout.LayoutParams(dp(288), dp(56), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(8)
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
            val alreadyOnHome = (activeTab == "home")
            val hadFullPlayer = (isPlayerVisible && !isPopupMode && !isHiddenBgAudio)
            showHomeTabUi()
            if (isMusicMode) setMusicMode(false)
            updateNavTabs("home")
            if (hadFullPlayer) {
                if (playerWebView.url.orEmpty().contains("/shorts/")) closePlayer()
                else enterInAppPopup()
            } else if (alreadyOnHome) {
                if (currentSearchQuery.isNotBlank()) { currentSearchQuery = ""; loadChip("All") }
                else feedRecycler.smoothScrollToPosition(0)
            }
        }
        navHomeTab = homeTab; navHomeIcon = hIcon; navHomeLabel = hLbl

        val (musicTab, mIcon, mLbl) = makeNavTab("Music") {
            closeSearchOverlay()
            if (isPlayerVisible && !isPopupMode && !isHiddenBgAudio) {
                if (playerWebView.url.orEmpty().contains("/shorts/")) closePlayer()
                else enterInAppPopup()
            }
            if (isMusicMode) setMusicMode(false)
            updateNavTabs("music")
            openLocalMusicTab()
        }
        navMusicTab = musicTab; navMusicIcon = mIcon; navMusicLabel = mLbl

        val (dlTab, dIcon, dLbl) = makeNavTab("Download") {
            closeSearchOverlay()
            if (isPlayerVisible && !isPopupMode && !isHiddenBgAudio) {
                if (playerWebView.url.orEmpty().contains("/shorts/")) closePlayer()
                else enterInAppPopup()
            }
            if (isMusicMode) setMusicMode(false)
            updateNavTabs("download")
            openDownloadTab()
        }
        navDownloadTab = dlTab; navDownloadIcon = dIcon; navDownloadLabel = dLbl

        bottomPill.addView(homeTab); bottomPill.addView(musicTab); bottomPill.addView(dlTab)
        nativeShell.addView(bottomPill)
        rootContainer.addView(nativeShell)
    }

    private fun applyTheme() {
        val p = AppTheme.of(this)
        if (!inAnyFullscreen() && !isCurrentlyInPip()) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            val inPortWatch = isPlayerVisible && !isPopupMode && !isMusicMode && !isHiddenBgAudio && !isLandscapeNow() &&
                ::playerWebView.isInitialized && !playerWebView.url.orEmpty().contains("/shorts/")
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = if (inPortWatch) false else !p.isDark
                isAppearanceLightNavigationBars = !p.isDark
            }
        }
        if (isCurrentlyInPip()) {
            rootContainer.setBackgroundColor(Color.BLACK)
        } else {
            rootContainer.background = AppTheme.backdrop(p.isDark)
        }
        val headerBg = if (isLandscapeNow()) {
            Color.argb(145, Color.red(p.bg), Color.green(p.bg), Color.blue(p.bg))
        } else Color.TRANSPARENT
        browseHeaderBox.setBackgroundColor(headerBg)
        topBar.background = PremiumGlass.rect(p.barTop, p.barBot, p.barStroke, dp(26).toFloat(), dp(1), p.isDark)
        topTitle.setTextColor(p.textPrimary)
        btnNowPlayingBg.background = OriginalButtonEngine.accentOval(NeumorphStyle.accentColor(p.isDark), p.isDark)
        btnNowPlayingBg.setImageDrawable(UiIcons.musicNote(dp(18), Color.WHITE))
        btnExitSearch.background = NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(btnExitSearch, 3f, p.isDark)
        btnExitSearch.setImageDrawable(AppIcons.close(dp(18), p.textPrimary))
        btnFavorites.background = NeumorphStyle.oval(p.isDark)
        if (::btnTempUpdate.isInitialized) btnTempUpdate.applyTheme()
        PremiumGlass.apply3d(btnFavorites, 3f, p.isDark)
        btnFavorites.setImageDrawable(UiIcons.heart(dp(18), Color.parseColor("#FF3B5C"), true))
        btnSearch.background = NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(btnSearch, 3f, p.isDark)
        btnSearch.setImageDrawable(AppIcons.search(dp(19), p.textPrimary))
        btnSettings.background = NeumorphStyle.oval(p.isDark)
        PremiumGlass.apply3d(btnSettings, 3f, p.isDark)
        btnSettings.setImageDrawable(AppIcons.settings(dp(19), p.textPrimary))
        chipScroll.setBackgroundColor(Color.TRANSPARENT)
        swipeRefresh.setProgressBackgroundColorSchemeColor(if (p.isDark) Color.parseColor("#20202C") else Color.WHITE)
        statusLabel.setTextColor(p.textSecondary)
        bottomPill.background = if (p.isDark) {
            PremiumGlass.rect(Color.parseColor("#7E151926"), Color.parseColor("#680E111C"), Color.parseColor("#48FFFFFF"), dp(32).toFloat(), dp(1), true)
        } else {
            PremiumGlass.rect(Color.parseColor("#A6FFFFFF"), Color.parseColor("#88F2F6FE"), Color.parseColor("#D8FFFFFF"), dp(32).toFloat(), dp(1), false)
        }

        feedShimmer.isDarkTheme = p.isDark
        searchPreviewShimmer.isDarkTheme = p.isDark
        if (::waterRippleOverlay.isInitialized) waterRippleOverlay.isDarkTheme = p.isDark

        searchOverlay.setBackgroundColor(if (p.isDark) Color.parseColor("#E60A0C12") else Color.parseColor("#EBEEF0F6"))
        searchTopBar.background = PremiumGlass.rect(p.barTop, p.barBot, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        btnSearchBack.setImageDrawable(AppIcons.back(dp(21), p.textPrimary))
        searchInput.setTextColor(p.textPrimary)
        searchInput.setHintTextColor(p.textMuted)
        searchInput.background = PremiumGlass.inset(dp(18).toFloat(), p.isDark)
        searchClearX.setImageDrawable(AppIcons.close(dp(17), p.textSecondary))
        btnSearchGo.setImageDrawable(AppIcons.search(dp(19), p.textPrimary))
        searchPreviewLabel.setTextColor(p.textSecondary)

        watchDetailsPanel.background = AppTheme.backdrop(p.isDark)
        watchHeaderBox.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(p.bg, Color.argb(238, Color.red(p.bg), Color.green(p.bg), Color.blue(p.bg)), Color.argb(215, Color.red(p.bg), Color.green(p.bg), Color.blue(p.bg)), Color.TRANSPARENT)
        )
        if (::btnExpandWatchHeader.isInitialized) {
            btnExpandWatchHeader.background = NeumorphStyle.raised(dp(99).toFloat(), p.isDark)
            btnExpandWatchLabel.setTextColor(p.textPrimary)
            btnExpandWatchIcon.setImageDrawable(AppIcons.chevronDown(dp(15), NeumorphStyle.accentColor(p.isDark)))
            btnExpandWatchHeader.invalidateBlurBackdrop()
        }
        watchAmbientGlow.visibility = if (p.isDark) View.VISIBLE else View.GONE
        watchAmbientGlow.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#14FFFFFF"), Color.TRANSPARENT)
        )
        watchMetaCard.background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(22).toFloat(), dp(1), p.isDark)
        topBar.invalidateBlurBackdrop(); (bottomPill as? GlassBlurLinearLayout)?.invalidateBlurBackdrop(); localMiniBar.invalidateBlurBackdrop(); watchMetaCard.invalidateBlurBackdrop()
        watchAvatarBox.setBackgroundColor(p.avatarBg)
        watchAvatarLetter.setTextColor(p.textPrimary)
        watchTitleView.setTextColor(p.textPrimary)
        watchChannelView.setTextColor(p.textSecondary)
        watchDescView.setTextColor(p.textSecondary)
        watchUpNextLabel.setTextColor(p.textSecondary)
        btnWatchQueue?.let { q -> q.setTextColor(p.textPrimary); q.background = NeumorphStyle.raised(dp(20).toFloat(), p.isDark) }
        btnWatchSettings.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnWatchSettings.setImageDrawable(AppIcons.settings(dp(17), p.textPrimary))
        btnWatchMinimize.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        PremiumGlass.apply3d(btnWatchMinimize, 2.5f, p.isDark)
        btnWatchMinimize.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        btnWatchDownload.applyTheme()
        PremiumGlass.apply3d(btnWatchDownload, 3.5f, p.isDark)
        btnWatchMusic.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        PremiumGlass.apply3d(btnWatchMusic, 2.5f, p.isDark)
        btnWatchMusic.setImageDrawable(UiIcons.musicNote(dp(20), p.textPrimary))
        btnWatchShare.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        PremiumGlass.apply3d(btnWatchShare, 2.5f, p.isDark)
        btnWatchShare.setImageDrawable(AppIcons.share(dp(20), p.textPrimary))
        downloadHubPanel.applyTheme()
        (bottomPill as? ElasticLiquidNavContainer)?.applyTheme()
        localMusicPanel.applyTheme()
        localMiniShadow.background = GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(
                if (p.isDark) Color.parseColor("#55000000") else Color.parseColor("#24000000"),
                if (p.isDark) Color.parseColor("#1E000000") else Color.parseColor("#0C000000"),
                Color.TRANSPARENT
            )
        )
        localMiniBar.background = if (p.isDark) {
            PremiumGlass.rect(Color.parseColor("#86161B2A"), Color.parseColor("#700E121E"), Color.parseColor("#4AFFFFFF"), dp(26).toFloat(), dp(1), true)
        } else {
            PremiumGlass.rect(Color.parseColor("#AEFFFFFF"), Color.parseColor("#8EF2F6FD"), Color.parseColor("#D8FFFFFF"), dp(26).toFloat(), dp(1), false)
        }
        localMiniTitle.setTextColor(p.textPrimary)
        localMiniArtist.setTextColor(p.textSecondary)
        localMiniPlayPause.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        localMiniPlayPause.setImageDrawable(if (PlayBridge.isPlaying) AppIcons.pause(dp(16), p.textPrimary) else AppIcons.play(dp(16), p.textPrimary))
        localMiniNext.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        localMiniNext.setImageDrawable(UiIcons.skipNext(dp(16), p.textPrimary))
        localMiniClose.setImageDrawable(AppIcons.close(dp(14), p.textSecondary))

        musicModeView.setLandscapeMode(isLandscapeNow())
        musicModeView.applyTheme()
        refreshMusicAndActionUi()

        videoAdapter.setDark(p.isDark)
        searchPreviewAdapter.setDark(p.isDark)
        if (::playerPulseLoader.isInitialized) playerPulseLoader.applyTheme()
        watchRelatedAdapter.setDark(p.isDark)
        updateChipStyles(animate = false)
        updateNavTabs(activeTab, animate = false)
    }

    private fun updateNavTabs(tab: String, animate: Boolean = true) {
        activeTab = tab
        if (::swipeRefresh.isInitialized) swipeRefresh.isEnabled = (tab == "home")
        if (tab == "music" && !AppPermissionsManager.hasAudioPermission(this)) AppPermissionsManager.requestAudioOnDemand(this)
        if (tab == "download" && !AppPermissionsManager.hasDownloadPermissions(this)) AppPermissionsManager.requestDownloadOnDemand(this)
        val p = AppTheme.of(this)
        val homeActive = (tab == "home")
        val musicActive = (tab == "music")
        val dlActive = (tab == "download")

        val activeCol = if (p.isDark) Color.WHITE else Color.parseColor("#007AFF")
        val mutedCol = if (p.isDark) Color.parseColor("#8E8E93") else p.textMuted

        if (::navHomeTab.isInitialized) {
            navHomeTab.background = null
            navMusicTab.background = null
            navDownloadTab.background = null
            (bottomPill as? ElasticLiquidNavContainer)?.glideToIndex(when { dlActive -> 2; musicActive -> 1; else -> 0 }, animate = animate)
        }

        navHomeIcon.setImageDrawable(AppIcons.home(dp(21), homeActive, if (homeActive) activeCol else mutedCol))
        navHomeLabel.setTextColor(if (homeActive) activeCol else mutedCol)
        navHomeLabel.setTypeface(null, if (homeActive) Typeface.BOLD else Typeface.NORMAL)

        navMusicIcon.setImageDrawable(UiIcons.musicNote(dp(20), if (musicActive) activeCol else mutedCol))
        navMusicLabel.setTextColor(if (musicActive) activeCol else mutedCol)
        navMusicLabel.setTypeface(null, if (musicActive) Typeface.BOLD else Typeface.NORMAL)

        navDownloadIcon.setImageDrawable(UiIcons.download(dp(20), if (dlActive) activeCol else mutedCol))
        navDownloadLabel.setTextColor(if (dlActive) activeCol else mutedCol)
        navDownloadLabel.setTypeface(null, if (dlActive) Typeface.BOLD else Typeface.NORMAL)



        if (animate) {
            val popIcon = when { musicActive -> navMusicIcon; dlActive -> navDownloadIcon; else -> navHomeIcon }
            popIcon.animate().cancel()
            popIcon.scaleX = 0.86f; popIcon.scaleY = 0.86f
            popIcon.animate().scaleX(1f).scaleY(1f).setDuration(210L).setInterpolator(OvershootInterpolator(1.35f)).start()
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
                    refreshLiveSearch(q)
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

        val searchHeaderBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        searchSuggestionsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(2), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        searchPreviewLabel = TextView(this).apply {
            text = "Live Preview"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(6), dp(14), dp(4))
            visibility = View.GONE
        }
        searchPreviewShimmer = PremiumShimmerView(this).apply {
            compactMode = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360))
        }
        searchHeaderBox.addView(searchSuggestionsBox)
        searchHeaderBox.addView(searchPreviewLabel)
        searchHeaderBox.addView(searchPreviewShimmer)

        searchPreviewAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            closeSearchOverlay()
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        searchPreviewAdapter.setHeaderView(searchHeaderBox)
        searchPreviewRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = searchPreviewAdapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchInput.windowToken, 0)
                    }
                }
            })
        }
        searchOverlay.addView(searchPreviewRecycler)
        rootContainer.addView(searchOverlay)
    }

    private fun renderLiveSuggestions(list: List<String>) {
        searchSuggestionsBox.removeAllViews()
        val p = AppTheme.of(this)
        list.take(5).forEach { text ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(9), dp(8), dp(9))
                background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(5)
                }
                AppTheme.attachBounce(this)
                setOnClickListener { submitSearch(text) }
            }
            val icon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.search(dp(16), p.textSecondary))
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) }
            }
            val label = TextView(this).apply {
                this.text = text
                textSize = 14f
                setTextColor(p.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val fillBtn = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.arrowTopLeft(dp(15), p.textSecondary))
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(30))
                setOnClickListener {
                    searchInput.setText(text)
                    searchInput.setSelection(text.length)
                }
            }
            row.addView(icon); row.addView(label); row.addView(fillBtn)
            searchSuggestionsBox.addView(row)
        }
    }

    private fun refreshLiveSearch(query: String) {
        val q = query.trim()
        suggestRunnable?.let { mainHandler.removeCallbacks(it) }
        previewRunnable?.let { mainHandler.removeCallbacks(it) }
        if (q.isEmpty()) {
            ++liveSearchPreviewReqId
            searchPreviewLabel.visibility = View.GONE
            searchPreviewShimmer.visibility = View.GONE
            searchPreviewAdapter.submit(emptyList())
            renderSavedSearchHistory()
            return
        }
        val rSugg = Runnable {
            NativeYouTubeApi.fetchSuggestions(q) { sugg ->
                if (searchInput.text.toString().trim() != q) return@fetchSuggestions
                renderLiveSuggestions(sugg)
            }
        }
        suggestRunnable = rSugg
        mainHandler.postDelayed(rSugg, 130L)

        if (q.length >= 2) {
            val rPrev = Runnable {
                val reqId = ++liveSearchPreviewReqId
                searchPreviewLabel.visibility = View.VISIBLE
                searchPreviewShimmer.visibility = View.VISIBLE
                NativeYouTubeApi.search(q) { page ->
                    if (reqId != liveSearchPreviewReqId || searchInput.text.toString().trim() != q) return@search
                    searchPreviewShimmer.visibility = View.GONE
                    val previews = rankSearchResults(q, page.items).take(8)
                    searchPreviewLabel.visibility = if (previews.isNotEmpty()) View.VISIBLE else View.GONE
                    searchPreviewAdapter.submit(previews)
                }
            }
            previewRunnable = rPrev
            mainHandler.postDelayed(rPrev, 380L)
        } else {
            searchPreviewLabel.visibility = View.GONE
            searchPreviewShimmer.visibility = View.GONE
            searchPreviewAdapter.submit(emptyList())
        }
    }

        private fun renderSavedSearchHistory(filter: String = "") {
        searchSuggestionsBox.removeAllViews()
        if (!AppPrefs.isSaveSearchHistoryEnabled(this)) {
            searchSuggestionsBox.visibility = View.GONE
            return
        }
        val q = filter.trim()
        val list = SearchHistoryStore.getAll(this)
            .filter { q.isEmpty() || it.contains(q, ignoreCase = true) }
            .take(10)
        if (list.isEmpty()) {
            searchSuggestionsBox.visibility = View.GONE
            return
        }
        searchSuggestionsBox.visibility = View.VISIBLE
        val p = AppTheme.of(this)
        val accent = NeumorphStyle.accentColor(p.isDark)

        val hdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        hdrRow.addView(TextView(this).apply {
            text = "Recent searches"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        hdrRow.addView(TextView(this).apply {
            text = "Swipe to delete"
            textSize = 10.5f
            setTextColor(p.textMuted)
        })
        searchSuggestionsBox.addView(hdrRow)

        list.forEach { qText ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(9), dp(8), dp(9))
                background = NeumorphStyle.raised(dp(14).toFloat(), p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            val ic = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.history(dp(16), accent))
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) }
            }
            val tv = TextView(this).apply {
                text = qText
                textSize = 14f
                setTextColor(p.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val fill = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(AppIcons.fillUpLeft(dp(18), p.textMuted))
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                setOnClickListener {
                    searchInput.setText(qText)
                    searchInput.setSelection(qText.length)
                }
            }
            row.addView(ic); row.addView(tv); row.addView(fill)
            row.setOnClickListener { submitSearch(qText) }

            // Swipe Left or Right to delete this saved search immediately
            var sx = 0f; var sy = 0f; var swiping = false
            row.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; swiping = false; false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - sx; val dy = ev.rawY - sy
                        if (!swiping && abs(dx) > dp(14) && abs(dx) > abs(dy) * 1.3f) {
                            swiping = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (swiping) {
                            v.translationX = dx
                            v.alpha = (1f - abs(dx) / (v.width.coerceAtLeast(1) * 0.70f)).coerceIn(0.15f, 1f)
                            true
                        } else false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (swiping) {
                            val dx = ev.rawX - sx
                            val thresh = (v.width * 0.25f).coerceAtLeast(dp(70).toFloat())
                            swiping = false
                            if (ev.actionMasked == MotionEvent.ACTION_UP && abs(dx) > thresh) {
                                val dir = if (dx > 0f) v.width.toFloat() else -v.width.toFloat()
                                v.animate().translationX(dir).alpha(0f).setDuration(150L).withEndAction {
                                    SearchHistoryStore.remove(this@MainActivity, qText)
                                    searchSuggestionsBox.removeView(v)
                                    if (searchSuggestionsBox.childCount <= 1) {
                                        searchSuggestionsBox.removeAllViews()
                                        searchSuggestionsBox.visibility = View.GONE
                                    }
                                }.start()
                            } else {
                                v.animate().translationX(0f).alpha(1f).setDuration(165L).start()
                            }
                            true
                        } else false
                    }
                    else -> false
                }
            }
            searchSuggestionsBox.addView(row)
        }
    }

    private fun openSearchOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ::nativeShell.isInitialized) {
            try {
                val oPct = AppPrefs.getOuterBlurPct(this)
                if (oPct > 0) {
                    val r = dp(((oPct * 10) / 100).coerceAtLeast(2)).toFloat().coerceIn(3f, 20f)
                    nativeShell.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP))
                } else nativeShell.setRenderEffect(null)
            } catch (_: Throwable) {}
        }
        searchOverlay.animate().cancel()
        searchOverlay.alpha = 0f; searchOverlay.translationY = dp(42).toFloat(); searchOverlay.scaleX = 0.94f; searchOverlay.scaleY = 0.94f
        searchOverlay.visibility = View.VISIBLE; searchOverlay.bringToFront()
        waterRippleOverlay.bringToFront()
        searchOverlay.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(205L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer().start()
        searchInput.setText(currentSearchQuery); searchInput.setSelection(searchInput.text.length)
        val initQ = searchInput.text?.toString().orEmpty()
        if (initQ.isBlank()) renderSavedSearchHistory() else refreshLiveSearch(initQ)
        searchInput.post {
            searchInput.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeSearchOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ::nativeShell.isInitialized) {
            try { nativeShell.setRenderEffect(null) } catch (_: Throwable) {}
        }
        if (searchOverlay.visibility != View.VISIBLE) return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchOverlay.animate().cancel()
        searchOverlay.animate().alpha(0f).translationY(dp(28).toFloat()).scaleX(0.96f).scaleY(0.96f).setDuration(165L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer().withEndAction {
            searchOverlay.visibility = View.GONE; searchOverlay.alpha = 1f; searchOverlay.translationY = 0f; searchOverlay.scaleX = 1f; searchOverlay.scaleY = 1f
        }.start()
    }

    private fun submitSearch(raw: String) {
        if (AppPrefs.isSaveSearchHistoryEnabled(this)) SearchHistoryStore.add(this, raw.trim())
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
                NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
            } else {
                NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            }
            if (animate && selected) {
                tv.animate().cancel()
                tv.scaleX = 0.92f; tv.scaleY = 0.92f
                tv.animate().scaleX(1f).scaleY(1f).setDuration(190L).setInterpolator(OvershootInterpolator(1.2f)).start()
            }
        }
    }

    private fun loadMoreVideos() {
        val now = SystemClock.uptimeMillis()
        if (isLoadingMore && (now - loadMoreStartedAtMs < 12000L)) return
        isLoadingMore = true
        loadMoreStartedAtMs = now
        val reqId = feedRequestId

        fun appendFresh(items: List<VideoItem>, newCont: String?, newEp: String) {
            if (reqId != feedRequestId) return
            val fresh = BlockedContentStore.filter(this, items).filter { it.id.length == 11 && loadedFeedIds.add(it.id) }
            nextContinuation = newCont
            nextEndpoint = newEp
            isLoadingMore = false
            if (fresh.isNotEmpty()) {
                videoAdapter.append(fresh)
            } else if (newCont == null) {
                // Current branch exhausted: immediately seamlessly pull next personalized/discovery topic!
                fetchEndlessFallbackPage(reqId)
            }
        }

        val token = nextContinuation
        if (!token.isNullOrBlank()) {
            NativeYouTubeApi.fetchNextPage(nextEndpoint, token) { page ->
                if (reqId != feedRequestId) return@fetchNextPage
                val fresh = BlockedContentStore.filter(this, page.items).filter { it.id.length == 11 && loadedFeedIds.add(it.id) }
                nextContinuation = page.continuation
                isLoadingMore = false
                if (fresh.isNotEmpty()) {
                    videoAdapter.append(fresh)
                } else {
                    nextContinuation = null
                    fetchEndlessFallbackPage(reqId)
                }
            }
        } else {
            fetchEndlessFallbackPage(reqId)
        }
    }

    private fun fetchEndlessFallbackPage(reqId: Int) {
        val q = if (currentSearchQuery.isNotBlank()) {
            val tags = listOf("latest", "new", "hits", "2026", "mix", "live")
            "$currentSearchQuery ${tags[(infinitePageStep++) % tags.size]}"
        } else {
            FeedPersonalizer.getNextInfiniteQuery(this, activeChip, infinitePageStep++)
        }
        isLoadingMore = true
        loadMoreStartedAtMs = SystemClock.uptimeMillis()
        NativeYouTubeApi.search(q) { page ->
            if (reqId != feedRequestId) return@search
            val fresh = BlockedContentStore.filter(this, page.items).filter { it.id.length == 11 && loadedFeedIds.add(it.id) }
            nextContinuation = page.continuation
            nextEndpoint = page.endpoint
            isLoadingMore = false
            if (fresh.isNotEmpty()) videoAdapter.append(fresh)
        }
    }

    private fun loadChip(name: String, forceRefresh: Boolean = false) {
        if (::skeletonFeedView.isInitialized && videoAdapter.itemCount == 0) skeletonFeedView.showSkeleton()
        currentSearchQuery = ""
        if (::btnExitSearch.isInitialized) btnExitSearch.visibility = View.GONE
        activeChip = name; topTitle.text = "PlayTube"; updateChipStyles(animate = true)
        if (!forceRefresh) if (forceRefresh) feedRecycler.scrollToPosition(0)
                    videoAdapter.submit(emptyList())
        setFeedLoading(true)
        statusLabel.visibility = View.GONE
        nextContinuation = null; isLoadingMore = false; loadedFeedIds.clear(); infinitePageStep = 0
        val reqId = ++feedRequestId
        if (name == "All") {
            FeedPersonalizer.fetchPersonalizedHome(this, forceRefresh) { items, cont, ep ->
                if (reqId == feedRequestId) {
                    loadedFeedIds.clear(); items.forEach { loadedFeedIds.add(it.id) }
                    videoAdapter.submit(BlockedContentStore.filter(this, items))
                        if (::skeletonFeedView.isInitialized) skeletonFeedView.handoffHide()
                        feedRecycler.scrollToPosition(0)
                    setFeedLoading(false)
                    nextContinuation = cont; nextEndpoint = ep
                    statusLabel.text = if (items.isEmpty()) "Could not load feed. Tap to retry." else ""
                    statusLabel.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        } else {
            NativeYouTubeApi.search(name) { page ->
                if (reqId == feedRequestId) {
                    val noShorts = BlockedContentStore.filter(this, page.items).filter { !it.title.contains("#short", true) }
                val items = if (forceRefresh && noShorts.size > 4) noShorts.shuffled() else noShorts
                    loadedFeedIds.clear(); items.forEach { loadedFeedIds.add(it.id) }
                    videoAdapter.submit(BlockedContentStore.filter(this, items))
                        if (::skeletonFeedView.isInitialized) skeletonFeedView.handoffHide()
                        feedRecycler.scrollToPosition(0)
                    setFeedLoading(false)
                    nextContinuation = page.continuation; nextEndpoint = page.endpoint
                    statusLabel.text = if (items.isEmpty()) "No videos loaded. Tap to retry." else ""
                    statusLabel.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun rankSearchResults(query: String, items: List<VideoItem>): List<VideoItem> {
        if (items.size <= 1) return items
        val qLower = query.trim().lowercase()
        val tokens = qLower.split(Regex("\\s+")).filter { it.length >= 2 && it !in setOf("song", "songs", "video", "videos", "new", "full", "hd", "4k") }
        val activeTokens = if (tokens.isNotEmpty()) tokens else qLower.split(Regex("\\s+")).filter { it.length >= 2 }
        if (activeTokens.isEmpty()) return items

        fun score(item: VideoItem): Int {
            val hay = (item.title + " " + item.channel).lowercase()
            var s = 0
            if (hay.contains(qLower)) s += 100
            var matched = 0
            for (t in activeTokens) {
                if (hay.contains(t)) {
                    matched++
                    s += 25
                }
            }
            if (matched == activeTokens.size) s += 40
            return s
        }

        val scored = items.mapIndexed { idx, item -> Triple(item, score(item), idx) }
        val matchedItems = scored.filter { it.second > 0 }.sortedWith(compareByDescending<Triple<VideoItem, Int, Int>> { it.second }.thenBy { it.third }).map { it.first }
        if (matchedItems.size >= 3) return matchedItems
        val rest = scored.filter { it.second == 0 }.map { it.first }
        return matchedItems + rest
    }

    private fun runNativeSearch(query: String) {
        if (::skeletonFeedView.isInitialized) skeletonFeedView.showSkeleton()
        SavedSearchStore.add(this, query)
        if (::btnExitSearch.isInitialized) btnExitSearch.visibility = View.VISIBLE
        topTitle.text = query; updateChipStyles(animate = false)
        videoAdapter.submit(emptyList())
        setFeedLoading(true)
        statusLabel.visibility = View.GONE
        nextContinuation = null; isLoadingMore = false; loadedFeedIds.clear(); infinitePageStep = 0
        val reqId = ++feedRequestId
        NativeYouTubeApi.search(query) { page ->
            if (reqId == feedRequestId) {
                val ranked = rankSearchResults(query, page.items)
                loadedFeedIds.clear(); ranked.forEach { loadedFeedIds.add(it.id) }
                videoAdapter.submit(BlockedContentStore.filter(this, ranked))
                        if (::skeletonFeedView.isInitialized) skeletonFeedView.handoffHide()
                        feedRecycler.scrollToPosition(0)
                setFeedLoading(false)
                nextContinuation = page.continuation; nextEndpoint = page.endpoint
                statusLabel.text = if (page.items.isEmpty()) "No results found." else ""
                statusLabel.visibility = if (page.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun loadWatchRelated(videoId: String, titleHint: String) {
        if (videoId.length != 11) return
        val rid = ++relatedReqId
        NativeYouTubeApi.fetchRelated(videoId, titleHint) { page ->
            if (rid != relatedReqId || !isPlayerVisible) return@fetchRelated
            val clean = BlockedContentStore.filter(this, page.items).filter { it.id != videoId }
            if (clean.size >= 3) {
                currentRelatedItems.clear()
                currentRelatedItems.addAll(clean)
                watchRelatedAdapter.submit(clean)
                watchRelatedRecycler.scrollToPosition(0)
            } else {
                val fallbackQ = titleHint.trim().take(36).ifBlank { "Trending music videos" }
                NativeYouTubeApi.search(fallbackQ) { sp ->
                    if (rid == relatedReqId && isPlayerVisible) {
                        val fb = (clean + sp.items).distinctBy { it.id }.filter { it.id != videoId }
                        currentRelatedItems.clear()
                        currentRelatedItems.addAll(fb)
                        watchRelatedAdapter.submit(fb)
                        watchRelatedRecycler.scrollToPosition(0)
                    }
                }
            }
        }
    }

    private fun popupBounds(popW: Int, popH: Int): FloatArray {
        val rw = rootW()
        val rh = rootH()
        val minX = dp(8).toFloat()
        val maxX = (rw - popW - dp(8)).toFloat().coerceAtLeast(minX)
        val topSafe = if (isLandscapeNow() && !browseBarsVisible) dp(10)
        else (browseHeaderBox.bottom + dp(8)).coerceAtLeast(dp(116))
        val botSafe = if (isLandscapeNow() && !browseBarsVisible) (rh - popH - dp(12))
        else if (bottomPill.top > dp(200)) (bottomPill.top - popH - dp(12)) else (rh - popH - dp(82))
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
        val fullW = rootW()
        val fullH = rootH()
        val popW = minOf(dp(176), (fullW * 0.48f).toInt().coerceAtLeast(dp(120)))
        val popH = (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val savedX = AppPrefs.getPopupX(this)
        val savedY = AppPrefs.getPopupY(this)
        val targetX = if (savedX >= 0f) savedX.coerceIn(b[0], b[1]) else b[1]
        val targetY = if (savedY >= 0f) savedY.coerceIn(b[2], b[3]) else b[3]

        val cssBoxW = if (isLandscapeNow()) min(fullW.toFloat(), fullH * (16f / 9f)) else fullW.toFloat()
        val uniScale = (popW.toFloat() / cssBoxW).coerceAtLeast(0.1f)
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
                popupDockTab.setImageDrawable(UiIcons.chevronEdge(dp(16), Color.WHITE, leftSide))
        popupDockTab.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#E6282A3C"), Color.parseColor("#E614141E"))
        ).apply {
            cornerRadii = radii
            setStroke(dp(1), Color.parseColor("#66FFFFFF"))
        }
    }

    private fun dockPopupToSide(leftSide: Boolean, yPos: Float, animate: Boolean = true) {
        val rw = rootW()
        val popW = playerContainer.layoutParams?.width?.takeIf { it > 0 } ?: dp(176)
        val popH = playerContainer.layoutParams?.height?.takeIf { it > 0 } ?: (popW * 9) / 16
        val b = popupBounds(popW, popH)
        val clampedY = yPos.coerceIn(b[2], b[3])

        isPopupDocked = true
        popupDockedLeft = leftSide
        val offX = if (leftSide) -(popW + dp(14)).toFloat() else (rw + dp(14)).toFloat()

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
        val tabX = if (leftSide) 0f else (rw - tabW).toFloat()
        val tabY = (clampedY + (popH - tabH) / 2f).coerceIn(b[2], (b[3] + popH - tabH).coerceAtLeast(b[2]))
        popupDockTab.animate().cancel()
        popupDockTab.x = if (animate) (if (leftSide) -tabW.toFloat() else rw.toFloat()) else tabX
        popupDockTab.y = tabY
        popupDockTab.alpha = if (animate) 0f else 1f
        popupDockTab.visibility = View.VISIBLE
        popupDockTab.bringToFront()
        waterRippleOverlay.bringToFront()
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
        waterRippleOverlay.bringToFront()
        playerContainer.animate().x(targetX).y(targetY).alpha(1f)
            .setDuration(240L).setInterpolator(DecelerateInterpolator(2.0f)).start()
        AppPrefs.savePopupPos(this, targetX, targetY)
        updatePipParams()
    }

    private fun setWatchExpandPillVisible(show: Boolean, animate: Boolean) {
        if (!::btnExpandWatchHeader.isInitialized) return
        if (watchExpandPillVisible == show && animate) return
        watchExpandPillVisible = show
        btnExpandWatchHeader.animate().cancel()
        val hideY = -dp(54).toFloat()
        if (show) {
            btnExpandWatchHeader.visibility = View.VISIBLE
            btnExpandWatchHeader.bringToFront()
            if (animate) {
                if (btnExpandWatchHeader.alpha < 0.05f) btnExpandWatchHeader.translationY = hideY
                btnExpandWatchHeader.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer().start()
            } else { btnExpandWatchHeader.translationY = 0f; btnExpandWatchHeader.alpha = 1f }
        } else {
            if (animate) {
                btnExpandWatchHeader.animate().translationY(hideY).alpha(0f).setDuration(175L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer()
                    .withEndAction { if (!watchExpandPillVisible) btnExpandWatchHeader.visibility = View.GONE }.start()
            } else { btnExpandWatchHeader.translationY = hideY; btnExpandWatchHeader.alpha = 0f; btnExpandWatchHeader.visibility = View.GONE }
        }
    }

    private fun setWatchHeaderVisible(show: Boolean, animate: Boolean) {
        if (!::watchHeaderBox.isInitialized) return
        if (show) { watchHeaderPinnedOpen = false; setWatchExpandPillVisible(false, animate = animate) }
        if (watchHeaderVisible == show && animate) return
        watchHeaderVisible = show
        val h = (if (watchHeaderBox.height > 0) watchHeaderBox.height else dp(170)).toFloat()
        watchHeaderBox.animate().cancel()
        if (show) {
            watchHeaderBox.visibility = View.VISIBLE
            if (animate) watchHeaderBox.animate().translationY(0f).alpha(1f).setDuration(210L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer().start()
            else { watchHeaderBox.translationY = 0f; watchHeaderBox.alpha = 1f }
        } else {
            if (animate) {
                watchHeaderBox.animate().translationY(-h).alpha(0f).setDuration(185L).setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)).withLayer().withEndAction {
                    if (!watchHeaderVisible) watchHeaderBox.visibility = View.INVISIBLE
                }.start()
            } else { watchHeaderBox.translationY = -h; watchHeaderBox.alpha = 0f; watchHeaderBox.visibility = View.INVISIBLE }
        }
    }

    private fun syncNativeVideoControlsLayout() {
        if (!::nativeVideoControls.isInitialized) return
        val inShorts = ::playerWebView.isInitialized && playerWebView.url.orEmpty().contains("/shorts/")
        val show = isPlayerVisible && !isPopupMode && !isMusicMode && !isCurrentlyInPip() && !isPlayingLocalAudio && !inShorts
        if (!show) {
            if (nativeVideoControls.visibility != View.GONE) nativeVideoControls.visibility = View.GONE
            return
        }
        val lp = (nativeVideoControls.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val targetW: Int
        val targetH: Int
        if (inAnyFullscreen()) {
            targetW = ViewGroup.LayoutParams.MATCH_PARENT
            targetH = ViewGroup.LayoutParams.MATCH_PARENT
        } else if (isLandscapeNow()) {
            targetW = landscapeSplitVideoWidth()
            targetH = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            targetW = ViewGroup.LayoutParams.MATCH_PARENT
            targetH = portraitVideoHeight()
        }
        val topM = watchTopInset()
        if (lp.width != targetW || lp.height != targetH || lp.leftMargin != 0 || lp.topMargin != topM) {
            lp.width = targetW
            lp.height = targetH
            lp.leftMargin = 0
            lp.topMargin = topM
            lp.gravity = Gravity.TOP or Gravity.START
            nativeVideoControls.layoutParams = lp
        }
        if (nativeVideoControls.visibility != View.VISIBLE) {
            nativeVideoControls.visibility = View.VISIBLE
        }
    }

    private fun updateWatchPanelLayout(hidePanel: Boolean, forceLand: Boolean? = null) {
        if (hidePanel || isCurrentlyInPip() || isMusicMode) {
            watchDetailsPanel.visibility = View.GONE
            syncNativeVideoControlsLayout()
            return
        }
        val land = forceLand ?: isLandscapeNow()
        val lp = (watchDetailsPanel.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (land) {
            val splitW = landscapeSplitVideoWidth()
            val rightW = (rootW() - splitW).coerceAtLeast(dp(180))
            if (lp.width != rightW || lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.leftMargin != splitW || lp.topMargin != 0) {
                lp.width = rightW
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.leftMargin = splitW
                lp.topMargin = 0
                watchDetailsPanel.layoutParams = lp
            }
            watchDetailsPanel.setPadding(0, sysTopInset, sysRightInset, sysBotInset)
        } else {
            val topM = watchTopInset() + portraitVideoHeight()
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.leftMargin != 0 || lp.topMargin != topM) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.leftMargin = 0
                lp.topMargin = topM
                watchDetailsPanel.layoutParams = lp
            }
            watchDetailsPanel.setPadding(0, 0, 0, sysBotInset)
        }
        watchDetailsPanel.visibility = View.VISIBLE
        syncPlayerWebTopInset()
        syncNativeVideoControlsLayout()
    }

    private var fsLockEnabled = false

    private fun syncFsLockBtnVisibility(controlsShown: Boolean) {
        if (!::btnFsLock.isInitialized) return
        btnFsLock.animate().cancel()
        val shouldShow = fsLockEnabled && controlsShown && !isFsScreenLocked && isNativeFullscreen && !isMusicMode
        if (shouldShow) {
            if (btnFsLock.visibility != View.VISIBLE) {
                btnFsLock.alpha = 0f
                btnFsLock.visibility = View.VISIBLE
            }
            btnFsLock.bringToFront()
            btnFsLock.animate().alpha(1f).setDuration(165L).setInterpolator(DecelerateInterpolator()).start()
        } else if (btnFsLock.visibility == View.VISIBLE) {
            btnFsLock.animate().alpha(0f).setDuration(160L).withEndAction {
                val stillShown = ::nativeVideoControls.isInitialized && nativeVideoControls.isControlsVisibleNow()
                if (!fsLockEnabled || isFsScreenLocked || !stillShown) {
                    btnFsLock.visibility = View.GONE
                }
            }.start()
        } else {
            btnFsLock.visibility = View.GONE
        }
    }

    private fun setFsLockUiVisible(show: Boolean) {
        lockDimRunnable?.let { mainHandler.removeCallbacks(it) }
        fsLockEnabled = show
        if (!show) {
            isFsScreenLocked = false
            btnFsLock.animate().cancel()
            btnFsLock.visibility = View.GONE
            fsLockShield.visibility = View.GONE
            fsUnlockPill.visibility = View.GONE
            return
        }
        val controlsShown = ::nativeVideoControls.isInitialized && nativeVideoControls.isControlsVisibleNow()
        syncFsLockBtnVisibility(controlsShown)
    }

    private fun setFsScreenLocked(locked: Boolean) {
        isFsScreenLocked = locked
        if (locked) {
            btnFsLock.animate().cancel()
            btnFsLock.visibility = View.GONE
            if (::nativeVideoControls.isInitialized) nativeVideoControls.setControlsVisible(false)
            fsLockShield.visibility = View.VISIBLE
            fsLockShield.bringToFront()
            showFsUnlockHint()
            Toast.makeText(this, "Screen Locked", Toast.LENGTH_SHORT).show()
        } else {
            fsLockShield.visibility = View.GONE
            fsUnlockPill.visibility = View.GONE
            if (isNativeFullscreen && !isMusicMode) {
                fsLockEnabled = true
                if (::nativeVideoControls.isInitialized) {
                    nativeVideoControls.showTemporarily()
                } else {
                    syncFsLockBtnVisibility(false)
                }
            }
        }
    }

    private fun showFsUnlockHint() {
        unlockHideRunnable?.let { mainHandler.removeCallbacks(it) }
        fsUnlockPill.animate().cancel()
        fsUnlockPill.alpha = 1f
        fsUnlockPill.visibility = View.VISIBLE
        val r = Runnable {
            fsUnlockPill.animate().alpha(0f).setDuration(220L).withEndAction {
                fsUnlockPill.visibility = View.GONE
            }.start()
        }
        unlockHideRunnable = r
        mainHandler.postDelayed(r, 2200L)
    }

    private fun setMusicMode(enable: Boolean) {
        if (!isPlayingLocalAudio && (!isPlayerVisible || playerWebView.url.orEmpty().contains("/shorts/"))) return
        if (enable && isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
        val wasMusicMode = isMusicMode
        isMusicMode = enable
        if (enable) {
            if (isPlayingLocalAudio) {
                localMiniShadow.visibility = View.GONE; localMiniBar.visibility = View.GONE
                playerContainer.clipToOutline = false
                playerContainer.setBackgroundColor(Color.TRANSPARENT)
                playerWebView.visibility = View.GONE
                watchDetailsPanel.visibility = View.GONE
                if (::nativeVideoControls.isInitialized) nativeVideoControls.visibility = View.GONE
                playerContainer.x = 0f; playerContainer.y = 0f
                playerContainer.translationX = 0f; playerContainer.translationY = 0f
                playerContainer.alpha = 1f
                playerContainer.isClickable = true; playerContainer.isFocusable = true
                playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                playerContainer.visibility = View.VISIBLE
                playerContainer.bringToFront()
            } else {
                if (::localMusicPanel.isInitialized) {
                    localMusicPanel.setPlayingSongId(-1L)
                    localMusicPanel.setPlaybackPlaying(false)
                }
                if (::localMiniBar.isInitialized) localMiniBar.visibility = View.GONE
                if (::localMiniShadow.isInitialized) localMiniShadow.visibility = View.GONE
                musicModeView.setLocalSongMode(false, null)
            }
            val alreadyShown = wasMusicMode && musicModeView.visibility == View.VISIBLE && musicModeView.alpha >= 0.92f
            musicModeView.animate().cancel()
            musicModeView.visibility = View.VISIBLE
            musicModeView.scaleX = 1f
            musicModeView.scaleY = 1f
            musicModeView.bringToFront()
            waterRippleOverlay.bringToFront()
            if (alreadyShown) {
                musicModeView.alpha = 1f
                musicModeView.translationY = 0f
            } else {
                musicModeView.alpha = 0f
                musicModeView.translationY = 0f
                musicModeView.scaleX = 1f
                musicModeView.scaleY = 1f
                musicModeView.animate()
                    .alpha(1f)
                    .setDuration(185L)
                    .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f))
                    .withLayer()
                    .start()
            }
            updateWatchPanelLayout(hidePanel = true)
            applyFullscreenCutout(false)
            refreshMusicAndActionUi()
        } else {
            musicModeView.animate().cancel()
            if (musicModeView.visibility == View.VISIBLE) {
                if (isPlayingLocalAudio && !isLocalMiniHidden) {
                    localMiniShadow.visibility = View.VISIBLE
                    localMiniShadow.bringToFront()
                    localMiniBar.visibility = View.VISIBLE
                    localMiniBar.bringToFront()
                    bottomPill.bringToFront()
                    playerContainer.bringToFront()
                }
                musicModeView.translationY = 0f
                musicModeView.scaleX = 1f
                musicModeView.scaleY = 1f
                musicModeView.animate()
                    .alpha(0f)
                    .setDuration(165L)
                    .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f))
                    .withLayer()
                    .withEndAction {
                        if (!isMusicMode) {
                            musicModeView.visibility = View.GONE
                            musicModeView.alpha = 1f
                            musicModeView.translationY = 0f
                            musicModeView.scaleX = 1f
                            musicModeView.scaleY = 1f
                            applyFullscreenCutout(inAnyFullscreen())
                            if (isPlayingLocalAudio) {
                                playerContainer.visibility = View.GONE
                            }
                        }
                    }.start()
            } else {
                musicModeView.visibility = View.GONE
                musicModeView.alpha = 1f
                musicModeView.translationY = 0f
                musicModeView.scaleX = 1f
                musicModeView.scaleY = 1f
                applyFullscreenCutout(inAnyFullscreen())
            }
            if (!isPlayingLocalAudio && !isPopupMode && !isCurrentlyInPip()) {
                updateWatchPanelLayout(hidePanel = isNativeFullscreen)
                syncWebLayoutClasses(inShorts = false, isLand = isLandscapeNow())
                syncNativeVideoControlsLayout()
                if (::nativeVideoControls.isInitialized && nativeVideoControls.visibility == View.VISIBLE) {
                    nativeVideoControls.updatePlayback(PlayBridge.isPlaying, PlayBridge.positionMs, PlayBridge.durationMs)
                }
            }
        }
        updatePipParams()
    }

    private fun toggleFavoriteCurrent() {
        val vid = currentWatchVid.ifBlank { PlayBridge.videoId }
        if (vid.length != 11) return
        val item = currentWatchItem ?: VideoItem(
            id = vid,
            title = currentWatchTitle.ifBlank { PlayBridge.title },
            channel = PlayBridge.artist,
            meta = PlayBridge.artist,
            duration = "",
            thumbUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
            channelThumbUrl = ""
        )
        val saved = MusicPrefs.toggleFavorite(this, item)
        Toast.makeText(this, if (saved) "Saved to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
        refreshMusicAndActionUi()
    }

    private fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val loopOne = (repeatMode == RepeatMode.ONE)
        if (isPlayingLocalAudio) LocalAudioPlayer.setLooping(loopOne) else playerWebView.evaluateJavascript("window.__ptSetLoop&&window.__ptSetLoop($loopOne);", null)
        val msg = when (repeatMode) {
            RepeatMode.OFF -> "Repeat: OFF"
            RepeatMode.ALL -> "Repeat All"
            RepeatMode.ONE -> "Repeat One"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        refreshMusicAndActionUi()
    }

    private fun toggleShuffleMode() {
        isShuffleEnabled = !isShuffleEnabled
        Toast.makeText(this, if (isShuffleEnabled) "Shuffle ON" else "Shuffle OFF", Toast.LENGTH_SHORT).show()
        refreshMusicAndActionUi()
    }

    private fun toggleAutoPlayMode() {
        isAutoPlayEnabled = !isAutoPlayEnabled
        MusicPrefs.setAutoPlayEnabled(this, isAutoPlayEnabled)
        Toast.makeText(this, if (isAutoPlayEnabled) "Autoplay ON" else "Autoplay OFF", Toast.LENGTH_SHORT).show()
        refreshMusicAndActionUi()
    }

    private fun scheduleNativeSleepTimer(mins: Int) {
        nativeSleepRunnable?.let { mainHandler.removeCallbacks(it) }
        nativeSleepRunnable = null
        if (mins <= 0) return
        val r = Runnable {
            AppPrefs.setSleepMinutes(this, 0)
            executeMediaCommand("PAUSE", 0L)
            Toast.makeText(this, "Sleep Timer ended — Playback paused", Toast.LENGTH_SHORT).show()
            refreshMusicAndActionUi()
        }
        nativeSleepRunnable = r
        mainHandler.postDelayed(r, mins * 60_000L)
    }

    private fun cycleQuickSleepTimer() {
        val cur = AppPrefs.getSleepMinutes(this)
        val next = when {
            cur <= 0 -> 15
            cur < 30 -> 30
            cur < 60 -> 60
            else -> 0
        }
        AppPrefs.setSleepMinutes(this, next)
        val ms = next * 60_000L
        playerWebView.evaluateJavascript("window.__ptSleepMs=$ms;window.__ptSleepStart=Date.now();", null)
        scheduleNativeSleepTimer(next)
        PlayBridge.timerResetter?.invoke()
        Toast.makeText(this, if (next > 0) "Sleep Timer: ${next}m" else "Sleep Timer: OFF", Toast.LENGTH_SHORT).show()
        refreshMusicAndActionUi()
    }

    private fun refreshMusicAndActionUi() {
        if (!::pillFavorite.isInitialized) return
        val p = AppTheme.of(this)
        val vid = currentWatchVid.ifBlank { PlayBridge.videoId }
        val isFav = MusicPrefs.isFavorite(this, vid)
        val sleepMins = AppPrefs.getSleepMinutes(this)

        fun pillBg(active: Boolean): Drawable = if (active) {
            NeumorphStyle.chipSelected(dp(16).toFloat(), p.isDark)
        } else {
            NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
        }
        fun pillFg(active: Boolean): Int = if (active) p.chipSelText else p.textPrimary

        val eqOn = MusicPrefs.getEqPreset(this) > 0 || MusicPrefs.getBassLevel(this) > 0
        val repOn = repeatMode != RepeatMode.OFF
        val sleepOn = sleepMins > 0

        pillMusicMode.update(UiIcons.musicNote(dp(14), pillFg(isMusicMode)), "Music", pillFg(isMusicMode), pillBg(isMusicMode))
        pillDownload.update(UiIcons.download(dp(14), p.textPrimary), "Download", p.textPrimary, pillBg(false))
        pillFavorite.update(
            UiIcons.heart(dp(14), if (isFav) Color.parseColor("#FF3B5C") else p.textPrimary, isFav),
            if (isFav) "Saved" else "Save",
            pillFg(isFav),
            pillBg(isFav)
        )
        pillEq.update(UiIcons.equalizer(dp(14), pillFg(eqOn)), "EQ", pillFg(eqOn), pillBg(eqOn))
        pillShuffle.update(UiIcons.shuffle(dp(14), pillFg(isShuffleEnabled)), if (isShuffleEnabled) "Shuffle ON" else "Shuffle", pillFg(isShuffleEnabled), pillBg(isShuffleEnabled))
        val repLbl = when (repeatMode) {
            RepeatMode.OFF -> "Repeat"
            RepeatMode.ALL -> "Repeat All"
            RepeatMode.ONE -> "Repeat One"
        }
        pillRepeat.update(UiIcons.repeat(dp(14), pillFg(repOn), repeatMode == RepeatMode.ONE), repLbl, pillFg(repOn), pillBg(repOn))
        pillAutoplay.update(UiIcons.autoplay(dp(14), pillFg(isAutoPlayEnabled)), if (isAutoPlayEnabled) "Autoplay" else "Auto: Off", pillFg(isAutoPlayEnabled), pillBg(isAutoPlayEnabled))
        pillSleep.update(UiIcons.moon(dp(14), pillFg(sleepOn)), if (sleepOn) "${sleepMins}m" else "Sleep", pillFg(sleepOn), pillBg(sleepOn))

        if (::musicModeView.isInitialized) {
            if (isPlayingLocalAudio) {
                val song = LocalAudioPlayer.currentSong()
                if (song != null) {
                    syncNativeVideoControlsLayout()
                    musicModeView.updateState(
                        videoId = "local_${song.id}",
                        title = song.title,
                        channel = song.artist,
                        playing = LocalAudioPlayer.isPlaying(),
                        posMs = LocalAudioPlayer.positionMs(),
                        durMs = LocalAudioPlayer.durationMs(),
                        isFav = LocalMusicFavStore.isFav(this, song.id),
                        shuffle = isShuffleEnabled,
                        repeat = repeatMode,
                        autoPlay = isAutoPlayEnabled,
                        sleepMins = sleepMins
                    )
                }
            } else {
                syncNativeVideoControlsLayout()
                if (::nativeVideoControls.isInitialized && nativeVideoControls.visibility == View.VISIBLE) {
                    nativeVideoControls.updatePlayback(PlayBridge.isPlaying, PlayBridge.positionMs, PlayBridge.durationMs)
                }
                musicModeView.updateState(
                    videoId = vid,
                    title = currentWatchTitle.ifBlank { PlayBridge.title },
                    channel = PlayBridge.artist,
                    playing = PlayBridge.isPlaying,
                    posMs = PlayBridge.positionMs,
                    durMs = PlayBridge.durationMs,
                    isFav = isFav,
                    shuffle = isShuffleEnabled,
                    repeat = repeatMode,
                    autoPlay = isAutoPlayEnabled,
                    sleepMins = sleepMins
                )
            }
        }
    }

    private fun hidePulseLoader() {
        loaderHideRunnable?.let { mainHandler.removeCallbacks(it) }
        loaderHideRunnable = null
        if (playerPulseLoader.visibility == View.VISIBLE) {
            playerPulseLoader.animate().cancel()
            playerPulseLoader.animate().alpha(0f).setDuration(200L).withEndAction {
                playerPulseLoader.visibility = View.GONE
            }.start()
        }
    }

    private fun showPulseLoader(inShorts: Boolean) {
        if (isMusicMode) return
        loaderHideRunnable?.let { mainHandler.removeCallbacks(it) }
        val lp = playerPulseLoader.layoutParams as? FrameLayout.LayoutParams
            ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        when {
            isCurrentlyInPip() || isNativeFullscreen || inShorts -> {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            isLandscapeNow() -> {
                lp.width = landscapeSplitVideoWidth()
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            else -> {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = portraitVideoHeight()
                lp.topMargin = watchTopInset()
            }
        }
        if (isCurrentlyInPip() || isNativeFullscreen || inShorts || isLandscapeNow()) lp.topMargin = 0
        playerPulseLoader.layoutParams = lp
        playerPulseLoader.animate().cancel()
        playerPulseLoader.alpha = 1f
        playerPulseLoader.visibility = View.VISIBLE
        playerPulseLoader.bringToFront()
        if (watchDetailsPanel.visibility == View.VISIBLE) watchDetailsPanel.bringToFront()
        if (musicModeView.visibility == View.VISIBLE) musicModeView.bringToFront()
        val r = Runnable { hidePulseLoader() }
        loaderHideRunnable = r
        mainHandler.postDelayed(r, 1200L)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildPlayerUi() {
        playerContainer = PlayerHostLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            setBackgroundColor(Color.BLACK); elevation = dp(24).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = if (isPopupMode && !isCurrentlyInPip()) dp(18).toFloat() else 0f
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
            clipToOutline = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        playerWebView = createPlayerWebView().apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onStoryboardSpec(videoId: String, spec: String) {
                    if (videoId.length == 11 && spec.isNotBlank()) {
                        runOnUiThread {
                            if (::nativeVideoControls.isInitialized) {
                                nativeVideoControls.setStoryboardSpec(videoId, spec)
                            }
                        }
                    }
                }

                @JavascriptInterface
                fun onVideoState(videoId: String, title: String, channel: String, playing: Boolean, posMs: Long, durMs: Long, avatarUrl: String, desc: String) {
                    if (!isPlayerVisible) return
                    val switching = expectedWatchVid.length == 11 && SystemClock.uptimeMillis() < videoSwitchUntilMs
                    if (switching && videoId != expectedWatchVid) return
                    if (videoId == expectedWatchVid && expectedWatchVid.isNotEmpty()) {
                        videoSwitchUntilMs = 0L
                    }
                    if (pendingSeekTargetMs > 0L && videoId == pendingSeekVid && durMs > 0L) {
                        val applyMs = pendingSeekTargetMs.coerceIn(0L, (durMs - 1000L).coerceAtLeast(0L))
                        pendingSeekTargetMs = -1L; pendingSeekVid = ""
                        runOnUiThread { if (isPlayerVisible && !isPlayingLocalAudio && currentWatchVid == videoId) executeMediaCommand("SEEK", applyMs) }
                    }

                    val sameVid = (videoId == currentWatchVid && videoId.length == 11)
                    val isTransientZero = sameVid && PlayBridge.durationMs > 5000L && (durMs <= 0L || (posMs == 0L && PlayBridge.positionMs > 3000L && !playing))
                    val safePos = if (isTransientZero) PlayBridge.positionMs else posMs
                    val itemFallbackDur = if (currentWatchItem?.id == videoId) parseDurationLabelMs(currentWatchItem?.duration) else 0L
                    val safeDur = when { durMs > 0L -> durMs; sameVid && PlayBridge.durationMs > 0L -> PlayBridge.durationMs; itemFallbackDur > 0L -> itemFallbackDur; else -> 0L }
                    val safePlay = if (isTransientZero) PlayBridge.isPlaying else playing
                    val resumedFromPause = safePlay && !PlayBridge.isPlaying
                    PlayBridge.update(videoId, title, channel, safePlay, safePos, safeDur)
                    val nowUp = SystemClock.uptimeMillis()
                    if (videoId.length == 11 && safeDur > 15_000L && nowUp - lastProgressSaveMs > 3500L) {
                        lastProgressSaveMs = nowUp
                        WatchProgressStore.save(this@MainActivity, videoId, safePos, safeDur)
                    }
                    if (!isMusicMode && videoId.length == 11 && safeDur > 180_000L && safePos < 4_500L && autoResumedVids.add(videoId)) {
                        val resumeMs = WatchProgressStore.getResumeMs(this@MainActivity, videoId)
                        if (resumeMs > 8_000L && resumeMs < safeDur - 8_000L) {
                            runOnUiThread {
                                if (isPlayerVisible && !isPlayingLocalAudio && currentWatchVid == videoId) {
                                    executeMediaCommand("SEEK", resumeMs)
                                    val rs = resumeMs / 1000L
                                    val rh = rs / 3600L; val rm = (rs % 3600L) / 60L; val rsec = rs % 60L
                                    val rFmt = if (rh > 0L) String.format(java.util.Locale.US, "%d:%02d:%02d", rh, rm, rsec) else String.format(java.util.Locale.US, "%d:%02d", rm, rsec)
                                    Toast.makeText(this@MainActivity, "Resumed from $rFmt", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    runOnUiThread {
                        if (!isPlayerVisible) return@runOnUiThread
                        if (resumedFromPause) SoundEffectsEngine.onPlaybackResumed(this@MainActivity)
                        if ((videoId == expectedWatchVid || expectedWatchVid.isEmpty()) && (playing || posMs > 0L)) {
                            hidePulseLoader()
                        }
                        btnPopupPlayPause.setImageDrawable(if (safePlay) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
                        updatePopupProgress(safePos, safeDur)
                        if (::nativeVideoControls.isInitialized && !isPlayingLocalAudio) {
                            syncNativeVideoControlsLayout()
                            if (nativeVideoControls.visibility == View.VISIBLE) {
                                nativeVideoControls.setCurrentVideoId(videoId)
                                nativeVideoControls.updatePlayback(safePlay, safePos, safeDur)
                            }
                        }
                        if (playing && !PlayBridge.serviceRunning) startBackgroundService()
                        if (!isPopupMode && !url.orEmpty().contains("/shorts/") && videoId.length == 11) {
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
                                captionsActiveNow = false
                                if (::nativeVideoControls.isInitialized) nativeVideoControls.setCaptionsActive(false)
                                fsGestures?.resetZoom()
                                FastNativeDownloader.prefetchYouTubeAsync(videoId)
                                expectedWatchVid = videoId
                                currentWatchItem = VideoItem(
                                    id = videoId,
                                    title = title.ifBlank { currentWatchTitle },
                                    channel = channel.ifBlank { "YouTube" },
                                    meta = channel.ifBlank { "YouTube" },
                                    duration = "",
                                    thumbUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    channelThumbUrl = avatarUrl
                                )
                                watchDescView.visibility = View.GONE
                                watchTitleView.maxLines = 2
                                if (!avatarUrl.startsWith("http")) watchAvatarImg.setImageDrawable(null)
                                FeedPersonalizer.recordWatch(this@MainActivity, title.ifBlank { currentWatchTitle }, channel)
                                loadWatchRelated(videoId, currentWatchTitle)
                                scheduleDownloadPrefetch(videoId, title.ifBlank { currentWatchTitle }, channel, "")
                            }
                        }
                        if (isMusicMode) refreshMusicAndActionUi()
                    }
                }

                @JavascriptInterface
                fun onVideoEnded() {
                    runOnUiThread { handleVideoEnded() }
                }

                @JavascriptInterface
                fun onPrevRequested() {
                    runOnUiThread { executeMediaCommand("PREV", 0L) }
                }

                @JavascriptInterface
                fun toggleFullscreen(enter: Boolean) {
                    runOnUiThread { toggleNativeFullscreen(enter, fromAutoRotate = false) }
                }

                @JavascriptInterface
                fun onControlSparkle(xFrac: Float, yFrac: Float) {
                    runOnUiThread {
                        if (!isCurrentlyInPip() && isPlayerVisible && !isPopupMode && ::waterRippleOverlay.isInitialized) {
                            val loc = IntArray(2)
                            playerWebView.getLocationOnScreen(loc)
                            val sx = loc[0] + (xFrac.coerceIn(0f, 1f) * playerWebView.width)
                            val sy = loc[1] + (yFrac.coerceIn(0f, 1f) * playerWebView.height)
                            waterRippleOverlay.bringToFront()
                            waterRippleOverlay.spawn(sx, sy, 0.92f)
                        }
                    }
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
                            loopEnabled = loop || repeatMode == RepeatMode.ONE,
                            captionsEnabled = captionsActiveNow,
                            onSelectQuality = { q ->
                                playerWebView.evaluateJavascript("window.__ptSetQuality&&window.__ptSetQuality('$q');", null)
                                Toast.makeText(this@MainActivity, "Quality: ${VideoSettingsSheet.qualityLabel(q)}", Toast.LENGTH_SHORT).show()
                            },
                            onSelectSpeed = { sp ->
                                playerWebView.evaluateJavascript("window.__ptSetSpeed&&window.__ptSetSpeed($sp);", null)
                                Toast.makeText(this@MainActivity, "Speed: ${sp}x", Toast.LENGTH_SHORT).show()
                            },
                            onToggleLoop = { on ->
                                repeatMode = if (on) RepeatMode.ONE else RepeatMode.OFF
                                playerWebView.evaluateJavascript("window.__ptSetLoop&&window.__ptSetLoop($on);", null)
                                Toast.makeText(this@MainActivity, if (on) "Loop ON" else "Loop OFF", Toast.LENGTH_SHORT).show()
                                refreshMusicAndActionUi()
                            },
                            onToggleCaptions = { toggleCaptionsSmart() },
                            onRunControl = { cmd ->
                                when (cmd) {
                                    "next" -> executeMediaCommand("NEXT", 0L)
                                    "prev" -> executeMediaCommand("PREV", 0L)
                                    else -> playerWebView.evaluateJavascript("window.__ptRunControl&&window.__ptRunControl('$cmd');", null)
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
                    waterRippleOverlay.bringToFront()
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
                    if (u.contains("googlevideo.com/videoplayback") && capturedStreamUrls.size < 24) {
                        capturedStreamUrls.add(u)
                    }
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
                        syncWebLayoutClasses(url.contains("/shorts/"), isLandscapeNow())
                        if (repeatMode == RepeatMode.ONE) {
                            view?.evaluateJavascript("window.__ptSetLoop&&window.__ptSetLoop(true);", null)
                        }
                    }
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript("window.__ptKillChrome&&window.__ptKillChrome();", null)
                    if (!url.isNullOrBlank() && url != "about:blank" && !url.endsWith("/generate_204")) {
                        view?.evaluateJavascript(PlayerJsBuilder.build(AppPrefs.getQuality(this@MainActivity), AppPrefs.getSleepMinutes(this@MainActivity) * 60_000L), null)
                        syncWebLayoutClasses(url.contains("/shorts/"), isLandscapeNow())
                    }
                }
            }

            var downY = 0f; var downX = 0f; var canSwipe = false; var dragging = false; var swipedFs = false
            setOnTouchListener { v, ev ->
                val inShorts = url.orEmpty().contains("/shorts/")
                if (!isPopupMode && !inShorts && !isCurrentlyInPip() && !isFsScreenLocked && !isMusicMode) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = ev.rawY; downX = ev.rawX
                            dragging = false; swipedFs = false
                            val inLandSplit = isLandscapeNow() && !inAnyFullscreen()
                            val vh = if (inAnyFullscreen() || inLandSplit) v.height else portraitVideoHeight()
                            val inVideoX = if (inLandSplit) (ev.x < landscapeSplitVideoWidth()) else true
                            val localY = ev.y
                            val topGuard = if (inAnyFullscreen()) maxOf(dp(72), (vh * 0.20f).toInt()) else dp(46)
                            canSwipe = inVideoX && (localY > topGuard && ev.rawY > topGuard && localY < (vh - dp(50)))
                        }
                        MotionEvent.ACTION_MOVE -> if (canSwipe) {
                            val dy = ev.rawY - downY
                            val dx = abs(ev.rawX - downX)
                            if (inAnyFullscreen()) {
                                val fsDownThresh = maxOf(dp(128), (v.height * 0.32f).toInt())
                                if (!swipedFs && dy > fsDownThresh && dy > dx * 1.6f) {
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
                                    waterRippleOverlay.bringToFront()
                                    waterRippleOverlay.spawn(ev.rawX, ev.rawY, 1.15f)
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
                                    waterRippleOverlay.bringToFront()
                                    waterRippleOverlay.spawnTrail(ev.rawX, ev.rawY)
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
        nativeVideoControls = NativeVideoControlsOverlay(
            ctx = this,
            onPlayPause = { val playingNow = if (isPlayingLocalAudio) LocalAudioPlayer.isPlaying() else PlayBridge.isPlaying; executeMediaCommand(if (playingNow) "PAUSE" else "PLAY", 0L) },
            onNext = { executeMediaCommand("NEXT", 0L) },
            onPrev = { executeMediaCommand("PREV", 0L) },
            onSeekMs = { ms -> executeMediaCommand("SEEK", ms) },
            onSeekDeltaSec = { sec ->
                val msDelta = kotlin.math.abs(sec).toLong() * 1000L
                executeMediaCommand(if (sec >= 0) "FWD" else "REW", msDelta)
            },
            onToggleCaptions = { toggleCaptionsSmart() },
            onOpenAudioOutput = { AudioOutputSheet.show(this) },
            onOpenSettings = { playerWebView.evaluateJavascript("window.__ptOpenNativeSettings&&window.__ptOpenNativeSettings();", null) },
            onOpenCast = {
                TvCastManager.show(
                    this,
                    currentWatchVid,
                    currentWatchTitle.ifBlank { PlayBridge.title },
                    (PlayBridge.positionMs / 1000L).coerceAtLeast(0L)
                )
            },
            onSetSpeed = { spd ->
                playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){try{v.playbackRate=$spd;}catch(e){}}})();", null)
            },
            onSwipeFullscreen = { enterFs ->
                if (enterFs) {
                    if (!isNativeFullscreen) {
                        toggleNativeFullscreen(true)
                        syncNativeVideoControlsLayout()
                    }
                } else {
                    if (isNativeFullscreen) {
                        toggleNativeFullscreen(false)
                        syncNativeVideoControlsLayout()
                    } else if (customFullscreenView != null) {
                        exitLegacyCustomFullscreen()
                    } else if (::btnWatchMinimize.isInitialized) {
                        btnWatchMinimize.performClick()
                    }
                }
            },
            onPanDelta = { dx, dy ->
                if (currentZoomScale > 1.02f) {
                    videoPanX += dx
                    videoPanY += dy
                    applyNativeVideoTransform()
                }
            },
            onControlsVisibilityChanged = { shown ->
                syncFsLockBtnVisibility(shown)
            },
            isFullscreenProvider = { inAnyFullscreen() },
            onToggleFullscreen = {
                toggleNativeFullscreen(!isNativeFullscreen)
                syncNativeVideoControlsLayout()
            }
        ).apply {
            elevation = dp(4).toFloat()
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, portraitVideoHeight(), Gravity.TOP or Gravity.START)
        }
        playerContainer.addView(nativeVideoControls)

        playerPulseLoader = LiquidGlassVideoLoaderView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        playerContainer.addView(playerPulseLoader)

        watchDetailsPanel = FrameLayout(this).apply {
            isClickable = true; isFocusable = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = portraitVideoHeight()
            }
        }
        watchHeaderBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        watchAmbientGlow = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
        }
        watchHeaderBox.addView(watchAmbientGlow)

        watchMetaCard = GlassBlurLinearLayout(this).apply {
            blurCornerDp = 22f
            blurRadiusDp = 18f
            blurSourcesProvider = { listOf(watchRelatedRecycler) }
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(4), dp(10), dp(4))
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
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener { enterInAppPopup() }
        }
        btnWatchDownload = CircularDownloadButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            setOnClickListener { openDownloadSheetForCurrent() }
        }
        btnWatchMusic = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this)
            setOnClickListener { v -> IconMicroAnim.softPop(v); setMusicMode(true) }
        }
        btnWatchShare = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this)
            setOnClickListener { shareCurrentVideo() }
        }
        metaRow.addView(watchAvatarBox); metaRow.addView(watchChannelView)
        metaRow.addView(btnWatchDownload); metaRow.addView(btnWatchMusic); metaRow.addView(btnWatchShare); metaRow.addView(btnWatchMinimize)
        watchMetaCard.addView(metaRow)

        // YouTube + Samsung Music Quick Action Pill Bar
        val actionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun makeWatchPill(label: String, onClick: () -> Unit) = IconPillButton(this, label, onClick).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(7) }
        }
        pillMusicMode = makeWatchPill("Music") { setMusicMode(true) }
        pillDownload = makeWatchPill("Download") { openDownloadSheetForCurrent() }
        pillFavorite = makeWatchPill("Save") { toggleFavoriteCurrent() }
        pillEq = makeWatchPill("EQ") {
            SoundEffectsEngine.showEqualizerSheet(this) {
                refreshMusicAndActionUi()
                if (inAnyFullscreen()) applyFullscreenCutout(true)
            }
        }
        pillShuffle = makeWatchPill("Shuffle") { toggleShuffleMode() }
        pillRepeat = makeWatchPill("Repeat") { cycleRepeatMode() }
        pillAutoplay = makeWatchPill("Autoplay") { toggleAutoPlayMode() }
        pillSleep = makeWatchPill("Sleep") { cycleQuickSleepTimer() }
        actionRow.addView(pillFavorite); actionRow.addView(pillEq); actionRow.addView(pillRepeat); actionRow.addView(pillAutoplay); actionRow.addView(pillSleep)
        actionScroll.addView(actionRow)
        watchMetaCard.addView(actionScroll)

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
            setPadding(dp(13), dp(8), dp(13), dp(8)); minimumHeight = dp(36)
            AppTheme.attachBounce(this)
            setOnClickListener { openQueuePopup() }
        }
        upNextRow.addView(watchUpNextLabel); upNextRow.addView(btnWatchQueue)
        watchHeaderBox.addView(upNextRow)

        watchRelatedAdapter = VideoFeedAdapter(onMoreClick = { item -> showVideoOptions(item) }) { item ->
            openVideoInPlayer("https://m.youtube.com/watch?v=${item.id}", item)
        }
        watchRelatedRecycler = RecyclerView(this).apply {
            setHasFixedSize(true)
            setItemViewCacheSize(12)
            recycledViewPool.setMaxRecycledViews(0, 16)
            RubberBandPhysics.attach(this)
            layoutManager = LinearLayoutManager(this@MainActivity); adapter = watchRelatedAdapter
            clipToPadding = false; setPadding(0, dp(170), 0, dp(20))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (rv.scrollState == RecyclerView.SCROLL_STATE_IDLE) return
                    val atVeryTop = !rv.canScrollVertically(-1)
                    if (atVeryTop) {
                        watchHeaderPinnedOpen = false
                        setWatchExpandPillVisible(false, animate = true)
                        setWatchHeaderVisible(true, animate = true)
                        return
                    }
                    if (dy > dp(5)) {
                        watchHeaderPinnedOpen = false
                        if (watchHeaderVisible) setWatchHeaderVisible(false, animate = true)
                        if (watchExpandPillVisible) setWatchExpandPillVisible(false, animate = true)
                    } else if (dy < -dp(5)) {
                        if (!watchHeaderVisible && !watchHeaderPinnedOpen) {
                            setWatchExpandPillVisible(true, animate = true)
                        }
                    }
                }
            })
        }
        watchHeaderBox.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val hh = v.height
            if (hh > 0 && watchRelatedRecycler.paddingTop != hh) {
                val atTop = !watchRelatedRecycler.canScrollVertically(-1)
                watchRelatedRecycler.setPadding(0, hh, 0, dp(20))
                if (atTop) watchRelatedRecycler.scrollToPosition(0)
            }
        }
        btnExpandWatchIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) }
        }
        btnExpandWatchLabel = TextView(this).apply {
            text = "Controls & Info"; textSize = 12f; setTypeface(null, Typeface.BOLD); maxLines = 1
        }
        btnExpandWatchHeader = GlassBlurLinearLayout(this).apply {
            blurCornerDp = 24f; blurRadiusDp = 18f
            blurSourcesProvider = { listOf(watchRelatedRecycler) }
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            elevation = dp(10).toFloat(); visibility = View.GONE; alpha = 0f
            setPadding(dp(15), dp(8), dp(16), dp(8))
            addView(btnExpandWatchIcon); addView(btnExpandWatchLabel)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) }
            AppTheme.attachBounce(this); TouchSoundEngine.tagSound(this, TouchSoundEngine.SoundType.SHEET_OPEN)
            setOnClickListener { watchHeaderPinnedOpen = true; setWatchExpandPillVisible(false, animate = true); setWatchHeaderVisible(true, animate = true) }
        }
        watchDetailsPanel.addView(watchRelatedRecycler)
        watchDetailsPanel.addView(watchHeaderBox)
        watchDetailsPanel.addView(btnExpandWatchHeader)
        playerContainer.addView(watchDetailsPanel)

        // Samsung Music-Style Full-Screen Audio Mode Panel
        musicModeView = MusicModeView(
            ctx = this,
            onSwitchToVideo = {
                if (isPlayingLocalAudio) {
                    isMusicMode = false
                    FluidTransitions.collapseToBottom(musicModeView)
                    playerContainer.visibility = View.GONE
                    updateNavTabs("music")
                    openLocalMusicTab()
                    if (!isLocalMiniHidden) {
                        localMiniShadow.visibility = View.VISIBLE; localMiniShadow.bringToFront()
                        localMiniBar.visibility = View.VISIBLE; localMiniBar.bringToFront()
                    }
                    bottomPill.bringToFront()
                    waterRippleOverlay.bringToFront()
                } else {
                    setMusicMode(false)
                }
            },
            onMinimize = {
                if (isPlayingLocalAudio) {
                    setMusicMode(false)
                } else {
                    returnToMusicOnExpand = true
                    setMusicMode(false)
                    enterInAppPopup()
                }
            },
            onPlayPause = { val playingNow = if (isPlayingLocalAudio) LocalAudioPlayer.isPlaying() else PlayBridge.isPlaying; executeMediaCommand(if (playingNow) "PAUSE" else "PLAY", 0L) },
            onNext = { executeMediaCommand("NEXT", 0L) },
            onPrev = { executeMediaCommand("PREV", 0L) },
            onSeekMs = { ms -> executeMediaCommand("SEEK", ms) },
            onToggleShuffle = { toggleShuffleMode() },
            onCycleRepeat = { cycleRepeatMode() },
            onToggleFavorite = {
                if (isPlayingLocalAudio) {
                    LocalAudioPlayer.currentSong()?.let { s ->
                        LocalMusicFavStore.toggle(this, s.id)
                        refreshMusicAndActionUi()
                    }
                } else {
                    toggleFavoriteCurrent()
                }
            },
            onOpenEqualizer = { SoundEffectsEngine.showEqualizerSheet(this) { refreshMusicAndActionUi() } },
            onOpenAudioOutput = { AudioOutputSheet.show(this) },
            onOpenQueue = {
                if (isPlayingLocalAudio) {
                    val curId = LocalAudioPlayer.currentSong()?.id ?: -1L
                    LocalQueueSheet.show(this, localPlaylist.toList(), curId) { picked ->
                        playLocalSong(picked, localPlaylist.toList(), openFullPanel = true)
                    }
                } else {
                    openQueuePopup()
                }
            },
            onCycleSleep = { cycleQuickSleepTimer() },
            onToggleAutoPlay = { toggleAutoPlayMode() },
            onOpenVideoSettings = { playerWebView.evaluateJavascript("window.__ptOpenNativeSettings&&window.__ptOpenNativeSettings();", null) },
            onShare = { shareCurrentVideo() },
            onDownload = { openDownloadSheetForCurrent() }
        ).apply {
            visibility = View.GONE
            elevation = dp(16).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        musicModeView.elevation = dp(26).toFloat()
        playerContainer.addView(musicModeView)
        musicModeView.onMusicOverlayVisibilityChanged = { visible ->
            applyFullscreenCutout(inAnyFullscreen() && !visible)
        }

        // Fullscreen Touch Lock Controls (YouTube Screen Lock feature)
        btnFsLock = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.lock(dp(17), Color.WHITE, false))
            visibility = View.GONE
            elevation = dp(20).toFloat()
            background = PremiumGlass.oval(Color.parseColor("#7A1A1D28"), Color.parseColor("#6610121A"), Color.parseColor("#4DFFFFFF"), dp(1), true)
            layoutParams = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START).apply { setMargins(dp(14), dp(14), 0, 0) }
            AppTheme.attachBounce(this)
            setOnClickListener { setFsScreenLocked(true) }
        }
        fsLockShield = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true; isFocusable = true
            elevation = dp(22).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { showFsUnlockHint() }
        }
        fsUnlockPill = IconPillButton(this, "Tap to Unlock") { setFsScreenLocked(false) }.apply {
            setPadding(dp(16), dp(9), dp(18), dp(9))
            visibility = View.GONE
            update(
                UiIcons.lock(dp(16), Color.WHITE, true),
                "Screen Locked - Tap to Unlock",
                Color.WHITE,
                PremiumGlass.rect(Color.parseColor("#991A1D28"), Color.parseColor("#8810121A"), Color.parseColor("#52FFFFFF"), dp(22).toFloat(), dp(1), true)
            )
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(24)
            }
        }
        fsLockShield.addView(fsUnlockPill)
        playerContainer.addView(btnFsLock)
        playerContainer.addView(fsLockShield)

        // Popup Overlay with Side-Edge Docking Gesture
        popupOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        fun makeGlassPopupBtn(icon: Drawable, gravity: Int, onClick: () -> Unit): ImageView =
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER; setImageDrawable(icon)
                background = PremiumGlass.oval(Color.parseColor("#7A1A1D28"), Color.parseColor("#6610121A"), Color.parseColor("#4DFFFFFF"), dp(1), true)
                layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), gravity).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
                AppTheme.attachBounce(this); setOnClickListener { onClick() }
            }

        btnPopupPlayPause = makeGlassPopupBtn(AppIcons.pause(dp(18)), Gravity.TOP or Gravity.START) {
            executeMediaCommand(if (PlayBridge.isPlaying) "PAUSE" else "PLAY", 0L)
        }
        val btnClose = makeGlassPopupBtn(AppIcons.close(dp(16)), Gravity.TOP or Gravity.END) { closePlayer() }
        val btnPopupNext = makeGlassPopupBtn(UiIcons.skipNext(dp(15), Color.WHITE), Gravity.BOTTOM or Gravity.END) {
            executeMediaCommand("NEXT", 0L)
        }.apply {
            layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(6), dp(6), dp(6), dp(8)) }
        }
        val progressTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#38FFFFFF"))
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
            val rw = rootW()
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
                    val rawX = (ev.rawX + dX).coerceIn(-popW * 0.55f, rw - popW * 0.45f)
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
                            curX > (rw - popW + dockThreshold) -> dockPopupToSide(leftSide = false, yPos = playerContainer.y, animate = true)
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

        popupDockTab = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(UiIcons.chevronEdge(dp(16), Color.WHITE, false))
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

    private fun shareCurrentVideo() {
        if (isPlayingLocalAudio) {
            val song = LocalAudioPlayer.currentSong() ?: return
            try {
                val si = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/*"
                    putExtra(Intent.EXTRA_STREAM, song.contentUri)
                    putExtra(Intent.EXTRA_SUBJECT, song.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(si, "Share ${song.title}"))
            } catch (_: Exception) {
                Toast.makeText(this, "Cannot share this audio file", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val vid = currentWatchVid.ifBlank { PlayBridge.videoId }
        if (vid.length == 11) {
            InstagramShareSheet.show(
                this,
                videoId = vid,
                title = currentWatchTitle.ifBlank { PlayBridge.title },
                channel = PlayBridge.artist,
                thumbUrl = currentWatchItem?.thumbUrl.orEmpty()
            ) {
                if (inAnyFullscreen()) applyFullscreenCutout(true)
            }
        }
    }

    private fun toggleNativeFullscreen(enter: Boolean, fromAutoRotate: Boolean = false) {
        if (enter == isNativeFullscreen) return
        if (enter && isPopupMode) expandFromPopup()
        if (enter && isMusicMode) setMusicMode(false)
        val wasPlaying = PlayBridge.isPlaying
        lastFsToggleMs = SystemClock.uptimeMillis()
        val wasManualFromPort = fsEnteredByManual && !sawPhysicalLandInManualFs
        isNativeFullscreen = enter
        fsEnteredByManual = enter && !fromAutoRotate && !isLandscapeNow()
        sawPhysicalLandInManualFs = false

        val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+1500;" else ""
        playerWebView.evaluateJavascript("(function(){${lockJs}})();", null)

        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        if (enter) {
            updateWatchPanelLayout(hidePanel = true)
            fsGestures?.reset()
            fsGestures?.attachHud(playerContainer)
            applyFullscreenCutout(true)
            setFsLockUiVisible(true)
            syncWebLayoutClasses(inShorts, isLandscapeNow())
            if (!fromAutoRotate && !isLandscapeNow()) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else {
            fsGestures?.reset()
            setFsLockUiVisible(false)
            applyFullscreenZoom(false)
            applyFullscreenCutout(false)
            if (!fromAutoRotate && wasManualFromPort) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                mainHandler.postDelayed({
                    if (!inAnyFullscreen()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
                }, 1000L)
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
            }
            updateWatchPanelLayout(hidePanel = inShorts)
            syncWebLayoutClasses(inShorts, isLandscapeNow())
            if (!inShorts) {
                watchDetailsPanel.animate().cancel()
                watchDetailsPanel.alpha = 0f
                if (isLandscapeNow()) {
                    watchDetailsPanel.translationX = dp(60).toFloat()
                    watchDetailsPanel.translationY = 0f
                    watchDetailsPanel.animate().alpha(1f).translationX(0f).setDuration(260L).setInterpolator(DecelerateInterpolator(2.0f)).start()
                } else {
                    watchDetailsPanel.translationX = 0f
                    watchDetailsPanel.translationY = dp(42).toFloat()
                    watchDetailsPanel.animate().alpha(1f).translationY(0f).setDuration(260L).setInterpolator(DecelerateInterpolator(2.0f)).start()
                }
            }
        }
        updatePipParams()
        playerWebView.postDelayed({
            val playFix = if (wasPlaying) "if(window.__ptSafePlay)window.__ptSafePlay();" else ""
            playerWebView.evaluateJavascript("(function(){window.dispatchEvent(new Event('resize'));$playFix})();", null)
        }, 200L)
    }

    private fun exitLegacyCustomFullscreen() {
        val wasPlaying = PlayBridge.isPlaying
        lastFsToggleMs = SystemClock.uptimeMillis()
        fullscreenContainer.removeAllViews(); fullscreenContainer.visibility = View.GONE
        fsGestures?.reset(); applyFullscreenZoom(false)
        customFullscreenView = null
        try { customViewCallback?.onCustomViewHidden() } catch (_: Exception) {}
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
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
                    isFsScreenLocked -> showFsUnlockHint()
                    isNativeFullscreen -> toggleNativeFullscreen(false, fromAutoRotate = false)
                    customFullscreenView != null -> exitLegacyCustomFullscreen()
                    searchOverlay.visibility == View.VISIBLE -> closeSearchOverlay()
                    isMusicMode -> setMusicMode(false)
                    isPlayerVisible && !isPopupMode && !isHiddenBgAudio -> {
                        val curUrl = playerWebView.url.orEmpty()
                        if (curUrl.contains("/shorts/")) closePlayer() else enterInAppPopup()
                    }
                    activeTab == "music" || activeTab == "download" -> {
                        showHomeTabUi()
                        updateNavTabs("home")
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

    private fun applyResponsiveWindowLayout(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val compactW = w < dp(320)
        val compactH = h < dp(480)

        if (::bottomPill.isInitialized) {
            val wantW = (w - dp(24)).coerceIn(dp(196), dp(288))
            val wantH = if (compactH) dp(50) else dp(56)
            (bottomPill.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                if (lp.width != wantW || lp.height != wantH) {
                    lp.width = wantW
                    lp.height = wantH
                    bottomPill.layoutParams = lp
                    bottomPill.post {
                        val idx = when (activeTab) { "download" -> 2; "music" -> 1; else -> 0 }
                        (bottomPill as? ElasticLiquidNavContainer)?.glideToIndex(idx, animate = false)
                    }
                }
            }
        }

        if (::topBar.isInitialized) {
            val hPad = if (compactW) dp(8) else dp(12)
            if (topBar.paddingLeft != hPad) topBar.setPadding(hPad, dp(6), hPad, dp(6))
            topTitle.textSize = if (compactW) 16f else 19f
        }

        if (::musicModeView.isInitialized) {
            musicModeView.applyResponsiveSize(w, h)
        }

        val landNow = isLandscapeNow()
        updateBrowseLayoutForOrientation(landNow, animate = false)
        if (isPlayerVisible && isPopupMode && !isPopupDocked) {
            syncPopupGeometry(animate = false)
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isCurrentlyInPip()) return
        if (isInMultiWindowMode) {
            sysTopInset = 0
            applySystemBarInsets()
        }
        ViewCompat.requestApplyInsets(rootContainer)
        rootContainer.post {
            if (!isCurrentlyInPip() && rootContainer.width > 0 && rootContainer.height > 0) {
                applyResponsiveWindowLayout(rootContainer.width, rootContainer.height)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isCurrentlyInPip()) return
        ViewCompat.requestApplyInsets(rootContainer)
        val isLand = isLandscapeNow(newConfig)
        applyTheme()
        updateBrowseLayoutForOrientation(isLand, animate = false)

        if (isPlayerVisible && !isPopupMode && !isMusicMode && !playerWebView.url.orEmpty().contains("/shorts/")) {
            val wasPlaying = PlayBridge.isPlaying
            if (wasPlaying) {
                playerWebView.evaluateJavascript("window.__ptTransitionLockUntil=Date.now()+1400;", null)
            }
            if (!isLand && isNativeFullscreen && !isFsScreenLocked) {
                isNativeFullscreen = false
                fsEnteredByManual = false
                fsGestures?.reset()
                setFsLockUiVisible(false)
                applyFullscreenZoom(false)
                applyFullscreenCutout(false)
            }
            val hidePanel = isNativeFullscreen
            setWatchHeaderVisible(true, animate = false)
            updateWatchPanelLayout(hidePanel, forceLand = isLand)
            syncWebLayoutClasses(inShorts = false, isLand = isLand)
            watchDetailsPanel.animate().cancel()
            watchDetailsPanel.translationX = 0f
            watchDetailsPanel.translationY = 0f
            watchDetailsPanel.alpha = 1f

            val resyncWatch = {
                if (isPlayerVisible && !isPopupMode && !isMusicMode && !isCurrentlyInPip()) {
                    val landNow = isLandscapeNow()
                    setWatchHeaderVisible(true, animate = false)
                    updateWatchPanelLayout(isNativeFullscreen, forceLand = landNow)
                    syncWebLayoutClasses(inShorts = false, isLand = landNow)
                    syncPlayerWebTopInset()
                    syncNativeVideoControlsLayout()
                    updatePipParams()
                }
            }
            rootContainer.post(resyncWatch)
            rootContainer.postDelayed(resyncWatch, 180L)
        }
        if (isPopupMode) {
            rootContainer.post {
                if (isPlayerVisible && isPopupMode && !isCurrentlyInPip()) {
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

    private fun openVideoInPlayer(url: String, item: VideoItem? = null, recordHistory: Boolean = true) {
        captionReqGen++
        captionsActiveNow = false
        pendingSeekTargetMs = -1L; pendingSeekVid = ""
        if (::nativeVideoControls.isInitialized) nativeVideoControls.setCaptionsActive(false)
        if (::playerWebView.isInitialized) playerWebView.evaluateJavascript("window.__ptCaptionsOn=false;if(window.__ptStopNativeCc)window.__ptStopNativeCc();document.documentElement.classList.add('pt-cc-off');", null)
        if (isPlayingLocalAudio) {
            LocalAudioPlayer.stop()
            isPlayingLocalAudio = false
            isLocalMiniHidden = false
            PlayBridge.localArtwork = null
            if (::localMusicPanel.isInitialized) {
                localMusicPanel.setPlayingSongId(-1L)
                localMusicPanel.setPlaybackPlaying(false)
            }
            if (::localMiniBar.isInitialized) localMiniBar.visibility = View.GONE
            if (::localMiniShadow.isInitialized) localMiniShadow.visibility = View.GONE
            if (::musicModeView.isInitialized) musicModeView.setLocalSongMode(false, null)
        }
        autoResumedVids.clear()
        if (::nativeVideoControls.isInitialized && !isMusicMode) {
            nativeVideoControls.visibility = View.VISIBLE
            nativeVideoControls.bringToFront()
            nativeVideoControls.showTemporarily()
        }
        val inPipNow = isCurrentlyInPip()
        if (!inPipNow) closeSearchOverlay()

        val fullUrl = if (url.startsWith("http")) url else "https://m.youtube.com$url"
        val inShorts = fullUrl.contains("/shorts/")
        val targetVid = item?.id?.takeIf { it.length == 11 }
            ?: try { Uri.parse(fullUrl).getQueryParameter("v").orEmpty() } catch (_: Exception) { "" }

        if (isPlayerVisible && !inShorts && targetVid.length == 11 && targetVid == currentWatchVid &&
            playerWebView.url.orEmpty().contains(targetVid)
        ) {
            if (!inPipNow) {
                if (isHiddenBgAudio) restoreFromHiddenBgAudio()
                else if (isPopupMode) expandFromPopup()
            }
            return
        }

        if (recordHistory && currentWatchVid.length == 11 && currentWatchVid != targetVid) {
            val prev = currentWatchItem ?: VideoItem(
                id = currentWatchVid,
                title = currentWatchTitle.ifBlank { PlayBridge.title },
                channel = PlayBridge.artist,
                meta = PlayBridge.artist,
                duration = "",
                thumbUrl = "https://i.ytimg.com/vi/$currentWatchVid/hqdefault.jpg",
                channelThumbUrl = ""
            )
            if (sessionHistory.lastOrNull()?.id != prev.id) {
                sessionHistory.addLast(prev)
                while (sessionHistory.size > 25) sessionHistory.removeFirst()
            }
        }

        if (!inPipNow && customFullscreenView != null) exitLegacyCustomFullscreen()
        capturedStreamUrls.clear()
        val wasPlayerAlreadyOpen = playerContainer.visibility == View.VISIBLE && !isPopupMode && !isHiddenBgAudio
        isPlayerVisible = true
        isPopupMode = false
        isPopupDocked = false
        isHiddenBgAudio = false
        btnNowPlayingBg.visibility = View.GONE
        playerContainer.isClickable = true
        playerContainer.isFocusable = true
        popupDockTab.visibility = View.GONE
        popupOverlay.visibility = View.GONE

        if (!inShorts) {
            currentWatchVid = targetVid
            expectedWatchVid = targetVid
            videoSwitchUntilMs = SystemClock.uptimeMillis() + 5000L
            currentWatchTitle = item?.title.orEmpty()
            currentWatchItem = item
            watchTitleView.text = item?.title?.ifBlank { "Loading..." } ?: "Loading..."
            watchTitleView.maxLines = 2
            watchDescView.visibility = View.GONE
            setWatchHeaderVisible(true, animate = false)
            updateWatchDownloadRing()
            scheduleDownloadPrefetch(targetVid, item?.title.orEmpty(), item?.channel.orEmpty(), item?.thumbUrl.orEmpty())
            watchChannelView.text = item?.meta?.ifBlank { item.channel } ?: "YouTube"
            watchAvatarLetter.text = item?.channel?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
            ThumbLoader.load(item?.channelThumbUrl.orEmpty(), watchAvatarImg)
            currentRelatedItems.clear()
            watchRelatedAdapter.submit(emptyList())
            if (targetVid.length == 11) {
                if (item != null) FeedPersonalizer.recordWatch(this, item.title, item.channel)
                val initDur = parseDurationLabelMs(item?.duration)
                PlayBridge.update(targetVid, item?.title.orEmpty().ifBlank { "PlayTube" }, item?.channel.orEmpty().ifBlank { "YouTube" }, true, 0L, initDur)
                loadWatchRelated(targetVid, currentWatchTitle)
            }
        } else {
            isMusicMode = false
            FluidTransitions.collapseToBottom(musicModeView)
            currentWatchVid = ""
            expectedWatchVid = ""
            currentWatchItem = null
            videoSwitchUntilMs = 0L
        }

        if (inPipNow) {
            prepareFullBleedPipSurface(wasPlaying = true)
            if (!isMusicMode) showPulseLoader(inShorts = true)
            playerWebView.stopLoading()
            playerWebView.evaluateJavascript(
                "(function(){try{window.__ptTransitionLockUntil=Date.now()+2800;window.__ptInPip=true;window.__ptExplicitPause=false;window.__ptUserMuted=false;window.__ptUnmutedVid='';window.__ptAutoStartedVid='';var v=document.querySelector('video');if(v){v.pause();v.removeAttribute('src');v.load();}}catch(e){}})();",
                null
            )
            syncWebLayoutClasses(inShorts, isLandscapeNow())
            playerWebView.onResume()
            playerWebView.resumeTimers()
            playerWebView.loadUrl(fullUrl)
            updatePipParams()
            return
        }

        isNativeFullscreen = false
        fsEnteredByManual = false
        setFsLockUiVisible(false)

        playerContainer.animate().cancel()
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
        playerContainer.setBackgroundColor(Color.BLACK)
        playerWebView.visibility = View.VISIBLE
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { topMargin = watchTopInset() }
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        updateWatchPanelLayout(hidePanel = inShorts || isMusicMode)
        applyFullscreenCutout(false)
        refreshMusicAndActionUi()

        if (!isMusicMode) showPulseLoader(inShorts)
        playerContainer.visibility = View.VISIBLE
        playerContainer.elevation = dp(24).toFloat()
        playerContainer.bringToFront()
        if (isMusicMode) musicModeView.bringToFront()
        waterRippleOverlay.bringToFront()
        if (wasPlayerAlreadyOpen) {
            playerContainer.alpha = 1f
            playerContainer.translationY = 0f
        } else {
            playerContainer.alpha = 0.2f; playerContainer.translationY = dp(100).toFloat()
            playerContainer.animate().alpha(1f).translationY(0f).setDuration(250L).setInterpolator(DecelerateInterpolator(2.1f)).start()
        }

        if (!inShorts && !isMusicMode) {
            watchDetailsPanel.animate().cancel()
            watchDetailsPanel.alpha = 0f
            if (isLandscapeNow()) {
                watchDetailsPanel.translationX = dp(52).toFloat(); watchDetailsPanel.translationY = 0f
                watchDetailsPanel.animate().alpha(1f).translationX(0f).setStartDelay(40L).setDuration(250L).setInterpolator(DecelerateInterpolator(2.0f)).start()
            } else {
                watchDetailsPanel.translationX = 0f; watchDetailsPanel.translationY = dp(46).toFloat()
                watchDetailsPanel.animate().alpha(1f).translationY(0f).setStartDelay(40L).setDuration(250L).setInterpolator(DecelerateInterpolator(2.0f)).start()
            }
        }

        playerWebView.stopLoading()
        playerWebView.evaluateJavascript(
            "(function(){try{window.__ptTransitionLockUntil=0;window.__ptInPip=false;window.__ptExplicitPause=false;window.__ptUserMuted=false;window.__ptUnmutedVid='';window.__ptAutoStartedVid='';var v=document.querySelector('video');if(v){v.pause();v.removeAttribute('src');v.load();}}catch(e){}})();",
            null
        )
        syncWebLayoutClasses(inShorts, isLandscapeNow())
        playerWebView.onResume()
        playerWebView.resumeTimers()
        playerWebView.loadUrl(fullUrl)
        updatePipParams()
    }

    private fun enterInAppPopup() {
        if (!isPlayerVisible) return
        if (isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()
        if (isMusicMode) {
            returnToMusicOnExpand = true
            isMusicMode = false
            FluidTransitions.collapseToBottom(musicModeView)
        }

        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = true
        playerContainer.clipToOutline = true
        isPopupDocked = false
        popupDockTab.visibility = View.GONE
        when (activeTab) {
            "music" -> openLocalMusicTab()
            "download" -> openDownloadTab()
            else -> {
                showHomeTabUi()
                updateNavTabs("home")
            }
        }
        updateWatchPanelLayout(hidePanel = true)

        btnPopupPlayPause.setImageDrawable(if (wasPlaying) AppIcons.pause(dp(18)) else AppIcons.play(dp(18)))
        updatePopupProgress(PlayBridge.positionMs, PlayBridge.durationMs)
        syncPopupGeometry(animate = true)

        popupOverlay.animate().cancel()
        popupOverlay.alpha = 0f; popupOverlay.visibility = View.VISIBLE; popupOverlay.bringToFront()
        waterRippleOverlay.bringToFront()
        popupOverlay.animate().alpha(1f).setStartDelay(60L).setDuration(200L).start()

        syncWebLayoutClasses(inShorts = false, isLand = isLandscapeNow())
        playerWebView.evaluateJavascript("window.scrollTo(0,0);", null)
        updatePipParams()
    }

    private fun expandFromPopup() {
        val fromY = if (isPopupDocked) popupDockTab.y else playerContainer.y
        isPopupMode = false
        playerContainer.clipToOutline = false
        isPopupDocked = false
        popupDockTab.visibility = View.GONE
        popupOverlay.visibility = View.GONE

        val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
        isNativeFullscreen = false
        applyFullscreenCutout(false)

        playerWebView.visibility = View.VISIBLE
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { topMargin = if (returnToMusicOnExpand || inShorts) 0 else watchTopInset() }

        playerContainer.animate().cancel()
        playerContainer.visibility = View.VISIBLE
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.invalidateOutline()
        playerContainer.translationX = 0f
        playerContainer.translationY = (fromY * 0.22f).coerceIn(dp(40).toFloat(), dp(110).toFloat())
        playerContainer.alpha = 0.72f
        playerContainer.bringToFront()
        waterRippleOverlay.bringToFront()
        playerContainer.animate().translationY(0f).alpha(1f).setDuration(250L).setInterpolator(DecelerateInterpolator(2.1f)).start()

        if (returnToMusicOnExpand && !inShorts) {
            returnToMusicOnExpand = false
            setMusicMode(true)
        } else {
            updateWatchPanelLayout(hidePanel = inShorts)
            if (!inShorts) {
                watchDetailsPanel.animate().cancel()
                watchDetailsPanel.alpha = 0f
                if (isLandscapeNow()) {
                    watchDetailsPanel.translationX = dp(48).toFloat(); watchDetailsPanel.translationY = 0f
                    watchDetailsPanel.animate().alpha(1f).translationX(0f).setStartDelay(35L).setDuration(240L).setInterpolator(DecelerateInterpolator(2.0f)).start()
                } else {
                    watchDetailsPanel.translationX = 0f; watchDetailsPanel.translationY = dp(48).toFloat()
                    watchDetailsPanel.animate().alpha(1f).translationY(0f).setStartDelay(35L).setDuration(240L).setInterpolator(DecelerateInterpolator(2.0f)).start()
                }
            }
        }

        syncWebLayoutClasses(inShorts, isLandscapeNow())
        updatePipParams()
    }

    private fun hidePopupKeepAudio() {
        if (!isPlayerVisible) return
        val wasPlaying = PlayBridge.isPlaying
        isPopupMode = false
        isPopupDocked = false
        isHiddenBgAudio = true
        popupDockTab.visibility = View.GONE
        popupOverlay.visibility = View.GONE
        watchDetailsPanel.visibility = View.GONE
        musicModeView.visibility = View.GONE
        btnNowPlayingBg.visibility = View.VISIBLE

        // Keep WebView attached & VISIBLE (1x1 offscreen, alpha=0) so audio NEVER pauses!
        playerContainer.animate().cancel()
        playerContainer.isClickable = false
        playerContainer.isFocusable = false
        playerContainer.alpha = 0f
        playerContainer.x = -dp(20).toFloat()
        playerContainer.y = -dp(20).toFloat()
        playerContainer.layoutParams = FrameLayout.LayoutParams(1, 1)
        playerContainer.visibility = View.VISIBLE

        if (!PlayBridge.serviceRunning) startBackgroundService()
        playerWebView.onResume()
        playerWebView.resumeTimers()
        if (wasPlaying) {
            playerWebView.evaluateJavascript("(function(){window.__ptTransitionLockUntil=Date.now()+2800;if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();})();", null)
        }
        updatePipParams()
        Toast.makeText(this, "Playing in background (clear notification to stop)", Toast.LENGTH_SHORT).show()
    }

    private fun restoreFromHiddenBgAudio() {
        if (!isPlayerVisible) return
        isHiddenBgAudio = false
        isPopupMode = false
        isPopupDocked = false
        btnNowPlayingBg.visibility = View.GONE
        playerContainer.isClickable = true
        playerContainer.isFocusable = true
        playerContainer.visibility = View.VISIBLE
        playerContainer.bringToFront()
        waterRippleOverlay.bringToFront()
        reconcileUiState()
    }

    private fun closePlayer() {
        resumeLocalAfterYtQueue = false
        localNextQueue.clear()
        if (isNativeFullscreen) toggleNativeFullscreen(false, fromAutoRotate = false)
        if (customFullscreenView != null) exitLegacyCustomFullscreen()

        isPlayerVisible = false
        isPopupMode = false
        isPopupDocked = false
        isHiddenBgAudio = false
        btnNowPlayingBg.visibility = View.GONE
        playerContainer.isClickable = true
        playerContainer.isFocusable = true
        isMusicMode = false
        returnToMusicOnExpand = false
        wasPlayingBeforeStop = false
        currentWatchVid = ""
        expectedWatchVid = ""
        currentWatchItem = null
        videoSwitchUntilMs = 0L
        popupDockTab.visibility = View.GONE
        musicModeView.visibility = View.GONE
        setFsLockUiVisible(false)
        hidePulseLoader()
        when (activeTab) {
            "music" -> openLocalMusicTab()
            "download" -> openDownloadTab()
            else -> {
                showHomeTabUi()
                updateNavTabs("home")
            }
        }
        playerWebView.visibility = View.VISIBLE
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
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
        currentRelatedItems.clear()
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

    private fun handleVideoEnded() {
        if (repeatMode == RepeatMode.ONE) {
            executeMediaCommand("SEEK", 0L)
            executeMediaCommand("PLAY", 0L)
            return
        }
        if (playQueue.isNotEmpty() || isAutoPlayEnabled) {
            playNextSmart()
        }
    }

    private fun playNextSmart() {
        if (playQueue.isNotEmpty()) {
            if (repeatMode == RepeatMode.ALL) {
                currentWatchItem?.let { finished ->
                    if (playQueue.none { it.id == finished.id }) playQueue.add(finished)
                }
            }
            val pickIdx = if (isShuffleEnabled && playQueue.size > 1) Random.nextInt(playQueue.size) else 0
            val next = playQueue.removeAt(pickIdx)
            updateQueueBadge()
            openVideoInPlayer("https://m.youtube.com/watch?v=${next.id}", next)
            return
        }
        val candidates = currentRelatedItems.filter { it.id != currentWatchVid }
        if (candidates.isNotEmpty()) {
            val relNext = if (isShuffleEnabled && candidates.size > 1) candidates[Random.nextInt(candidates.size)] else candidates.first()
            openVideoInPlayer("https://m.youtube.com/watch?v=${relNext.id}", relNext)
            return
        }
        playerWebView.evaluateJavascript("(function(){var b=document.querySelector('.ytp-next-button, button[aria-label*=\"Next\" i]');if(b){b.click();}else{var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=v.duration-0.5;}}})();", null)
    }

    private fun executeMediaCommand(cmd: String, argMs: Long) {
        if (isPlayingLocalAudio) {
            handleLocalMediaCommand(cmd, argMs)
            return
        }
        when (cmd) {
            "STOP" -> closePlayer()
            "PLAY" -> {
                PlayBridge.updatePlayStateImmediate(true)
                SoundEffectsEngine.onPlaybackResumed(this)
                btnPopupPlayPause.setImageDrawable(AppIcons.pause(dp(18)))
                if (::nativeVideoControls.isInitialized) nativeVideoControls.updatePlayback(true, PlayBridge.positionMs, PlayBridge.durationMs)
                playerWebView.onResume()
                playerWebView.resumeTimers()
                playerWebView.evaluateJavascript("(function(){window.__ptExplicitPause=false;window.__ptShouldKeepPlaying=true;window.__ptTransitionLockUntil=Date.now()+4000;if(window.__ptSafePlay)window.__ptSafePlay();var v=document.querySelector('video');if(v&&v.paused){try{v.play();}catch(e){}}})();", null)
                if (isMusicMode) refreshMusicAndActionUi()
            }
            "PAUSE" -> {
                PlayBridge.updatePlayStateImmediate(false)
                btnPopupPlayPause.setImageDrawable(AppIcons.play(dp(18)))
                if (::nativeVideoControls.isInitialized) nativeVideoControls.updatePlayback(false, PlayBridge.positionMs, PlayBridge.durationMs)
                playerWebView.evaluateJavascript("(function(){window.__ptExplicitPause=true;window.__ptShouldKeepPlaying=false;window.__ptTransitionLockUntil=0;var p=document.querySelector('#movie_player,.html5-video-player');if(p&&typeof p.pauseVideo==='function'){try{p.pauseVideo();}catch(e){}}var v=document.querySelector('video');if(v&&!v.paused)v.pause();})();", null)
                refreshMusicAndActionUi()
            }
            "NEXT" -> playNextSmart()
            "PREV" -> {
                if (sessionHistory.isNotEmpty()) {
                    val prev = sessionHistory.removeLast()
                    openVideoInPlayer("https://m.youtube.com/watch?v=${prev.id}", prev, recordHistory = false)
                } else {
                    PlayBridge.updatePositionImmediate(0L)
                    playerWebView.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=0;if(window.__ptSafePlay)window.__ptSafePlay();}})();", null)
                    if (isMusicMode) refreshMusicAndActionUi()
                }
            }
            "SEEK" -> {
                val clamped = argMs.coerceAtLeast(0L)
                if (expectedWatchVid.length == 11 && SystemClock.uptimeMillis() < videoSwitchUntilMs) { pendingSeekVid = expectedWatchVid; pendingSeekTargetMs = clamped }
                else { pendingSeekVid = ""; pendingSeekTargetMs = -1L }
                PlayBridge.updatePositionImmediate(clamped)
                if (::nativeVideoControls.isInitialized) nativeVideoControls.updatePlayback(PlayBridge.isPlaying, clamped, PlayBridge.durationMs)
                val sec = clamped / 1000.0
                playerWebView.evaluateJavascript("(function(){var t=$sec;var p=document.querySelector('#movie_player,.html5-video-player');if(p&&typeof p.seekTo==='function'){try{p.seekTo(t,true);}catch(e){}}var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=Math.max(0,Math.min(v.duration-0.2,t));}})();", null)
                if (isMusicMode) refreshMusicAndActionUi()
            }
            "FWD" -> {
                val step = if (argMs > 0L) argMs else 10_000L
                val target = (PlayBridge.positionMs + step).coerceAtMost(PlayBridge.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                PlayBridge.updatePositionImmediate(target)
                if (::nativeVideoControls.isInitialized) nativeVideoControls.updatePlayback(PlayBridge.isPlaying, target, PlayBridge.durationMs)
                val dSec = step / 1000.0
                playerWebView.evaluateJavascript("(function(){var p=document.querySelector('#movie_player,.html5-video-player');var v=document.querySelector('video');var cur=(p&&typeof p.getCurrentTime==='function')?p.getCurrentTime():(v?v.currentTime:0);var dur=(p&&typeof p.getDuration==='function')?p.getDuration():(v&&isFinite(v.duration)?v.duration:0);var t=(dur>0)?Math.min(dur-0.2,cur+$dSec):(cur+$dSec);if(p&&typeof p.seekTo==='function'){try{p.seekTo(t,true);}catch(e){}}if(v&&isFinite(v.duration)){v.currentTime=Math.max(0,Math.min(v.duration-0.2,t));}})();", null)
            }
            "REW" -> {
                val step = if (argMs > 0L) argMs else 10_000L
                val target = (PlayBridge.positionMs - step).coerceAtLeast(0L)
                PlayBridge.updatePositionImmediate(target)
                if (::nativeVideoControls.isInitialized) nativeVideoControls.updatePlayback(PlayBridge.isPlaying, target, PlayBridge.durationMs)
                val dSec = step / 1000.0
                playerWebView.evaluateJavascript("(function(){var p=document.querySelector('#movie_player,.html5-video-player');var v=document.querySelector('video');var cur=(p&&typeof p.getCurrentTime==='function')?p.getCurrentTime():(v?v.currentTime:0);var t=Math.max(0,cur-$dSec);if(p&&typeof p.seekTo==='function'){try{p.seekTo(t,true);}catch(e){}}if(v){v.currentTime=t;}})();", null)
            }
        }
    }

    private fun toggleCaptionsSmart() {
        val vid = currentWatchVid.ifBlank { PlayBridge.videoId }
        val gen = ++captionReqGen
        if (captionsActiveNow) {
            captionsActiveNow = false
            if (::nativeVideoControls.isInitialized) {
                nativeVideoControls.setCaptionsActive(false)
                nativeVideoControls.showActionFeedback("CC OFF")
            }
            playerWebView.evaluateJavascript("(function(){window.__ptCaptionsOn=false;if(window.__ptStopNativeCc)window.__ptStopNativeCc();document.documentElement.classList.add('pt-cc-off');var p=document.querySelector('#movie_player,.html5-video-player');if(p&&p.setOption){try{p.setOption('captions','track',{});p.setOption('cc','track',{});}catch(e){}}})();", null)
            return
        }
        if (vid.length != 11) {
            if (::nativeVideoControls.isInitialized) nativeVideoControls.showActionFeedback("No captions available")
            return
        }
        captionsActiveNow = true
        if (::nativeVideoControls.isInitialized) {
            nativeVideoControls.setCurrentVideoId(vid)
            nativeVideoControls.setCaptionsActive(true)
            nativeVideoControls.showActionFeedback("CC Loading...")
        }
        playerWebView.evaluateJavascript("document.documentElement.classList.add('pt-cc-off');if(window.__ptStopNativeCc)window.__ptStopNativeCc();", null)
        NativeCaptionEngine.fetchAsync(vid) { loaded ->
            if (gen != captionReqGen || !captionsActiveNow) return@fetchAsync
            if (loaded != null && loaded.cues.isNotEmpty()) {
                if (::nativeVideoControls.isInitialized) {
                    nativeVideoControls.setCurrentVideoId(vid)
                    nativeVideoControls.setCaptionsActive(true)
                    nativeVideoControls.refreshCaptionText()
                    nativeVideoControls.showActionFeedback("CC ON • ${loaded.langLabel}")
                }
            } else {
                playerWebView.evaluateJavascript("(function(){document.documentElement.classList.remove('pt-cc-off');return window.__ptToggleCaptions?window.__ptToggleCaptions():'NONE';})()") { raw ->
                    if (gen != captionReqGen) return@evaluateJavascript
                    val res = raw.orEmpty().trim().trim('"')
                    runOnUiThread {
                        if (res.startsWith("ON")) {
                            val lang = res.substringAfter(":", "").ifBlank { "ON" }
                            captionsActiveNow = true
                            if (::nativeVideoControls.isInitialized) {
                                nativeVideoControls.setCaptionsActive(true)
                                nativeVideoControls.showActionFeedback("CC ON • $lang")
                            }
                        } else {
                            captionsActiveNow = false
                            if (::nativeVideoControls.isInitialized) {
                                nativeVideoControls.setCaptionsActive(false)
                                nativeVideoControls.showActionFeedback("No captions available")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun prepareFullBleedPipSurface(wasPlaying: Boolean) {
        nativeShell.visibility = View.GONE
        popupDockTab.visibility = View.GONE
        isPopupDocked = false
        popupOverlay.visibility = View.GONE
        watchDetailsPanel.visibility = View.GONE
        musicModeView.visibility = View.GONE
        if (::nativeVideoControls.isInitialized) nativeVideoControls.visibility = View.GONE
        setFsLockUiVisible(false)
        rootContainer.setBackgroundColor(Color.BLACK)
        applyFullscreenCutout(true)

        playerContainer.animate().cancel()
        playerContainer.clipToOutline = false
        playerWebView.visibility = View.VISIBLE
        playerWebView.pivotX = 0f; playerWebView.pivotY = 0f
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        playerWebView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.x = 0f; playerContainer.y = 0f
        playerContainer.translationX = 0f; playerContainer.translationY = 0f
        playerContainer.scaleX = 1f; playerContainer.scaleY = 1f; playerContainer.alpha = 1f
        playerContainer.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        playerContainer.visibility = View.VISIBLE

        val lockJs = if (wasPlaying) "window.__ptTransitionLockUntil=Date.now()+2200;" else ""
        playerWebView.evaluateJavascript("(function(){window.__ptInPip=true;window.__ptExplicitPause=${if (wasPlaying) "false" else "true"};${lockJs}document.documentElement.classList.remove('pt-popup-mode','pt-land-split','pt-native-fs','pt-zoom-fill');document.documentElement.classList.add('pt-pip-mode');})();", null)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val inShorts = playerWebView.url.orEmpty().contains("/shorts/")
            if (isPlayerVisible && PlayBridge.isPlaying && !inShorts && !isHiddenBgAudio) {
                prepareFullBleedPipSurface(wasPlaying = true)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    try { buildPipParams(canAutoPip = true)?.let { enterPictureInPictureMode(it) } } catch (_: Exception) {}
                }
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
            updatePipParams()
            if (wasPlaying) {
                playerWebView.postDelayed({
                    if (isCurrentlyInPip()) {
                        playerWebView.onResume(); playerWebView.resumeTimers()
                        playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                    }
                }, 160L)
                playerWebView.postDelayed({
                    if (isCurrentlyInPip()) {
                        playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                    }
                }, 520L)
            }
        } else if (isPlayerVisible) {
            val isDismissedToBg = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            wasPlayingBeforeStop = wasPlaying
            val lockJs = if (wasPlaying) "window.__ptInBackground=true;window.__ptShouldKeepPlaying=true;window.__ptExplicitPause=false;window.__ptTransitionLockUntil=Date.now()+6000;" else ""
            val playFix = if (wasPlaying) "if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();" else ""
            playerWebView.evaluateJavascript("(function(){window.__ptInPip=false;${lockJs}document.documentElement.classList.remove('pt-pip-mode');$playFix})();", null)

            if (isDismissedToBg) {
                // System PiP X pressed: NEVER stop video! Keep background audio & Notification active!
                if (!PlayBridge.serviceRunning) startBackgroundService()
                playerWebView.onResume()
                playerWebView.resumeTimers()
                if (wasPlaying) {
                    listOf(140L, 420L, 950L, 1650L).forEach { delay ->
                        playerWebView.postDelayed({
                            if (isPlayerVisible && !isCurrentlyInPip()) {
                                playerWebView.onResume(); playerWebView.resumeTimers()
                                playerWebView.evaluateJavascript("if(!window.__ptExplicitPause&&window.__ptSafePlay)window.__ptSafePlay();", null)
                            }
                        }, delay)
                    }
                }
            } else {
                reconcileUiState()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        orientationListener?.disable()
        if (isPlayerVisible && (isCurrentlyInPip() || PlayBridge.isPlaying)) {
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
            if (!PlayBridge.serviceRunning) startBackgroundService()
            playerWebView.onResume()
            playerWebView.resumeTimers()
            playerWebView.evaluateJavascript(
                "(function(){window.__ptInBackground=true;window.__ptShouldKeepPlaying=true;window.__ptExplicitPause=false;if(window.__ptSafePlay)window.__ptSafePlay();})();",
                null
            )
        }
    }

    private fun startBackgroundService() {
        try {
            val i = Intent(this, BackgroundPlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) try { ContextCompat.startForegroundService(this, i) } catch (_: Throwable) {} else startService(i)
            PlayBridge.serviceRunning = true
        } catch (_: Exception) {}
    }

    private fun watchTopInset(): Int {
        val inShorts = ::playerWebView.isInitialized && playerWebView.url.orEmpty().contains("/shorts/")
        return if (isPlayerVisible && !isPopupMode && !isMusicMode && !inAnyFullscreen() && !isCurrentlyInPip() && !isLandscapeNow() && !inShorts) sysTopInset else 0
    }

    private fun syncPlayerWebTopInset() {
        if (!::playerWebView.isInitialized || isPopupMode) return
        val wantTop = watchTopInset()
        val lp = (playerWebView.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (lp.topMargin != wantTop) {
            lp.topMargin = wantTop
            playerWebView.layoutParams = lp
        }
    }

    private fun applySystemBarInsets() {
        if (::browseHeaderBox.isInitialized) {
            if (browseHeaderBox.paddingTop != sysTopInset) {
                browseHeaderBox.setPadding(0, sysTopInset, 0, 0)
            }
            if (!isLandscapeNow()) {
                browseHeaderBox.post {
                    val h = if (browseHeaderBox.height > 0) browseHeaderBox.height else (dp(120) + sysTopInset)
                    if (feedRecycler.paddingTop != h || feedRecycler.paddingBottom != dp(74) + sysBotInset) {
                        feedRecycler.setPadding(0, h, 0, dp(74) + sysBotInset)
                        feedShimmer.setPadding(0, h, 0, 0)
                        swipeRefresh.setProgressViewOffset(true, h + dp(4), h + dp(66))
                    }
                }
            }
        }
        if (::localMusicPanel.isInitialized && localMusicPanel.paddingTop != sysTopInset) {
            localMusicPanel.setPadding(0, sysTopInset, 0, 0)
        }
        if (::downloadHubPanel.isInitialized && downloadHubPanel.paddingTop != sysTopInset) {
            downloadHubPanel.setPadding(0, sysTopInset, 0, 0)
        }
        if (::searchOverlay.isInitialized && (searchOverlay.paddingTop != sysTopInset || searchOverlay.paddingBottom != sysBotInset)) {
            searchOverlay.setPadding(0, sysTopInset, 0, sysBotInset)
        }
        if (::bottomPill.isInitialized) {
            (bottomPill.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val wantB = dp(8) + sysBotInset
                if (lp.bottomMargin != wantB) { lp.bottomMargin = wantB; bottomPill.layoutParams = lp }
            }
        }
        if (::localMiniBar.isInitialized) {
            (localMiniBar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val wantB = dp(64) + sysBotInset
                if (lp.bottomMargin != wantB) { lp.bottomMargin = wantB; localMiniBar.layoutParams = lp }
            }
        }
        if (::localMiniShadow.isInitialized) {
            (localMiniShadow.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val wantH = dp(138) + sysBotInset
                if (lp.height != wantH) { lp.height = wantH; localMiniShadow.layoutParams = lp }
            }
        }
        if (::watchDetailsPanel.isInitialized && isPlayerVisible && !isPopupMode && !isMusicMode && !inAnyFullscreen()) {
            updateWatchPanelLayout(hidePanel = playerWebView.url.orEmpty().contains("/shorts/"))
        } else {
            syncPlayerWebTopInset()
        }
        if (isPlayerVisible && !isCurrentlyInPip()) updatePipParams()
    }

    // Permanent Edge-to-Edge with strict change-guard -> ZERO Samsung One UI edge-cut relayout flash!
    private fun applyFullscreenCutout(enable: Boolean) {
        val isDark = AppPrefs.isDarkMode(this)
        val inPortWatch = !enable && isPlayerVisible && !isPopupMode && !isMusicMode && !isHiddenBgAudio && !isLandscapeNow() &&
            ::playerWebView.isInitialized && !playerWebView.url.orEmpty().contains("/shorts/")
        val wantLightStatus = if (enable || inPortWatch) false else !isDark

        if (lastCutoutEnable != enable) {
            lastCutoutEnable = enable
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val wantCutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (window.attributes.layoutInDisplayCutoutMode != wantCutout) {
                    window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = wantCutout }
                }
            }
            window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false; window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = wantLightStatus
                isAppearanceLightNavigationBars = if (enable) false else !isDark
                if (enable) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                } else show(WindowInsetsCompat.Type.systemBars())
            }
            lastStatusLight = wantLightStatus
        } else if (lastStatusLight != wantLightStatus) {
            lastStatusLight = wantLightStatus
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = wantLightStatus
                isAppearanceLightNavigationBars = if (enable) false else !isDark
            }
        }
        syncPlayerWebTopInset()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ((inAnyFullscreen() && !isMusicMode) || isCurrentlyInPip())) applyFullscreenCutout(true)
    }

    private fun updateQueueBadge() {
        btnWatchQueue?.text = "Queue (${playQueue.size})"
    }

    private fun showVideoOptions(item: VideoItem) {
        val isFav = MusicPrefs.isFavorite(this, item.id)
        SmartVideoOptionsSheet.show(
            ctx = this,
            item = item,
            isFav = isFav,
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
            onToggleFavorite = {
                val saved = MusicPrefs.toggleFavorite(this, item)
                Toast.makeText(this, if (saved) "Saved to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
                refreshMusicAndActionUi()
            },
            onDownload = {
                val cap = if (item.id == currentWatchVid) capturedStreamUrls.toList() else emptyList()
                DownloadSheet.show(
                    ctx = this,
                    videoId = item.id,
                    title = item.title,
                    artist = item.channel,
                    thumbUrl = item.thumbUrl,
                    capturedWebUrls = cap,
                    onAudioSaved = { if (hasLocalAudioPermission()) localMusicPanel.reloadSongs() },
                    onDismiss = { if (inAnyFullscreen()) applyFullscreenCutout(true) }
                )
            },
            onShare = {
                InstagramShareSheet.show(this, item.id, item.title, item.channel, item.thumbUrl) {
                    if (inAnyFullscreen()) applyFullscreenCutout(true)
                }
            },
            onDismiss = { if (inAnyFullscreen()) applyFullscreenCutout(true) }
        )
    }

    private fun openQueuePopup() {
        PremiumQueueSheet.show(
            ctx = this,
            queue = playQueue,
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
            },
            onDismiss = { if (inAnyFullscreen()) applyFullscreenCutout(true) }
        )
    }

    private fun hasLocalAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestLocalAudioPermission() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        ActivityCompat.requestPermissions(this, arrayOf(perm), 202)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 202) {
            if (hasLocalAudioPermission()) localMusicPanel.reloadSongs()
            else localMusicPanel.showPermissionNeeded()
        }
    
        if (requestCode == AppPermissionsManager.REQ_STARTUP_PERMS || requestCode == AppPermissionsManager.REQ_AUDIO_PERM) {
            if (::localMusicPanel.isInitialized && AppPermissionsManager.hasAudioPermission(this)) {
                localMusicPanel.reloadSongs()
            }
            if (requestCode == AppPermissionsManager.REQ_STARTUP_PERMS) {
                AppPermissionsManager.maybePromptBatteryOnce(this)
            }
        }
        if (requestCode == AppPermissionsManager.REQ_DOWNLOAD_PERMS && ::downloadHubPanel.isInitialized) {
            downloadHubPanel.refreshDownloads()
        }
    }

    private fun showHomeTabUi() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(rootContainer.windowToken, 0)
        localMusicPanel.visibility = View.GONE
        downloadHubPanel.visibility = View.GONE
        swipeRefresh.visibility = View.VISIBLE
        if (!isLandscapeNow() || browseBarsVisible) {
            browseHeaderBox.visibility = View.VISIBLE
        }
        bottomPill.animate().cancel()
        bottomPill.visibility = View.VISIBLE
        bottomPill.translationY = 0f
        bottomPill.alpha = 1f
        bottomPill.animate().cancel()
        bottomPill.visibility = View.VISIBLE
        bottomPill.translationY = 0f
        bottomPill.alpha = 1f
        bottomPill.bringToFront()
        waterRippleOverlay.bringToFront()
    }

    private fun openDownloadTab() {
        if (::skeletonFeedView.isInitialized) skeletonFeedView.visibility = View.GONE
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(rootContainer.windowToken, 0)
        swipeRefresh.visibility = View.GONE
        browseHeaderBox.visibility = View.GONE
        localMusicPanel.visibility = View.GONE
        FluidTransitions.tabReveal(downloadHubPanel)
        downloadHubPanel.bringToFront()
        downloadHubPanel.refreshDownloads()
        if (isPlayerVisible && isPopupMode) { playerContainer.bringToFront() }
        if (localMiniBar.visibility == View.VISIBLE) {
            localMiniShadow.bringToFront()
            localMiniBar.bringToFront()
        }
        bottomPill.animate().cancel()
        bottomPill.visibility = View.VISIBLE
        bottomPill.translationY = 0f
        bottomPill.alpha = 1f
        bottomPill.bringToFront()
        waterRippleOverlay.bringToFront()
    }

    private fun updateWatchDownloadRing() {
        if (!::btnWatchDownload.isInitialized) return
        val key = currentWatchVid.ifBlank { PlayBridge.videoId }
        val st = DownloadProgressBus.getStateForKey(key)
        if (st != null && st.active) {
            btnWatchDownload.setProgressState(true, st.percent)
        } else {
            btnWatchDownload.setProgressState(false, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun deleteLocalSongFromPhone(song: LocalSong) {
        if (isPlayingLocalAudio && LocalAudioPlayer.currentSong()?.id == song.id) {
            LocalAudioPlayer.stop()
            isPlayingLocalAudio = false
            localMiniBar.visibility = View.GONE
            localMiniShadow.visibility = View.GONE
            if (isMusicMode) setMusicMode(false)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pendingDeleteSong = song
                val pi = android.provider.MediaStore.createDeleteRequest(contentResolver, listOf(song.contentUri))
                startIntentSenderForResult(pi.intentSender, REQ_DELETE_LOCAL_SONG, null, 0, 0, 0)
            } else {
                val rows = contentResolver.delete(song.contentUri, null, null)
                if (rows > 0) {
                    localPlaylist.removeAll { it.id == song.id }; localNextQueue.removeAll { it.id == song.id }
                    Toast.makeText(this, "Deleted: ${song.title}", Toast.LENGTH_SHORT).show()
                    localMusicPanel.reloadSongs()
                } else {
                    Toast.makeText(this, "Could not delete file", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: Throwable) {
            Toast.makeText(this, "Permission needed to delete this file", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_DELETE_LOCAL_SONG) {
            val s = pendingDeleteSong
            pendingDeleteSong = null
            if (resultCode == RESULT_OK) {
                if (s != null) { localPlaylist.removeAll { it.id == s.id }; localNextQueue.removeAll { it.id == s.id } }
                Toast.makeText(this, "Deleted: ${s?.title ?: "Song"}", Toast.LENGTH_SHORT).show()
                localMusicPanel.reloadSongs()
            }
        }
    }

    private fun playExternalAudioUri(uri: android.net.Uri, hintTitle: String = "") {
        val song = ExternalSongFactory.fromUri(this, uri, hintTitle)
        val curList = localMusicPanel.getSongs().toMutableList()
        if (curList.none { it.contentUri == uri }) curList.add(0, song)
        playLocalSong(song, curList, openFullPanel = true)
    }

    private fun openLocalMusicTab() {
        if (::skeletonFeedView.isInitialized) skeletonFeedView.visibility = View.GONE
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(rootContainer.windowToken, 0)
        downloadHubPanel.visibility = View.GONE
        swipeRefresh.visibility = View.GONE
        browseHeaderBox.visibility = View.GONE
        FluidTransitions.tabReveal(localMusicPanel)
        localMusicPanel.bringToFront()
        if (isPlayerVisible && isPopupMode) { playerContainer.bringToFront() }
        if (localMiniBar.visibility == View.VISIBLE) localMiniBar.bringToFront()
        bottomPill.bringToFront()
        waterRippleOverlay.bringToFront()
        if (hasLocalAudioPermission()) {
            localMusicPanel.reloadSongs()
        } else {
            localMusicPanel.showPermissionNeeded()
            requestLocalAudioPermission()
        }
    }

    private fun setupLocalAudioCallbacks() {
        LocalAudioPlayer.onStateChanged = { song, playing, posMs, durMs ->
            if (isPlayingLocalAudio) {
                PlayBridge.update("local_${song.id}", song.title, song.artist, playing, posMs, durMs)
                runOnUiThread {
                    val p = AppTheme.of(this)
                    localMusicPanel.setPlaybackPlaying(playing)
                    localMiniTitle.text = song.title
                    localMiniArtist.text = if (playing) "Playing • ${song.artist}" else "Paused • ${song.artist}"
                    localMiniProgress.scaleX = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
                    localMiniPlayPause.setImageDrawable(
                        if (playing) AppIcons.pause(dp(16), p.textPrimary) else AppIcons.play(dp(16), p.textPrimary)
                    )
                    if (isMusicMode) {
                        musicModeView.updateState(
                            videoId = "local_${song.id}",
                            title = song.title,
                            channel = song.artist,
                            playing = playing,
                            posMs = posMs,
                            durMs = durMs,
                            isFav = LocalMusicFavStore.isFav(this, song.id),
                            shuffle = isShuffleEnabled,
                            repeat = repeatMode,
                            autoPlay = isAutoPlayEnabled,
                            sleepMins = AppPrefs.getSleepMinutes(this)
                        )
                    }
                }
            }
        }
        LocalAudioPlayer.onCompleted = {
            runOnUiThread {
                if (isPlayingLocalAudio) handleLocalSongEnded()
            }
        }
    }

    private fun playLocalSong(song: LocalSong, orderedList: List<LocalSong>, openFullPanel: Boolean) {
        // If user returns from Music panel via Back and taps the SAME song again, resume WITHOUT restarting at 0:00!
        if (isPlayingLocalAudio && LocalAudioPlayer.currentSong()?.id == song.id) {
            if (orderedList.isNotEmpty() && orderedList !== localPlaylist) {
                val copy = orderedList.toList()
                localPlaylist.clear()
                localPlaylist.addAll(copy)
            }
            localCurrentIdx = localPlaylist.indexOfFirst { it.id == song.id }
            if (openFullPanel) openLocalMusicFullPanel()
            return
        }
        // Stop any YouTube WebView playback cleanly so two tracks never play together
        playerWebView.visibility = View.GONE
        playerWebView.scaleX = 1f; playerWebView.scaleY = 1f
        if (isPlayerVisible) {
            isPlayerVisible = false
            isPopupMode = false
            isPopupDocked = false
            isHiddenBgAudio = false
            popupDockTab.visibility = View.GONE
            popupOverlay.visibility = View.GONE
            watchDetailsPanel.visibility = View.GONE
            playerWebView.stopLoading()
            playerWebView.evaluateJavascript("(function(){window.__ptTransitionLockUntil=0;window.__ptExplicitPause=true;var v=document.querySelector('video');if(v)v.pause();})();", null)
            playerWebView.loadUrl("about:blank")
            playerWebView.onPause()
        }

        if (orderedList.isNotEmpty() && orderedList !== localPlaylist) {
            val copy = orderedList.toList()
            localPlaylist.clear()
            localPlaylist.addAll(copy)
        }
        localCurrentIdx = localPlaylist.indexOfFirst { it.id == song.id }
        isPlayingLocalAudio = true
        isLocalMiniHidden = false
        btnNowPlayingBg.visibility = View.GONE

        localMusicPanel.setPlayingSongId(song.id)
        LocalArtLoader.load(this, song, localMiniArt)
        localMiniTitle.text = song.title
        localMiniArtist.text = song.artist

        musicModeView.setLocalSongMode(true, song)
        LocalAudioPlayer.setLooping(repeatMode == RepeatMode.ONE)
        LocalAudioPlayer.play(this, song)
        val th = AppTheme.of(this)
        localMiniPlayPause.setImageDrawable(AppIcons.pause(dp(16), th.textPrimary))
        PlayBridge.update("local_${song.id}", song.title, song.artist, true, 0L, song.durationMs)
        if (!PlayBridge.serviceRunning) startBackgroundService()

        if (openFullPanel) {
            setMusicMode(true)
        } else if (!isMusicMode) {
            localMiniShadow.visibility = View.VISIBLE; localMiniShadow.bringToFront(); localMiniBar.visibility = View.VISIBLE; localMiniBar.bringToFront()
            bottomPill.bringToFront()
        } else {
            refreshMusicAndActionUi()
        }
    }

    private fun openLocalMusicFullPanel() {
        val song = LocalAudioPlayer.currentSong() ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(rootContainer.windowToken, 0)
        playerWebView.visibility = View.GONE
        isLocalMiniHidden = false
        btnNowPlayingBg.visibility = View.GONE
        musicModeView.setLocalSongMode(true, song)
        setMusicMode(true)
    }

    private fun stopLocalAudioOnly() {
        isPlayingLocalAudio = false
        isLocalMiniHidden = false
        nativeSleepRunnable?.let { mainHandler.removeCallbacks(it) }
        LocalAudioPlayer.stop()
        PlayBridge.localArtwork = null
        localMusicPanel.setPlayingSongId(-1L)
        localMiniShadow.visibility = View.GONE; localMiniBar.visibility = View.GONE
        btnNowPlayingBg.visibility = View.GONE
        if (isMusicMode) {
            isMusicMode = false
            playerContainer.setBackgroundColor(Color.TRANSPARENT)
            FluidTransitions.collapseToBottom(musicModeView) {
                if (!isPlayerVisible && !isPlayingLocalAudio) playerContainer.visibility = View.GONE
            }
        }
        musicModeView.setLocalSongMode(false, null)
    }

    private fun handleLocalSongEnded() {
        if (repeatMode == RepeatMode.ONE) {
            LocalAudioPlayer.seekTo(0L)
            LocalAudioPlayer.resume()
            return
        }
        if (!isAutoPlayEnabled && repeatMode == RepeatMode.OFF) {
            LocalAudioPlayer.pause()
            return
        }
        if (localNextQueue.isNotEmpty()) {
            val nextLoc = localNextQueue.removeFirst()
            playLocalSong(nextLoc, localPlaylist.toList(), openFullPanel = isMusicMode)
            return
        }
        if (playQueue.isNotEmpty()) {
            val ytNext = playQueue.removeAt(0)
            updateQueueBadge()
            resumeLocalAfterYtQueue = true
            savedLocalWasMusicMode = isMusicMode
            savedLocalResumeIdx = if (localPlaylist.isNotEmpty()) (localCurrentIdx + 1) % localPlaylist.size else 0
            val openInMusic = isMusicMode
            openVideoInPlayer("https://m.youtube.com/watch?v=${ytNext.id}", ytNext)
            if (openInMusic) setMusicMode(true)
            return
        }
        if (localPlaylist.isEmpty()) localPlaylist.addAll(localMusicPanel.getSongs())
        if (localPlaylist.isEmpty()) return
        if (isShuffleEnabled && localPlaylist.size > 1) {
            var nextIdx = Random.nextInt(localPlaylist.size)
            if (nextIdx == localCurrentIdx) nextIdx = (nextIdx + 1) % localPlaylist.size
            playLocalSong(localPlaylist[nextIdx], localPlaylist.toList(), openFullPanel = isMusicMode)
            return
        }
        val nextIdx = localCurrentIdx + 1
        if (nextIdx in localPlaylist.indices) {
            playLocalSong(localPlaylist[nextIdx], localPlaylist.toList(), openFullPanel = isMusicMode)
        } else if (repeatMode == RepeatMode.ALL) {
            playLocalSong(localPlaylist[0], localPlaylist.toList(), openFullPanel = isMusicMode)
        } else {
            LocalAudioPlayer.pause()
        }
    }

    private fun handleLocalMediaCommand(cmd: String, argMs: Long) {
        when (cmd) {
            "STOP" -> {
                stopLocalAudioOnly()
                playerContainer.visibility = View.GONE
                PlayBridge.serviceRunning = false
                PlayBridge.update("", "PlayTube", "YouTube", false, 0L, 0L)
                try { stopService(Intent(this, BackgroundPlayService::class.java)) } catch (_: Exception) {}
            }
            "PLAY" -> LocalAudioPlayer.resume(this)
            "PAUSE" -> LocalAudioPlayer.pause()
            "NEXT" -> {
                if (localNextQueue.isNotEmpty()) {
                    val nextLoc = localNextQueue.removeFirst()
                    playLocalSong(nextLoc, localPlaylist.toList(), openFullPanel = isMusicMode)
                    return
                }
                if (playQueue.isNotEmpty()) {
                    val ytNext = playQueue.removeAt(0)
                    updateQueueBadge()
                    resumeLocalAfterYtQueue = true
                    savedLocalWasMusicMode = isMusicMode
                    savedLocalResumeIdx = if (localPlaylist.isNotEmpty()) (localCurrentIdx + 1) % localPlaylist.size else 0
                    val openInMusic = isMusicMode
                    openVideoInPlayer("https://m.youtube.com/watch?v=${ytNext.id}", ytNext)
                    if (openInMusic) setMusicMode(true)
                    return
                }
                if (localPlaylist.isEmpty()) localPlaylist.addAll(localMusicPanel.getSongs())
                if (localPlaylist.isNotEmpty()) {
                    val nextIdx = if (isShuffleEnabled && localPlaylist.size > 1) {
                        var r = Random.nextInt(localPlaylist.size)
                        if (r == localCurrentIdx) r = (r + 1) % localPlaylist.size
                        r
                    } else {
                        (localCurrentIdx + 1) % localPlaylist.size
                    }
                    playLocalSong(localPlaylist[nextIdx], localPlaylist.toList(), openFullPanel = isMusicMode)
                }
            }
            "PREV" -> {
                if (localPlaylist.isEmpty()) localPlaylist.addAll(localMusicPanel.getSongs())
                if (LocalAudioPlayer.positionMs() > 3500L || localPlaylist.size <= 1) {
                    LocalAudioPlayer.seekTo(0L)
                } else {
                    val prevIdx = if (localCurrentIdx > 0) localCurrentIdx - 1 else localPlaylist.lastIndex
                    playLocalSong(localPlaylist[prevIdx], localPlaylist.toList(), openFullPanel = isMusicMode)
                }
            }
            "SEEK" -> LocalAudioPlayer.seekTo(argMs)
            "FWD" -> LocalAudioPlayer.seekTo(LocalAudioPlayer.positionMs() + 10_000L)
            "REW" -> LocalAudioPlayer.seekTo((LocalAudioPlayer.positionMs() - 10_000L).coerceAtLeast(0L))
        }
    }

    private fun scheduleDownloadPrefetch(videoId: String, title: String, artist: String, thumbUrl: String) {
        if (videoId.length != 11) return
        if (YoutubeStreamExtractor.getCachedInfo(videoId) != null) return
        prefetchRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (!isPlayerVisible || isFinishing || isDestroyed) return@Runnable
            playerWebView.evaluateJavascript(
                "(function(){try{var p=document.querySelector('#movie_player,.html5-video-player');var pr=(p&&typeof p.getPlayerResponse==='function')?p.getPlayerResponse():null;var sd=(pr&&pr.streamingData)||(window.ytInitialPlayerResponse&&window.ytInitialPlayerResponse.streamingData)||null;return JSON.stringify(sd);}catch(e){return 'null';}})()"
            ) { streamingJson ->
                YoutubeStreamExtractor.prefetchYouTubeFormats(
                    ctx = this@MainActivity,
                    videoId = videoId,
                    hintTitle = title.ifBlank { currentWatchTitle },
                    hintArtist = artist.ifBlank { PlayBridge.artist },
                    hintThumb = thumbUrl,
                    webStreamingJson = streamingJson
                )
            }
        }
        prefetchRunnable = r
        mainHandler.postDelayed(r, 1250L)
    }

    private fun openDownloadSheetForCurrent() {
        val vid = currentWatchVid.ifBlank { PlayBridge.videoId }
        if (vid.length != 11) {
            Toast.makeText(this, "Play a YouTube video first to download", Toast.LENGTH_SHORT).show()
            return
        }
        val title = currentWatchTitle.ifBlank { PlayBridge.title }
        val artist = PlayBridge.artist
        val thumb = currentWatchItem?.thumbUrl.orEmpty()
        playerWebView.evaluateJavascript(
            "(function(){try{var p=document.querySelector('#movie_player,.html5-video-player');var pr=(p&&typeof p.getPlayerResponse==='function')?p.getPlayerResponse():null;var sd=(pr&&pr.streamingData)||(window.ytInitialPlayerResponse&&window.ytInitialPlayerResponse.streamingData)||null;return JSON.stringify(sd);}catch(e){return 'null';}})()"
        ) { streamingJson ->
            runOnUiThread {
                DownloadSheet.show(
                    ctx = this,
                    videoId = vid,
                    title = title,
                    artist = artist,
                    thumbUrl = thumb,
                    fallbackStreamingJson = streamingJson,
                    capturedWebUrls = capturedStreamUrls.toList(),
                    onAudioSaved = {
                        if (hasLocalAudioPermission()) localMusicPanel.reloadSongs()
                    },
                    onDismiss = {
                        if (inAnyFullscreen()) applyFullscreenCutout(true)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        BlockedContentStore.onChanged = null
        DownloadProgressBus.removeListener(watchDlProgressListener)
        try { unregisterReceiver(pipActionReceiver) } catch (_: Throwable) {}
        try { unregisterReceiver(noisyAudioReceiver) } catch (_: Exception) {}
        orientationListener?.disable()
        SoundEffectsEngine.release()
        LocalAudioPlayer.stop()
        TouchSoundEngine.release()
        AudioOutputSheet.resetToDefault(this)
        PlayBridge.commandListener = null
        PlayBridge.pipUpdater = null
        CookieManager.getInstance().flush()
        super.onDestroy()
    }
}
