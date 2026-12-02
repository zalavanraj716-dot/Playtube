package com.example.playtube

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebViewClient
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.NestedScrollView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.card.MaterialCardView
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayInputStream
import android.graphics.drawable.ColorDrawable
import android.widget.ArrayAdapter
import androidx.appcompat.widget.ListPopupWindow
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var brandLogoArea: LinearLayout
    private lateinit var homeTopBar: LinearLayout
    private lateinit var searchTopBar: LinearLayout
    private lateinit var btnNotifications: FrameLayout
    private lateinit var tvNotifBadge: TextView
    private lateinit var btnSearchOpen: ImageButton
    private lateinit var btnBack: ImageButton
    private lateinit var etSearch: EditText
    private lateinit var btnClear: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var chipBar: HorizontalScrollView
    private lateinit var chipViews: List<TextView>
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var bottomNav: BottomNavigationView

    private lateinit var watchSheet: LinearLayout
    private lateinit var watchVideoBox: FrameLayout
    private lateinit var watchPlayerView: PlayerView
    private lateinit var videoBufferingSpinner: ProgressBar
    private lateinit var audioCoverOverlay: LinearLayout
    private lateinit var videoControlsOverlay: RelativeLayout
    private lateinit var btnCollapseWatch: ImageButton
    private lateinit var btnTopAudioSwitch: TextView
    private lateinit var btnWatchSettings: ImageButton
    private lateinit var btnWatchPrev: ImageButton
    private lateinit var btnWatchPlayPause: ImageButton
    private lateinit var btnWatchNext: ImageButton
    private lateinit var watchSeekBar: SeekBar
    private lateinit var tvTimeIndicator: TextView
    private lateinit var btnFullscreen: ImageButton
    private lateinit var watchDetailsScroll: NestedScrollView
    private lateinit var tvWatchTitle: TextView
    private lateinit var tvWatchMeta: TextView
    private lateinit var tvWatchDescription: TextView
    private lateinit var tvWatchAvatar: TextView
    private lateinit var tvWatchChannel: TextView
    private lateinit var btnSubscribe: TextView
    private lateinit var btnLikePill: LinearLayout
    private lateinit var ivLike: ImageView
    private lateinit var tvLikeText: TextView
    private lateinit var btnDislikePill: LinearLayout
    private lateinit var ivDislike: ImageView
    private lateinit var btnSharePill: LinearLayout
    private lateinit var btnDownloadPill: LinearLayout
    private lateinit var btnAudioModePill: LinearLayout
    private lateinit var tvAudioModePillText: TextView
    private lateinit var commentCard: LinearLayout
    private lateinit var tvCommentTitle: TextView
    private lateinit var tvCommentPreview: TextView
    private lateinit var relatedRecyclerView: RecyclerView

    private lateinit var floatingPipCard: MaterialCardView
    private lateinit var pipPlayerView: PlayerView
    private lateinit var ivPipAudioBg: ImageView
    private lateinit var btnPipPlayPause: ImageButton
    private lateinit var btnPipClose: ImageButton

    private lateinit var adapter: MediaAdapter
    private lateinit var relatedAdapter: MediaAdapter
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val downloadExecutor = Executors.newCachedThreadPool()
    private val uiHandler = Handler(Looper.getMainLooper())

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var currentTab = R.id.nav_online
    private var selectedFilter = "All"
    private var rawOnlineItems: List<PlayItem> = emptyList()
    private var currentList: List<PlayItem> = emptyList()
    private var cachedVideos: List<PlayItem> = emptyList()
    private var cachedSongs: List<PlayItem> = emptyList()
    private var currentPlayingItem: PlayItem? = null
    private var currentResolvedStreams: YouTubeStreamResolver.ResolvedStreams? = null
    private var selectedPlaybackHeight = 0

    private val watchHistory = mutableListOf<PlayItem>()
    private val searchHistory = mutableListOf<String>()
    private val suggestionItems = mutableListOf<String>()
    private var suggestionPopup: ListPopupWindow? = null
    private var suggestionAdapter: ArrayAdapter<String>? = null
    private var suggestionRunnable: Runnable? = null
    private var suggestionRequestId = 0
    private val subscribedChannels = mutableSetOf<String>()
    private val likedVideos = mutableSetOf<String>()
    private val dislikedVideos = mutableSetOf<String>()
    private val videoComments = mutableMapOf<String, MutableList<String>>()

    private var isPlayingOnline = false
    private var isAudioMode = false
    private var isWatchExpanded = false
    private var isFloatingPipVisible = false
    private var isFullscreen = false
    private var isSeeking = false
    private var isDescriptionExpanded = false
    private var pipInitializedPosition = false
    private var resolveRequestId = 0
    private var refreshFeedIndex = 0
    private val refreshTopics = listOf("new gujarati song 2026 official video", "new hindi song 2026 official video", "latest bollywood romantic songs 2026", "gujarati dj remix song 2026", "hindi lofi love songs 2026", "rakesh barot new song 2026", "gaman santhal new song 2026", "arijit singh new songs 2026", "gujarati love mashup song 2026", "superhit hindi songs 2026 video")
    private var hasRetriedOnlineError = false
    private var fallbackWebView: WebView? = null
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var currentVideoWidth = 0
    private var currentVideoHeight = 0

    private val autoHideRunnable = Runnable {
        if (mediaController?.isPlaying == true && !isSeeking) {
            hideVideoControls()
        }
    }

    private val progressUpdateRunnable = object : Runnable {
        override fun run() {
            val c = mediaController
            if (c != null && !isSeeking) {
                val dur = c.duration.coerceAtLeast(0L)
                val pos = c.currentPosition.coerceAtLeast(0L)
                updateSeekbarAndTime(pos, dur)
            }
            uiHandler.postDelayed(this, 400L)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (currentTab == R.id.nav_videos || currentTab == R.id.nav_songs) {
            loadCurrentTab()
        }
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                etSearch.setText(spoken)
                etSearch.setSelection(spoken.length)
                runSearchAction()
            }
        }
    }

    private val exoListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                currentVideoWidth = videoSize.width
                currentVideoHeight = videoSize.height
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncPlayPauseIcons(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            videoBufferingSpinner.visibility =
                if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE

            if (playbackState == Player.STATE_ENDED && isPlayingOnline) {
                playNextRelatedOnline()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!isPlayingOnline) {
                val meta = mediaItem?.mediaMetadata ?: return
                val title = meta.title?.toString() ?: "Playing"
                val channel = meta.artist?.toString() ?: "PlayTube"
                tvWatchTitle.text = title
                tvWatchChannel.text = channel
                tvWatchAvatar.text = channel.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            videoBufferingSpinner.visibility = View.GONE
            if (isPlayingOnline) {
                val streams = currentResolvedStreams
                val c = mediaController
                val item = currentPlayingItem
                val curUri = c?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                val pos = c?.currentPosition?.coerceAtLeast(0L) ?: 0L

                if (c != null && item != null && streams != null) {
                    val prog = streams.progressiveUrl
                    val aud = streams.audioUrl
                    if (!prog.isNullOrBlank() && curUri != prog) {
                        c.setMediaItem(buildMediaItem(prog, item.title, item.subtitle, item.thumbnailUrl, userAgent = streams.userAgent), pos)
                        c.prepare()
                        c.play()
                        return
                    }
                    if (!aud.isNullOrBlank() && curUri != aud && isAudioMode) {
                        c.setMediaItem(buildMediaItem(aud, item.title, item.subtitle, item.thumbnailUrl, userAgent = streams.userAgent), pos)
                        c.prepare()
                        c.play()
                        return
                    }
                }

                if (item != null && !item.id.isBlank()) {
                    if (!hasRetriedOnlineError) {
                        hasRetriedOnlineError = true
                        showWebFallback(item.id)
                        return
                    }
                }
            }
            Toast.makeText(this@MainActivity, "Playback error: ${error.errorCodeName}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        window.statusBarColor = Color.parseColor("#0F0F0F")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        bindViews()
        applyExact16By9VideoBoxHeight()
        setupRecyclers()
        setupWatchGesturesAndControls()
        setupFeedListeners()
        addHomeRefreshButton()
        setupPullToRefresh()
        WebPlaybackBridge.uiCommandHandler = object : WebPlaybackBridge.UiCommandHandler {
            override fun onWebMediaCommand(command: String, seekPosMs: Long) {
                runOnUiThread {
                    when (command) {
                        "PLAY" -> fallbackWebView?.evaluateJavascript(
                            "(function(){window.__ptUserWantPlayUntil=Date.now()+2500;var p=document.querySelector('#movie_player');if(p&&p.playVideo)try{p.playVideo();}catch(e){}var v=document.querySelector('video');if(v){v.playbackRate=1.0;v.muted=false;v.volume=1.0;v.play().catch(function(){});}})();",
                            null
                        )
                        "PAUSE" -> fallbackWebView?.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(v){v.pause();}})();",
                            null
                        )
                        "NEXT" -> playNextRelatedOnline()
                        "PREV" -> playPreviousRelatedOnline()
                        "SEEK" -> {
                            val sec = seekPosMs / 1000.0
                            fallbackWebView?.evaluateJavascript(
                                "(function(){var v=document.querySelector('video');if(v&&isFinite(v.duration)){v.currentTime=$sec;}})();",
                                null
                            )
                        }
                    }
                }
            }
        }
        setupBackNavigation()
        requestStartupPermissions()
        loadCurrentTab()
    }

    override fun onStart() {
        super.onStart()
        if (mediaController != null || controllerFuture != null) {
            attachActivePlayerSurface()
            uiHandler.post(progressUpdateRunnable)
            return
        }
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            val controller = controllerFuture?.get() ?: return@addListener
            mediaController = controller
            controller.addListener(exoListener)
            attachActivePlayerSurface()
            uiHandler.post(progressUpdateRunnable)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onPause() {
        super.onPause()
        if (isPlayingOnline && fallbackWebView?.visibility == View.VISIBLE) {
            fallbackWebView?.onResume()
            fallbackWebView?.evaluateJavascript(
                "(function(){window.__ptKeepPlaying=true;var v=document.querySelector('video');if(v&&v.paused&&!v.ended){v.muted=false;v.volume=1.0;v.play().catch(function(){});}})();",
                null
            )
        }
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacks(autoHideRunnable)
        uiHandler.removeCallbacks(progressUpdateRunnable)
        suggestionRunnable?.let { uiHandler.removeCallbacks(it) }
        suggestionPopup?.dismiss()
        watchPlayerView.player = null
        pipPlayerView.player = null
    }

    private fun applyExact16By9VideoBoxHeight() {
        if (isFullscreen) return
        val screenW = resources.displayMetrics.widthPixels
        val exactHeight = (screenW * 9) / 16
        val params = watchVideoBox.layoutParams
        params.height = exactHeight
        watchVideoBox.layoutParams = params
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        brandLogoArea = findViewById(R.id.brandLogoArea)
        homeTopBar = findViewById(R.id.homeTopBar)
        searchTopBar = findViewById(R.id.searchTopBar)
        btnNotifications = findViewById(R.id.btnNotifications)
        tvNotifBadge = findViewById(R.id.tvNotifBadge)
        btnSearchOpen = findViewById(R.id.btnSearchOpen)
        btnBack = findViewById(R.id.btnBack)
        etSearch = findViewById(R.id.etSearch)
        btnClear = findViewById(R.id.btnClear)
        btnMic = findViewById(R.id.btnMic)
        btnMenu = findViewById(R.id.btnMenu)
        chipBar = findViewById(R.id.chipBar)
        chipViews = listOf(
            findViewById(R.id.chipAll),
            findViewById(R.id.chipMusic),
            findViewById(R.id.chipVideos),
            findViewById(R.id.chipShorts),
            findViewById(R.id.chipLong)
        )
        progressBar = findViewById(R.id.progressBar)
        tvEmpty = findViewById(R.id.tvEmpty)
        recyclerView = findViewById(R.id.recyclerView)
        bottomNav = findViewById(R.id.bottomNav)

        watchSheet = findViewById(R.id.watchSheet)
        watchVideoBox = findViewById(R.id.watchVideoBox)
        watchPlayerView = findViewById(R.id.watchPlayerView)
        videoBufferingSpinner = findViewById(R.id.videoBufferingSpinner)
        audioCoverOverlay = findViewById(R.id.audioCoverOverlay)
        videoControlsOverlay = findViewById(R.id.videoControlsOverlay)
        btnCollapseWatch = findViewById(R.id.btnCollapseWatch)
        btnTopAudioSwitch = findViewById(R.id.btnTopAudioSwitch)
        btnWatchSettings = findViewById(R.id.btnWatchSettings)
        btnWatchPrev = findViewById(R.id.btnWatchPrev)
        btnWatchPlayPause = findViewById(R.id.btnWatchPlayPause)
        btnWatchNext = findViewById(R.id.btnWatchNext)
        watchSeekBar = findViewById(R.id.watchSeekBar)
        tvTimeIndicator = findViewById(R.id.tvTimeIndicator)
        btnFullscreen = findViewById(R.id.btnFullscreen)
        watchDetailsScroll = findViewById(R.id.watchDetailsScroll)
        tvWatchTitle = findViewById(R.id.tvWatchTitle)
        tvWatchMeta = findViewById(R.id.tvWatchMeta)
        tvWatchDescription = findViewById(R.id.tvWatchDescription)
        tvWatchAvatar = findViewById(R.id.tvWatchAvatar)
        tvWatchChannel = findViewById(R.id.tvWatchChannel)
        btnSubscribe = findViewById(R.id.btnSubscribe)
        btnLikePill = findViewById(R.id.btnLikePill)
        ivLike = findViewById(R.id.ivLike)
        tvLikeText = findViewById(R.id.tvLikeText)
        btnDislikePill = findViewById(R.id.btnDislikePill)
        ivDislike = findViewById(R.id.ivDislike)
        btnSharePill = findViewById(R.id.btnSharePill)
        btnDownloadPill = findViewById(R.id.btnDownloadPill)
        btnAudioModePill = findViewById(R.id.btnAudioModePill)
        tvAudioModePillText = findViewById(R.id.tvAudioModePillText)
        commentCard = findViewById(R.id.commentCard)
        tvCommentTitle = findViewById(R.id.tvCommentTitle)
        tvCommentPreview = findViewById(R.id.tvCommentPreview)
        relatedRecyclerView = findViewById(R.id.relatedRecyclerView)

        floatingPipCard = findViewById(R.id.floatingPipCard)
        pipPlayerView = findViewById(R.id.pipPlayerView)
        ivPipAudioBg = findViewById(R.id.ivPipAudioBg)
        btnPipPlayPause = findViewById(R.id.btnPipPlayPause)
        btnPipClose = findViewById(R.id.btnPipClose)
    }

    private fun setupRecyclers() {
        adapter = MediaAdapter(this) { item, index, audioOnly ->
            if (item.isOnline) {
                playOnlineItem(item, audioOnly)
            } else {
                playOfflineQueue(currentList, index, audioOnly)
            }
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        relatedAdapter = MediaAdapter(this) { item, index, audioOnly ->
            if (item.isOnline) {
                playOnlineItem(item, audioOnly)
            } else {
                playOfflineQueue(currentList, index, audioOnly)
            }
        }
        relatedRecyclerView.layoutManager = LinearLayoutManager(this)
        relatedRecyclerView.adapter = relatedAdapter
    }

    private fun setupWatchGesturesAndControls() {
        WatchGestureHelper.attachVideoBoxGestures(
            videoBox = watchVideoBox,
            watchSheet = watchSheet,
            isFullscreenProvider = { isFullscreen },
            onSingleTap = {
                if (videoControlsOverlay.visibility == View.VISIBLE) {
                    hideVideoControls()
                } else {
                    showVideoControls(autoHide = true)
                }
            },
            onSwipeDownMinimize = {
                minimizeToFloatingPip()
            },
            onDoubleTapLeft = {
                val c = mediaController ?: return@attachVideoBoxGestures
                val target = (c.currentPosition - 10_000L).coerceAtLeast(0L)
                c.seekTo(target)
                Toast.makeText(this, "⏪ 10s", Toast.LENGTH_SHORT).show()
                showVideoControls(autoHide = true)
            },
            onDoubleTapRight = {
                val c = mediaController ?: return@attachVideoBoxGestures
                val dur = c.duration.coerceAtLeast(0L)
                val target = if (dur > 0L) (c.currentPosition + 10_000L).coerceAtMost(dur) else c.currentPosition + 10_000L
                c.seekTo(target)
                Toast.makeText(this, "⏩ 10s", Toast.LENGTH_SHORT).show()
                showVideoControls(autoHide = true)
            }
        )

        WatchGestureHelper.makeDraggablePopup(
            pipCard = floatingPipCard,
            parentContainer = rootContainer,
            onTapExpand = {
                expandFromFloatingPip()
            }
        )

        btnCollapseWatch.setOnClickListener {
            if (isFullscreen) {
                toggleFullscreen(false)
            } else {
                minimizeToFloatingPip()
            }
        }

        btnTopAudioSwitch.setOnClickListener {
            toggleAudioVideoMode()
            scheduleAutoHideControls()
        }

        btnAudioModePill.setOnClickListener {
            toggleAudioVideoMode()
        }

        btnWatchSettings.setOnClickListener { v ->
            scheduleAutoHideControls()
            val popup = PopupMenu(this, v)
            popup.menu.add(0, 1, 0, "Speed: 0.5x")
            popup.menu.add(0, 2, 1, "Speed: 1.0x (Normal)")
            popup.menu.add(0, 3, 2, "Speed: 1.25x")
            popup.menu.add(0, 4, 3, "Speed: 1.5x")
            popup.menu.add(0, 5, 4, "Speed: 2.0x")
            popup.menu.add(0, 6, 5, if (isAudioMode) "Switch to Video Mode" else "Switch to Audio Mode")
            if (isPlayingOnline && currentResolvedStreams != null) {
                popup.menu.add(0, 7, 6, "Video Quality (${if (selectedPlaybackHeight == 0) "Auto HD" else "${selectedPlaybackHeight}p"})")
            }
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    6 -> toggleAudioVideoMode()
                    7 -> showPlaybackQualityPicker()
                    else -> {
                        val speed = when (item.itemId) {
                            1 -> 0.5f
                            3 -> 1.25f
                            4 -> 1.5f
                            5 -> 2.0f
                            else -> 1.0f
                        }
                        mediaController?.setPlaybackSpeed(speed)
                        Toast.makeText(this, "Playback Speed: ${speed}x", Toast.LENGTH_SHORT).show()
                    }
                }
                true
            }
            popup.show()
        }

        btnWatchPlayPause.setOnClickListener { togglePlayPause() }
        btnPipPlayPause.setOnClickListener { togglePlayPause() }

        btnWatchPrev.setOnClickListener {
            scheduleAutoHideControls()
            if (isPlayingOnline) {
                playPreviousRelatedOnline()
            } else {
                val c = mediaController ?: return@setOnClickListener
                if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem() else c.seekTo(0L)
            }
        }

        btnWatchNext.setOnClickListener {
            scheduleAutoHideControls()
            if (isPlayingOnline) {
                playNextRelatedOnline()
            } else {
                val c = mediaController ?: return@setOnClickListener
                if (c.hasNextMediaItem()) c.seekToNextMediaItem()
            }
        }

        watchSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = mediaController?.duration ?: 0L
                    tvTimeIndicator.text =
                        "${OnlineApiClient.formatSeconds(progress / 1000L)} / ${OnlineApiClient.formatSeconds(dur / 1000L)}"
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true
                uiHandler.removeCallbacks(autoHideRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                val targetMs = (seekBar?.progress ?: 0).toLong()
                mediaController?.seekTo(targetMs)
                scheduleAutoHideControls()
            }
        })

        btnFullscreen.setOnClickListener {
            toggleFullscreen(!isFullscreen)
            scheduleAutoHideControls()
        }

        tvWatchMeta.setOnClickListener {
            isDescriptionExpanded = !isDescriptionExpanded
            tvWatchDescription.visibility = if (isDescriptionExpanded) View.VISIBLE else View.GONE
        }

        btnSubscribe.setOnClickListener {
            val channel = currentPlayingItem?.subtitle ?: return@setOnClickListener
            if (subscribedChannels.contains(channel)) {
                subscribedChannels.remove(channel)
                Toast.makeText(this, "$channel unsubscribed", Toast.LENGTH_SHORT).show()
            } else {
                subscribedChannels.add(channel)
                Toast.makeText(this, "$channel subscribed!", Toast.LENGTH_SHORT).show()
            }
            refreshActionStates()
        }

        btnLikePill.setOnClickListener {
            val id = currentPlayingItem?.id ?: return@setOnClickListener
            if (likedVideos.contains(id)) likedVideos.remove(id) else {
                likedVideos.add(id)
                dislikedVideos.remove(id)
            }
            refreshActionStates()
        }

        btnDislikePill.setOnClickListener {
            val id = currentPlayingItem?.id ?: return@setOnClickListener
            if (dislikedVideos.contains(id)) dislikedVideos.remove(id) else {
                dislikedVideos.add(id)
                likedVideos.remove(id)
            }
            refreshActionStates()
        }

        btnSharePill.setOnClickListener {
            val item = currentPlayingItem ?: return@setOnClickListener
            val shareText = if (item.isOnline) "${item.title}\nhttps://youtu.be/${item.id}" else item.title
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            startActivity(Intent.createChooser(sendIntent, "Share Video"))
        }

        btnDownloadPill.setOnClickListener {
            showDownloadDialog()
        }

        commentCard.setOnClickListener {
            val item = currentPlayingItem ?: return@setOnClickListener
            val list = videoComments.getOrPut(item.id) { mutableListOf() }
            val input = EditText(this).apply {
                hint = "Tamari comment lakho..."
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
            }
            val existing = if (list.isEmpty()) "Haju koi comment nathi." else list.joinToString("\n• ", prefix = "• ")
            AlertDialog.Builder(this)
                .setTitle("Comments (${list.size})")
                .setMessage(existing)
                .setView(input)
                .setPositiveButton("Post") { _, _ ->
                    val txt = input.text.toString().trim()
                    if (txt.isNotEmpty()) {
                        list.add(0, txt)
                        refreshActionStates()
                        Toast.makeText(this, "Comment post thai gai!", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Close", null)
                .show()
        }

        btnPipClose.setOnClickListener { closeFloatingPip() }
    }
    private fun showPlaybackQualityPicker() {
        val streams = currentResolvedStreams ?: return
        val item = currentPlayingItem ?: return
        val c = mediaController ?: return
        val choices = streams.videoFormats
        if (choices.isEmpty()) return

        val labels = choices.map { opt ->
            val sizeStr = if (opt.sizeText.isNotEmpty()) " (${opt.sizeText})" else ""
            "${opt.label}$sizeStr"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Streaming Quality Pasand Karo")
            .setItems(labels) { _, which ->
                val chosen = choices[which]
                selectedPlaybackHeight = chosen.height
                isAudioMode = false
                applyAudioModeUi()
                val pos = c.currentPosition.coerceAtLeast(0L)
                startExoPlaybackForResolvedStreams(streams, item, pos)
                Toast.makeText(this, "Quality: ${chosen.label}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDownloadDialog() {
        val item = currentPlayingItem ?: return
        if (!item.isOnline) {
            Toast.makeText(this, "Aa file already phone ma save che", Toast.LENGTH_SHORT).show()
            return
        }
        val streams = currentResolvedStreams
        if (streams == null) {
            Toast.makeText(this, "Formats load thay che, 2 second pachi tap karo", Toast.LENGTH_SHORT).show()
            return
        }

        val allFormats = mutableListOf<YouTubeStreamResolver.FormatOption>()
        allFormats.addAll(streams.videoFormats)
        allFormats.addAll(streams.audioFormats)

        if (allFormats.isEmpty()) {
            Toast.makeText(this, "Download format nathi malyo", Toast.LENGTH_SHORT).show()
            return
        }

        val displayRows = allFormats.map { opt ->
            val sz = if (opt.sizeText.isNotEmpty()) "  •  ${opt.sizeText}" else ""
            "${opt.label}  [${opt.tag}]$sz"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Download Quality & Format")
            .setItems(displayRows) { _, which ->
                val chosen = allFormats[which]
                startFormatDownload(chosen, item.title)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startFormatDownload(
        option: YouTubeStreamResolver.FormatOption,
        rawTitle: String
    ) {
        if (option.isAudioOnly) {
            val aUrl = option.audioUrl ?: return
            enqueueSystemDownload(aUrl, rawTitle, "m4a")
            return
        }

        if (option.isInstantProgressive) {
            val pUrl = option.videoUrl ?: return
            enqueueSystemDownload(pUrl, rawTitle, "mp4")
            return
        }

        val vUrl = option.videoUrl ?: return
        val aUrl = option.audioUrl ?: return
        Toast.makeText(
            this,
            "${option.label} download + HD muxing chalu (Notification check karo)...",
            Toast.LENGTH_LONG
        ).show()

        downloadExecutor.execute {
            HdVideoMuxer.downloadAndMux(
                context = this,
                videoUrl = vUrl,
                audioUrl = aUrl,
                rawTitle = rawTitle,
                qualityLabel = option.label
            ) { success, msg ->
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (success) msg else "Download error: $msg",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun enqueueSystemDownload(url: String, rawTitle: String, ext: String) {
        try {
            val safeName = rawTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
                .take(50)
                .trim()
                .ifEmpty { "PlayTube_Media" }
            val fileName = "$safeName.$ext"
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("Downloading via PlayTube")
                .addRequestHeader("User-Agent", YouTubeStreamResolver.VR_USER_AGENT)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "PlayTube/$fileName")

            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(this, "Download chalu: Downloads/PlayTube/$fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Download error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshActionStates() {
        val item = currentPlayingItem ?: return
        val sub = subscribedChannels.contains(item.subtitle)
        btnSubscribe.text = if (sub) "Subscribed" else "Subscribe"
        btnSubscribe.alpha = if (sub) 0.72f else 1.0f

        val liked = likedVideos.contains(item.id)
        tvLikeText.text = if (liked) "Liked" else "Like"
        ivLike.setColorFilter(if (liked) Color.parseColor("#3EA6FF") else Color.WHITE)

        val disliked = dislikedVideos.contains(item.id)
        ivDislike.setColorFilter(if (disliked) Color.parseColor("#FF5252") else Color.WHITE)

        val comments = videoComments[item.id].orEmpty()
        tvCommentTitle.text = if (comments.isEmpty()) "Comments" else "Comments (${comments.size})"
        tvCommentPreview.text = comments.firstOrNull() ?: "Tamara vicharo share karo..."
    }

    private fun showWatchHistoryDialog() {
        tvNotifBadge.visibility = View.GONE
        if (watchHistory.isEmpty()) {
            Toast.makeText(this, "Haju koi video play nathi karyu", Toast.LENGTH_SHORT).show()
            return
        }
        val titles = watchHistory.map { "${it.title} (${it.subtitle})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Watch History (${watchHistory.size})")
            .setItems(titles) { _, which ->
                val chosen = watchHistory[which]
                if (chosen.isOnline) {
                    playOnlineItem(chosen, false)
                } else {
                    playOfflineQueue(listOf(chosen), 0, chosen.isSong)
                }
            }
            .setNeutralButton("Clear History") { _, _ ->
                watchHistory.clear()
                Toast.makeText(this, "History clear thai gai", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openSearchBar() {
        homeTopBar.visibility = View.GONE
        searchTopBar.visibility = View.VISIBLE
        etSearch.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
        if (currentTab == R.id.nav_online) scheduleSearchSuggestions(etSearch.text?.toString().orEmpty())
    }

    private fun closeSearchBarAndReloadIfNeeded() {
        hideKeyboard()
        val hadText = etSearch.text.isNotEmpty()
        etSearch.setText("")
        suggestionPopup?.dismiss()
        searchTopBar.visibility = View.GONE
        homeTopBar.visibility = View.VISIBLE
        if (hadText) {
            loadCurrentTab()
        }
    }

    private fun togglePlayPause() {
        val c = mediaController ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    private fun syncPlayPauseIcons(isPlaying: Boolean) {
        val icon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        btnWatchPlayPause.setImageResource(icon)
        btnPipPlayPause.setImageResource(icon)
        if (isPlaying) {
            scheduleAutoHideControls()
        } else {
            uiHandler.removeCallbacks(autoHideRunnable)
            showVideoControls(autoHide = false)
        }
    }

    private fun updateSeekbarAndTime(posMs: Long, durMs: Long) {
        if (durMs > 0L) {
            val safeDur = durMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val safePos = posMs.coerceIn(0L, safeDur.toLong()).toInt()
            watchSeekBar.max = safeDur
            watchSeekBar.progress = safePos
            tvTimeIndicator.text =
                "${OnlineApiClient.formatSeconds(posMs / 1000L)} / ${OnlineApiClient.formatSeconds(durMs / 1000L)}"
        } else {
            tvTimeIndicator.text = "${OnlineApiClient.formatSeconds(posMs / 1000L)} / 0:00"
        }
    }

    private fun showVideoControls(autoHide: Boolean) {
        uiHandler.removeCallbacks(autoHideRunnable)
        videoControlsOverlay.animate().cancel()
        videoControlsOverlay.alpha = 1f
        videoControlsOverlay.visibility = View.VISIBLE
        if (autoHide && mediaController?.isPlaying == true) {
            scheduleAutoHideControls()
        }
    }

    private fun hideVideoControls() {
        uiHandler.removeCallbacks(autoHideRunnable)
        videoControlsOverlay.animate()
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                videoControlsOverlay.visibility = View.GONE
                videoControlsOverlay.alpha = 1f
            }
            .start()
    }

    private fun scheduleAutoHideControls() {
        uiHandler.removeCallbacks(autoHideRunnable)
        uiHandler.postDelayed(autoHideRunnable, 3000L)
    }

    private fun openFullWatchScreen() {
        isWatchExpanded = true
        isFloatingPipVisible = false
        floatingPipCard.visibility = View.GONE
        watchSheet.visibility = View.VISIBLE
        applyExact16By9VideoBoxHeight()
        attachActivePlayerSurface()
        applyAudioModeUi()
        showVideoControls(autoHide = true)
    }

    private fun minimizeToFloatingPip() {
        if (isFullscreen) toggleFullscreen(false)
        isWatchExpanded = false
        isFloatingPipVisible = true
        uiHandler.removeCallbacks(autoHideRunnable)

        watchSheet.visibility = View.GONE
        floatingPipCard.visibility = View.VISIBLE
        attachActivePlayerSurface()
        applyAudioModeUi()

        if (!pipInitializedPosition) {
            floatingPipCard.post {
                val margin = (14 * resources.displayMetrics.density)
                val bottomOffset = bottomNav.height.takeIf { it > 0 } ?: (64 * resources.displayMetrics.density).toInt()
                floatingPipCard.x = (rootContainer.width - floatingPipCard.width - margin).coerceAtLeast(0f)
                floatingPipCard.y = (rootContainer.height - floatingPipCard.height - bottomOffset - margin).coerceAtLeast(0f)
                pipInitializedPosition = true
            }
        }
    }

    private fun expandFromFloatingPip() {
        openFullWatchScreen()
    }

    private fun closeFloatingPip() {
        isFloatingPipVisible = false
        isWatchExpanded = false
        floatingPipCard.visibility = View.GONE
        watchSheet.visibility = View.GONE
        pipPlayerView.player = null
        watchPlayerView.player = null
        isPlayingOnline = false
        currentResolvedStreams = null
        hideWebFallback()
        mediaController?.stop()
        mediaController?.clearMediaItems()
    }

    private fun attachActivePlayerSurface() {
        val c = mediaController ?: return
        if (isWatchExpanded) {
            pipPlayerView.player = null
            watchPlayerView.player = c
        } else if (isFloatingPipVisible) {
            watchPlayerView.player = null
            pipPlayerView.player = c
        } else {
            pipPlayerView.player = null
            watchPlayerView.player = c
        }
    }

    private fun toggleFullscreen(enable: Boolean) {
        isFullscreen = enable
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val params = watchVideoBox.layoutParams
        if (enable) {
            requestedOrientation = if (currentVideoHeight > currentVideoWidth && currentVideoWidth > 0) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            watchDetailsScroll.visibility = View.GONE
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            btnFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            watchDetailsScroll.visibility = View.VISIBLE
            params.height = (resources.displayMetrics.widthPixels * 9) / 16
            btnFullscreen.setImageResource(R.drawable.ic_fullscreen)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        watchVideoBox.layoutParams = params
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customFullscreenView != null -> exitWebFullscreen()
                    isFullscreen -> toggleFullscreen(false)
                    isWatchExpanded -> minimizeToFloatingPip()
                    searchTopBar.visibility == View.VISIBLE -> closeSearchBarAndReloadIfNeeded()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun setupFeedListeners() {
        brandLogoArea.setOnClickListener {
            recyclerView.smoothScrollToPosition(0)
            if (currentTab == R.id.nav_online) selectFilterChip("All")
        }

        btnNotifications.setOnClickListener { showWatchHistoryDialog() }
        btnSearchOpen.setOnClickListener { openSearchBar() }
        btnBack.setOnClickListener { closeSearchBarAndReloadIfNeeded() }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                if (currentTab == R.id.nav_online && searchTopBar.visibility == View.VISIBLE) {
                    scheduleSearchSuggestions(s?.toString().orEmpty())
                } else {
                    suggestionPopup?.dismiss()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnClear.setOnClickListener {
            etSearch.setText("")
            if (currentTab != R.id.nav_online) runSearchAction()
        }

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                runSearchAction()
                true
            } else {
                false
            }
        }

        btnMic.setOnClickListener {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Video ya song nu naam bolo")
            }
            try {
                voiceLauncher.launch(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Voice search support nathi", Toast.LENGTH_SHORT).show()
            }
        }

        btnMenu.setOnClickListener { v ->
            val popup = PopupMenu(this, v)
            popup.menu.add(0, 1, 0, "Refresh")
            popup.menu.add(0, 2, 1, "Watch History")
            popup.menu.add(0, 3, 2, "Server Settings")
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> if (etSearch.text.isNotBlank()) runSearchAction() else loadCurrentTab()
                    2 -> showWatchHistoryDialog()
                    3 -> showServerDialog()
                }
                true
            }
            popup.show()
        }

        for (chip in chipViews) {
            chip.setOnClickListener { selectFilterChip(chip.text.toString()) }
        }

        bottomNav.setOnItemSelectedListener { item ->
            currentTab = item.itemId
            chipBar.visibility = if (currentTab == R.id.nav_online) View.VISIBLE else View.GONE
            if (searchTopBar.visibility == View.VISIBLE) {
                closeSearchBarAndReloadIfNeeded()
            } else {
                loadCurrentTab()
            }
            true
        }
    }

    private fun selectFilterChip(filter: String) {
        selectedFilter = filter
        for (chip in chipViews) {
            val active = chip.text.toString() == filter
            chip.setBackgroundResource(if (active) R.drawable.bg_chip_selected_dark else R.drawable.bg_chip_unselected_dark)
            chip.setTextColor(if (active) Color.parseColor("#0F0F0F") else Color.WHITE)
            chip.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
        applyOnlineFilter()
    }

    private fun applyOnlineFilter() {
        val filtered = when (selectedFilter) {
            "Shorts" -> rawOnlineItems.filter { it.durationSec in 1..90 || it.title.contains("short", true) }
            "Music" -> rawOnlineItems.filter {
                it.title.contains("song", true) || it.title.contains("music", true) ||
                    it.title.contains("dj", true) || it.subtitle.contains("music", true) ||
                    it.subtitle.contains("audio", true) || it.subtitle.contains("saregama", true)
            }.ifEmpty { rawOnlineItems }
            "Videos" -> rawOnlineItems.filter { it.durationSec > 90 }
            "Long" -> rawOnlineItems.filter { it.durationSec >= 600 }
            else -> rawOnlineItems
        }
        showItems(filtered, "Aa filter ma koi video nathi. 'All' par tap karo.")
    }

    private fun runSearchAction() {
        suggestionPopup?.dismiss()
        val q = etSearch.text.toString().trim()
        if (q.isNotEmpty() && currentTab == R.id.nav_online) {
            searchHistory.removeAll { it.equals(q, ignoreCase = true) }
            searchHistory.add(0, q)
            if (searchHistory.size > 10) searchHistory.removeAt(searchHistory.lastIndex)
        }
        if (currentTab == R.id.nav_online) {
            if (q.isEmpty()) {
                loadCurrentTab()
                return
            }
            val vidId = OnlineApiClient.extractVideoId(q)
            if (vidId != null) {
                val directItem = PlayItem(vidId, "Loading...", "YouTube", "", 0L, "", "", null, null, true, false)
                playOnlineItem(directItem, false)
                return
            }
            setLoading(true)
            ioExecutor.execute {
                val results = OnlineApiClient.search(this, q)
                runOnUiThread {
                    setLoading(false)
                    rawOnlineItems = results
                    if (results.isEmpty()) {
                        showItems(emptyList(), "Koi result nathi malyu. Internet check kari fari try karo.")
                    } else {
                        applyOnlineFilter()
                    }
                }
            }
        } else {
            val source = if (currentTab == R.id.nav_videos) cachedVideos else cachedSongs
            val filtered = if (q.isEmpty()) source else source.filter {
                it.title.contains(q, ignoreCase = true) || it.subtitle.contains(q, ignoreCase = true)
            }
            showItems(filtered, "Koi offline file nathi mali.")
        }
    }

    private fun loadCurrentTab() {
        when (currentTab) {
            R.id.nav_online -> {
                setLoading(true)
                ioExecutor.execute {
                    val items = OnlineApiClient.fetchTrending(this)
                    runOnUiThread {
                        setLoading(false)
                        rawOnlineItems = items
                        if (items.isEmpty()) {
                            showItems(emptyList(), "Internet check karo ane upar Search icon par tap karo.")
                        } else {
                            applyOnlineFilter()
                        }
                    }
                }
            }
            R.id.nav_videos -> {
                if (!hasMediaPermissions()) {
                    requestStartupPermissions()
                    return
                }
                setLoading(true)
                ioExecutor.execute {
                    val vids = LocalMediaLoader.loadVideos(this)
                    cachedVideos = vids
                    runOnUiThread {
                        setLoading(false)
                        showItems(vids, "Phone ma koi video nathi malyo.")
                    }
                }
            }
            R.id.nav_songs -> {
                if (!hasMediaPermissions()) {
                    requestStartupPermissions()
                    return
                }
                setLoading(true)
                ioExecutor.execute {
                    val songs = LocalMediaLoader.loadSongs(this)
                    cachedSongs = songs
                    runOnUiThread {
                        setLoading(false)
                        showItems(songs, "Phone ma koi MP3/song nathi malyu.")
                    }
                }
            }
        }
    }

    private fun playOnlineItem(item: PlayItem, audioOnly: Boolean) {
        val controller = mediaController
        if (controller == null) {
            Toast.makeText(this, "Player tayar thay che, fari tap karo", Toast.LENGTH_SHORT).show()
            return
        }

        val reqId = ++resolveRequestId
        hasRetriedOnlineError = false
        hideWebFallback()
        isPlayingOnline = true
        currentPlayingItem = item
        currentResolvedStreams = null
        recordHistory(item)

        controller.stop()
        controller.clearMediaItems()

        populateWatchUi(item)
        isAudioMode = audioOnly
        openFullWatchScreen()
        videoBufferingSpinner.visibility = View.VISIBLE

        ioExecutor.execute {
            val streams = YouTubeStreamResolver.resolve(item.id)
            runOnUiThread {
                if (reqId != resolveRequestId) return@runOnUiThread
                videoBufferingSpinner.visibility = View.GONE

                if (streams == null || !streams.hasPlayableStream) {
                    showWebFallback(item.id)
                    return@runOnUiThread
                }

                currentResolvedStreams = streams
                if (streams.title.isNotBlank()) {
                    tvWatchTitle.text = streams.title
                }
                if (streams.channel.isNotBlank()) {
                    tvWatchChannel.text = streams.channel
                    tvWatchAvatar.text = streams.channel.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
                }
                if (streams.description.isNotBlank()) {
                    tvWatchDescription.text = streams.description
                }

                startExoPlaybackForResolvedStreams(streams, item, 0L)
            }
        }
    }

    private fun startExoPlaybackForResolvedStreams(
        streams: YouTubeStreamResolver.ResolvedStreams,
        item: PlayItem,
        resumePosMs: Long
    ) {
        val c = mediaController ?: return
        val title = streams.title.ifBlank { item.title }
        val channel = streams.channel.ifBlank { item.subtitle }

        if (isAudioMode && !streams.audioUrl.isNullOrBlank()) {
            c.setMediaItem(buildMediaItem(streams.audioUrl, title, channel, item.thumbnailUrl, userAgent = streams.userAgent), resumePosMs)
            c.prepare()
            c.play()
            return
        }

        val chosenFormat = if (selectedPlaybackHeight > 0) {
            streams.videoFormats.firstOrNull { it.height == selectedPlaybackHeight }
                ?: streams.videoFormats.firstOrNull()
        } else {
            streams.videoFormats.firstOrNull { it.isInstantProgressive }
                ?: streams.videoFormats.firstOrNull()
        }

        if (chosenFormat != null && !chosenFormat.isInstantProgressive &&
            !chosenFormat.videoUrl.isNullOrBlank() && !chosenFormat.audioUrl.isNullOrBlank()
        ) {
            val mergedItem = buildMediaItem(
                uri = chosenFormat.videoUrl,
                title = title,
                artist = channel,
                artworkUrl = item.thumbnailUrl,
                extraAudioUrl = chosenFormat.audioUrl,
                userAgent = streams.userAgent
            )
            c.setMediaItem(mergedItem, resumePosMs)
            c.prepare()
            c.play()
        } else {
            val fallbackUrl = chosenFormat?.videoUrl ?: streams.progressiveUrl ?: streams.audioUrl ?: return
            c.setMediaItem(buildMediaItem(fallbackUrl, title, channel, item.thumbnailUrl, userAgent = streams.userAgent), resumePosMs)
            c.prepare()
            c.play()
        }
    }

    private fun playPreviousRelatedOnline() {
        val currentId = currentPlayingItem?.id ?: return
        val idx = currentList.indexOfFirst { it.id == currentId }
        val prevItem = when {
            idx > 0 -> currentList[idx - 1]
            currentList.isNotEmpty() -> currentList.last()
            else -> null
        } ?: return
        if (prevItem.isOnline) playOnlineItem(prevItem, isAudioMode)
    }

    private fun playNextRelatedOnline() {
        val currentId = currentPlayingItem?.id ?: return
        val idx = currentList.indexOfFirst { it.id == currentId }
        val nextItem = when {
            idx >= 0 && idx + 1 < currentList.size -> currentList[idx + 1]
            currentList.isNotEmpty() -> currentList[0]
            else -> null
        } ?: return
        if (nextItem.isOnline) playOnlineItem(nextItem, isAudioMode)
    }

    private fun playOfflineQueue(items: List<PlayItem>, startIndex: Int, audioOnly: Boolean) {
        if (items.isEmpty() || startIndex !in items.indices) return
        val controller = mediaController
        if (controller == null) {
            Toast.makeText(this, "Player tayar thay che, fari tap karo", Toast.LENGTH_SHORT).show()
            return
        }

        resolveRequestId++
        hasRetriedOnlineError = false
        hideWebFallback()
        isPlayingOnline = false
        currentResolvedStreams = null
        videoBufferingSpinner.visibility = View.GONE

        val mediaItems = items.mapNotNull { it.localUri?.let { uri -> buildMediaItem(uri, it.title, it.subtitle, it.thumbnailUrl) } }
        if (mediaItems.isEmpty()) return
        val selected = items[startIndex]
        currentPlayingItem = selected
        recordHistory(selected)

        controller.setMediaItems(mediaItems, startIndex, 0L)
        controller.prepare()
        controller.play()

        populateWatchUi(selected)
        isAudioMode = audioOnly
        openFullWatchScreen()
    }

    private fun recordHistory(item: PlayItem) {
        watchHistory.removeAll { it.id == item.id }
        watchHistory.add(0, item)
        if (watchHistory.size > 30) watchHistory.removeAt(watchHistory.lastIndex)
    }

    private fun populateWatchUi(item: PlayItem) {
        tvWatchTitle.text = item.title
        tvWatchChannel.text = item.subtitle
        tvWatchAvatar.text = item.subtitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        val meta = listOf(item.viewsText, item.uploadedText).filter { it.isNotBlank() }.joinToString("  •  ")
        tvWatchMeta.text = if (meta.isNotEmpty()) "$meta  •  ...more" else "Ad-Free PlayTube  •  ...more"

        isDescriptionExpanded = false
        tvWatchDescription.visibility = View.GONE
        tvWatchDescription.text = "${item.title}\nChannel: ${item.subtitle}"

        watchSeekBar.progress = 0
        tvTimeIndicator.text = "0:00 / ${item.durationText.ifBlank { "0:00" }}"

        refreshActionStates()
        relatedAdapter.submitList(currentList.filter { it.id != item.id })
    }

    private fun toggleAudioVideoMode() {
        isAudioMode = !isAudioMode
        applyAudioModeUi()
        val streams = currentResolvedStreams
        val item = currentPlayingItem
        val c = mediaController
        if (isPlayingOnline && streams != null && item != null && c != null) {
            val pos = c.currentPosition.coerceAtLeast(0L)
            startExoPlaybackForResolvedStreams(streams, item, pos)
        }
    }

    private fun applyAudioModeUi() {
        audioCoverOverlay.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        ivPipAudioBg.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        btnTopAudioSwitch.text = if (isAudioMode) "Video" else "Audio"
        tvAudioModePillText.text = if (isAudioMode) "Video Mode" else "Audio Mode"
    }

    private fun buildMediaItem(
        uri: String,
        title: String,
        artist: String,
        artworkUrl: String?,
        extraAudioUrl: String? = null,
        userAgent: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            if (!extraAudioUrl.isNullOrBlank()) {
                putString(PlaybackService.EXTRA_AUDIO_URL, extraAudioUrl)
            }
            if (!userAgent.isNullOrBlank()) {
                putString(PlaybackService.EXTRA_USER_AGENT, userAgent)
            }
        }
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setExtras(extras)
        if (!artworkUrl.isNullOrEmpty()) {
            metaBuilder.setArtworkUri(Uri.parse(artworkUrl))
        }
        val parsedUri = Uri.parse(uri)
        return MediaItem.Builder()
            .setMediaId(uri)
            .setUri(parsedUri)
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(parsedUri)
                    .build()
            )
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun showServerDialog() {
        val input = EditText(this).apply {
            hint = "https://pipedapi.kavin.rocks"
            setText(OnlineApiClient.getCustomServer(this@MainActivity))
        }
        AlertDialog.Builder(this)
            .setTitle("Backup Search Server (Optional)")
            .setMessage("Khali rakho to automatic Direct YouTube Search vapershe:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                OnlineApiClient.setCustomServer(this, input.text.toString())
                Toast.makeText(this, "Save thai gayu", Toast.LENGTH_SHORT).show()
                if (currentTab == R.id.nav_online) loadCurrentTab()
            }
            .setNeutralButton("Reset") { _, _ ->
                OnlineApiClient.setCustomServer(this, "")
                Toast.makeText(this, "Reset thai gayu", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
    }

    private fun showItems(items: List<PlayItem>, emptyMsg: String) {
        currentList = items
        adapter.submitList(items)
        if (items.isEmpty()) {
            tvEmpty.text = emptyMsg
            tvEmpty.visibility = View.VISIBLE
        } else {
            tvEmpty.visibility = View.GONE
        }
    }

    private fun setLoading(loading: Boolean) {
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun hasMediaPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStartupPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun isAdUrl(url: String): Boolean {
        val u = url.lowercase(Locale.US)
        return u.contains("doubleclick.net") ||
            u.contains("googlesyndication.com") ||
            u.contains("googleadservices.com") ||
            u.contains("adservice.google.") ||
            u.contains("/pagead/") ||
            u.contains("/ptracking") ||
            u.contains("/api/stats/ads") ||
            u.contains("/youtubei/v1/ad_break") ||
            u.contains("/get_midroll_info") ||
            u.contains("adformat=") ||
            u.contains("&ad_type=") ||
            u.contains("adunit=")
    }

    private fun addHomeRefreshButton() {
        val density = resources.displayMetrics.density
        val sizePx = (40 * density).toInt()
        val refreshBtn = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                marginEnd = (4 * density).toInt()
            }
            setImageResource(android.R.drawable.ic_popup_sync)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "Refresh"
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Refreshing...", Toast.LENGTH_SHORT).show()
                if (etSearch.text.isNotBlank()) runSearchAction() else loadCurrentTab()
            }
        }
        val insertIdx = (homeTopBar.childCount - 2).coerceAtLeast(0)
        homeTopBar.addView(refreshBtn, insertIdx)
    }

    private fun setupPullToRefresh() {
        var startY = 0f
        var triggered = false
        val thresholdPx = 140f * resources.displayMetrics.density
        recyclerView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    triggered = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - startY
                    if (!recyclerView.canScrollVertically(-1) && dy > thresholdPx && !triggered) {
                        triggered = true
                        Toast.makeText(this@MainActivity, "Refreshing...", Toast.LENGTH_SHORT).show()
                        if (etSearch.text.isNotBlank()) runSearchAction() else loadCurrentTab()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    triggered = false
                }
            }
            false
        }
    }

    private fun exitWebFullscreen() {
        customFullscreenView?.let { v ->
            rootContainer.removeView(v)
        }
        customFullscreenView = null
        try {
            customViewCallback?.onCustomViewHidden()
        } catch (_: Exception) {}
        customViewCallback = null
        isFullscreen = false
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())

        fallbackWebView?.let { wv ->
            wv.visibility = View.VISIBLE
            wv.onResume()
            wv.requestLayout()
            wv.invalidate()
            wv.postDelayed({
                wv.evaluateJavascript(
                    "(function(){window.__ptResumeAfterRotate=Date.now()+2000;window.dispatchEvent(new Event('resize'));var v=document.querySelector('video');if(v&&!v.ended){try{v.playbackRate=1.0;v.muted=false;v.volume=1.0;}catch(e){}if(v.paused){v.play().catch(function(){});}else{try{v.currentTime=v.currentTime;}catch(e){}}}})();",
                    null
                )
            }, 250L)
        }
    }

    private fun scheduleSearchSuggestions(rawQuery: String) {
        suggestionRunnable?.let { uiHandler.removeCallbacks(it) }
        val q = rawQuery.trim()
        val reqId = ++suggestionRequestId

        if (q.isEmpty()) {
            val hist = searchHistory.take(6).map { "🕒  $it" }
            if (hist.isEmpty()) {
                suggestionPopup?.dismiss()
            } else {
                showSuggestionPopup(hist)
            }
            return
        }

        val r = Runnable {
            ioExecutor.execute {
                val results = fetchYouTubeSuggestions(q)
                val matchingHist = searchHistory
                    .filter { it.contains(q, ignoreCase = true) }
                    .take(3)
                val combined = mutableListOf<String>()
                for (h in matchingHist) combined.add("🕒  $h")
                for (s in results) {
                    if (matchingHist.none { it.equals(s, ignoreCase = true) }) {
                        combined.add("🔍  $s")
                    }
                    if (combined.size >= 8) break
                }
                runOnUiThread {
                    if (reqId != suggestionRequestId || searchTopBar.visibility != View.VISIBLE) return@runOnUiThread
                    if (combined.isEmpty()) {
                        suggestionPopup?.dismiss()
                    } else {
                        showSuggestionPopup(combined)
                    }
                }
            }
        }
        suggestionRunnable = r
        uiHandler.postDelayed(r, 220L)
    }

    private fun fetchYouTubeSuggestions(query: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=gu&q=$encoded")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(body)
            val listArr = arr.optJSONArray(1) ?: return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until listArr.length()) {
                val item = listArr.optString(i).trim()
                if (item.isNotEmpty()) out.add(item)
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun showSuggestionPopup(items: List<String>) {
        if (isFinishing || isDestroyed) return
        suggestionItems.clear()
        suggestionItems.addAll(items)

        if (suggestionPopup == null) {
            val adp = object : ArrayAdapter<String>(
                this,
                android.R.layout.simple_list_item_1,
                suggestionItems
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent) as TextView
                    v.setTextColor(Color.WHITE)
                    v.textSize = 15f
                    v.setBackgroundColor(Color.parseColor("#181818"))
                    val padH = (16 * resources.displayMetrics.density).toInt()
                    val padV = (12 * resources.displayMetrics.density).toInt()
                    v.setPadding(padH, padV, padH, padV)
                    return v
                }
            }
            suggestionAdapter = adp
            suggestionPopup = ListPopupWindow(this).apply {
                anchorView = searchTopBar
                setAdapter(adp)
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                isModal = false
                inputMethodMode = ListPopupWindow.INPUT_METHOD_NEEDED
                setBackgroundDrawable(ColorDrawable(Color.parseColor("#181818")))
                setOnItemClickListener { _, _, position, _ ->
                    val raw = suggestionItems.getOrNull(position) ?: return@setOnItemClickListener
                    val clean = raw.removePrefix("🕒  ").removePrefix("🔍  ").trim()
                    dismiss()
                    etSearch.setText(clean)
                    etSearch.setSelection(clean.length)
                    hideKeyboard()
                    runSearchAction()
                }
            }
        } else {
            suggestionAdapter?.notifyDataSetChanged()
        }

        suggestionPopup?.let { pop ->
            if (!pop.isShowing) {
                pop.show()
            }
        }
    }

    private fun showWebFallback(videoId: String) {
        if (videoId.isBlank()) return
        videoBufferingSpinner.visibility = View.GONE
        watchPlayerView.player = null
        watchPlayerView.visibility = View.GONE
        videoControlsOverlay.visibility = View.GONE
        mediaController?.pause()
        mediaController?.stop()
        mediaController?.clearMediaItems()

        val gapPx = (4 * resources.displayMetrics.density).toInt()
        watchVideoBox.setBackgroundColor(Color.parseColor("#121212"))
        watchVideoBox.setPadding(gapPx, gapPx, gapPx, gapPx)

        val injectCleanPlayerJs = """
            (function() {
                try {
                    Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                    Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                    document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                    document.addEventListener('webkitvisibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                    window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
                    window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
                } catch(e) {}

                window.__ptResumeAfterRotate = Date.now() + 2000;

                function applyCss() {
                    if (!document.head) return;
                    var vp = document.querySelector('meta[name="viewport"]');
                    if (!vp) {
                        vp = document.createElement('meta');
                        vp.name = 'viewport';
                        document.head.appendChild(vp);
                    }
                    vp.setAttribute('content', 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no');

                    var style = document.getElementById('pt-clean-style');
                    if (!style) {
                        style = document.createElement('style');
                        style.id = 'pt-clean-style';
                        style.textContent =
                            'html, body, ytm-app, #app, .page-container, ytm-watch { margin: 0 !important; padding: 0 !important; top: 0 !important; left: 0 !important; width: 100% !important; height: 100% !important; background: #000 !important; overflow: hidden !important; }' +
                            'ytm-mobile-topbar-renderer, .mobile-topbar-header, header, ytm-pivot-bar-renderer, .watch-below-the-player, ytm-single-column-watch-next-results-renderer, ytm-slim-video-metadata-section-renderer, ytm-item-section-renderer, ytm-app-banner, .ytm-autonav-bar, .open-app-button, .ytp-unmute, button.ytp-unmute, .video-ads, .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-player-overlay, ytm-promoted-sparkles-web-renderer, ytm-companion-ad-renderer, ytm-ad-slot-renderer { display: none !important; height: 0 !important; max-height: 0 !important; }' +
                            '#player-container-id, .player-container, .player-size { position: fixed !important; top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important; width: 100% !important; height: 100% !important; margin: 0 !important; padding: 0 !important; z-index: 10 !important; background: #000 !important; }' +
                            '#player, .html5-video-player, .html5-video-container { position: relative !important; width: 100% !important; height: 100% !important; top: 0 !important; left: 0 !important; background: #000 !important; }' +
                            'video, video.html5-main-video { position: absolute !important; top: 0 !important; left: 0 !important; width: 100% !important; height: 100% !important; object-fit: contain !important; background: #000 !important; z-index: 1 !important; }' +
                            '.player-controls-overlay, .player-controls-top, .player-controls-bottom, .player-controls-middle, .ytp-chrome-bottom { z-index: 50 !important; pointer-events: auto !important; }' +
                            'dialog, [role="dialog"], [role="menu"], .bottom-sheet-container, ytm-bottom-sheet-renderer, .menu-container, .ytm-menu-popup-renderer, .yt-spec-bottom-sheet-layout, c3-overlay { z-index: 999999 !important; max-height: 96vh !important; overflow-y: auto !important; visibility: visible !important; pointer-events: auto !important; }';
                        document.head.appendChild(style);
                    }
                    document.documentElement.style.setProperty('--ytm-header-height', '0px');
                    window.scrollTo(0, 0);
                }

                function forcePlayMainVideo() {
                    var player = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                    if (isAd) return;
                    var v = document.querySelector('video');
                    if (v && !v.ended) {
                        try { v.playbackRate = 1.0; } catch(e) {}
                        v.muted = false;
                        v.volume = 1.0;
                        if (v.paused) {
                            if (player && typeof player.playVideo === 'function') {
                                try { player.playVideo(); } catch(e) {}
                            }
                            v.play().catch(function(){});
                        }
                    }
                }

                function attachSmoothSeekHook() {
                    var v = document.querySelector('video');
                    if (!v || v.__ptHooked) return;
                    v.__ptHooked = true;
                    v.muted = false;
                    v.volume = 1.0;
                    try { v.playbackRate = 1.0; } catch(e) {}

                    var wasPlayingBeforeSeek = false;
                    v.addEventListener('seeking', function() {
                        wasPlayingBeforeSeek = !v.paused;
                    });
                    v.addEventListener('seeked', function() {
                        if (wasPlayingBeforeSeek && v.paused) {
                            v.play().catch(function(){});
                        }
                        if (window.AndroidBridge) {
                            AndroidBridge.onState(!v.paused, Math.floor((v.currentTime||0)*1000), Math.floor((isFinite(v.duration)?v.duration:0)*1000));
                        }
                    });
                    v.addEventListener('play', function() {
                        try { v.playbackRate = 1.0; } catch(e) {}
                        if (window.AndroidBridge) {
                            AndroidBridge.onState(true, Math.floor((v.currentTime||0)*1000), Math.floor((isFinite(v.duration)?v.duration:0)*1000));
                        }
                    });
                    v.addEventListener('pause', function() {
                        var player = document.querySelector('#movie_player, .html5-video-player');
                        var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                        if (!isAd && !v.ended && Date.now() < (window.__ptResumeAfterRotate || 0)) {
                            setTimeout(forcePlayMainVideo, 120);
                            return;
                        }
                        if (window.AndroidBridge) {
                            AndroidBridge.onState(false, Math.floor((v.currentTime||0)*1000), Math.floor((isFinite(v.duration)?v.duration:0)*1000));
                        }
                    });
                    v.addEventListener('loadedmetadata', function() {
                        try { v.playbackRate = 1.0; } catch(e) {}
                        if (Date.now() < (window.__ptResumeAfterRotate || 0)) {
                            forcePlayMainVideo();
                        }
                        if (window.AndroidBridge) {
                            AndroidBridge.onState(!v.paused, Math.floor((v.currentTime||0)*1000), Math.floor((isFinite(v.duration)?v.duration:0)*1000));
                        }
                    });
                    v.addEventListener('timeupdate', function() {
                        var now = Date.now();
                        if (!v.__ptLastSync || now - v.__ptLastSync > 1200) {
                            v.__ptLastSync = now;
                            if (window.AndroidBridge) {
                                AndroidBridge.onState(!v.paused, Math.floor((v.currentTime||0)*1000), Math.floor((isFinite(v.duration)?v.duration:0)*1000));
                            }
                        }
                    });
                    v.addEventListener('ended', function() {
                        var player = document.querySelector('#movie_player, .html5-video-player');
                        var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                        if (isAd) {
                            window.__ptResumeAfterRotate = Date.now() + 2000;
                            setTimeout(forcePlayMainVideo, 150);
                            return;
                        }
                        if (window.AndroidBridge) {
                            AndroidBridge.onEnded();
                        }
                    });
                }

                var wasAd = false;
                function handleAdsOnly() {
                    attachSmoothSeekHook();
                    var player = document.querySelector('#movie_player, .html5-video-player');
                    var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                    var v = document.querySelector('video');

                    if (isAd) {
                        wasAd = true;
                        window.__ptResumeAfterRotate = Date.now() + 2500;
                        var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[class*="skip-button"], button[class*="skip-ad"]');
                        if (skipBtn) {
                            try { skipBtn.click(); } catch(e) {}
                        }
                        if (v && isFinite(v.duration) && v.duration > 0.5 && v.duration <= 65) {
                            v.muted = true;
                            try {
                                if (v.currentTime < v.duration - 0.6) {
                                    v.currentTime = v.duration - 0.3;
                                }
                                v.playbackRate = 8.0;
                            } catch(e) {}
                        }
                    } else {
                        if (wasAd) {
                            wasAd = false;
                            window.__ptResumeAfterRotate = Date.now() + 2000;
                            setTimeout(forcePlayMainVideo, 120);
                        }
                        if (v && v.playbackRate !== 1.0) {
                            try { v.playbackRate = 1.0; } catch(e) {}
                        }
                    }
                }

                applyCss();
                if (!window.__ptFsHooked) {
                    window.__ptFsHooked = true;
                    document.addEventListener('fullscreenchange', function() {
                        if (!document.fullscreenElement) {
                            window.__ptResumeAfterRotate = Date.now() + 1800;
                            setTimeout(applyCss, 150);
                            setTimeout(forcePlayMainVideo, 250);
                        }
                    });
                    window.addEventListener('resize', applyCss);
                }

                setTimeout(applyCss, 500);
                setTimeout(function() {
                    applyCss();
                    attachSmoothSeekHook();
                    var unmuteBtn = document.querySelector('.ytp-unmute');
                    if (unmuteBtn) { try { unmuteBtn.click(); } catch(e) {} }
                    forcePlayMainVideo();
                }, 1000);

                if (!window.__ptAdInterval) {
                    window.__ptAdInterval = setInterval(handleAdsOnly, 750);
                }
            })();
        """.trimIndent()

        val wv = fallbackWebView ?: object : WebView(this) {
            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(View.VISIBLE)
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setLayerType(View.LAYER_TYPE_NONE, null)
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
            settings.setSupportZoom(false)
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (customFullscreenView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customFullscreenView = view
                    customViewCallback = callback
                    isFullscreen = true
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
                    val ctrl = WindowCompat.getInsetsController(window, window.decorView)
                    ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    ctrl.hide(WindowInsetsCompat.Type.systemBars())
                }

                override fun onHideCustomView() {
                    exitWebFullscreen()
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString().orEmpty()
                    if (reqUrl.isNotBlank() && isAdUrl(reqUrl)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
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
                    if (u.startsWith("intent://") || u.startsWith("vnd.youtube") || u.startsWith("market://")) {
                        return true
                    }
                    return false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(injectCleanPlayerJs, null)
                }
            }
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onState(playing: Boolean, posMs: Long, durMs: Long) {
                    WebPlaybackBridge.updatePlaybackState(playing, posMs, durMs)
                }

                @JavascriptInterface
                fun onEnded() {
                    runOnUiThread {
                        if (isPlayingOnline) playNextRelatedOnline()
                    }
                }
            }, "AndroidBridge")
            watchVideoBox.addView(this)
            fallbackWebView = this
        }
        wv.onResume()
        wv.visibility = View.VISIBLE
        wv.bringToFront()
        wv.requestFocus()
        val activeItem = currentPlayingItem
        WebPlaybackBridge.startWebPlayback(
            id = videoId,
            videoTitle = activeItem?.title ?: tvWatchTitle.text?.toString().orEmpty(),
            channelName = activeItem?.subtitle ?: tvWatchChannel.text?.toString().orEmpty(),
            thumbUrl = activeItem?.thumbnailUrl,
            durMs = (activeItem?.durationSec ?: 0L) * 1000L
        )
        try {
            startService(Intent(this, PlaybackService::class.java))
        } catch (_: Exception) {}
        wv.loadUrl("https://m.youtube.com/watch?v=$videoId")
    }

    private fun hideWebFallback() {
        WebPlaybackBridge.stopWebPlayback()
        watchVideoBox.setPadding(0, 0, 0, 0)
        watchVideoBox.setBackgroundColor(Color.BLACK)
        fallbackWebView?.let { wv ->
            wv.loadUrl("about:blank")
            wv.visibility = View.GONE
        }
        watchPlayerView.visibility = View.VISIBLE
        attachActivePlayerSurface()
    }


    override fun onDestroy() {
        WebPlaybackBridge.uiCommandHandler = null
        mediaController?.removeListener(exoListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        super.onDestroy()
    }

}
