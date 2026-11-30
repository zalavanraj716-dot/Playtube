package com.example.playtube

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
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
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.card.MaterialCardView
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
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
    private lateinit var tvWatchAvatar: TextView
    private lateinit var tvWatchChannel: TextView
    private lateinit var btnSubscribe: TextView
    private lateinit var btnLikePill: LinearLayout
    private lateinit var tvLikeText: TextView
    private lateinit var btnDislikePill: LinearLayout
    private lateinit var btnSharePill: LinearLayout
    private lateinit var btnAudioModePill: LinearLayout
    private lateinit var tvAudioModePillText: TextView
    private lateinit var commentCard: LinearLayout
    private lateinit var relatedRecyclerView: RecyclerView

    private lateinit var floatingPipCard: MaterialCardView
    private lateinit var pipPlayerView: PlayerView
    private lateinit var ivPipAudioBg: ImageView
    private lateinit var btnPipPlayPause: ImageButton
    private lateinit var btnPipClose: ImageButton

    private lateinit var adapter: MediaAdapter
    private lateinit var relatedAdapter: MediaAdapter
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var currentTab = R.id.nav_online
    private var selectedFilter = "All"
    private var rawOnlineItems: List<PlayItem> = emptyList()
    private var currentList: List<PlayItem> = emptyList()
    private var cachedVideos: List<PlayItem> = emptyList()
    private var cachedSongs: List<PlayItem> = emptyList()
    private var currentOnlineStream: ResolvedStream? = null
    private var currentCandidates: List<StreamCandidate> = emptyList()
    private var currentCandidateIndex = 0
    private var currentPlayingItem: PlayItem? = null

    private var isAudioMode = false
    private var isWatchExpanded = false
    private var isFloatingPipVisible = false
    private var isFullscreen = false
    private var isSeeking = false
    private var isSubscribed = false
    private var isLiked = false
    private var pipInitializedPosition = false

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
                if (dur > 0L) {
                    watchSeekBar.max = dur.toInt()
                    watchSeekBar.progress = pos.toInt()
                    tvTimeIndicator.text =
                        "${OnlineApiClient.formatSeconds(pos / 1000L)} / ${OnlineApiClient.formatSeconds(dur / 1000L)}"
                } else {
                    tvTimeIndicator.text = "${OnlineApiClient.formatSeconds(pos / 1000L)} / 0:00"
                }
            }
            uiHandler.postDelayed(this, 500L)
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

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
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

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val meta = mediaItem?.mediaMetadata ?: return
            val title = meta.title?.toString() ?: "Playing"
            val channel = meta.artist?.toString() ?: "PlayTube"
            tvWatchTitle.text = title
            tvWatchChannel.text = channel
            tvWatchAvatar.text = channel.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        }

        override fun onPlayerError(error: PlaybackException) {
            if (currentCandidates.isNotEmpty() && currentCandidateIndex + 1 < currentCandidates.size) {
                currentCandidateIndex++
                playCandidateAt(currentCandidateIndex)
            } else {
                Toast.makeText(
                    this@MainActivity,
                    "Stream error (${error.errorCodeName}). Bijo video try karo.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclers()
        setupWatchGesturesAndControls()
        setupFeedListeners()
        setupBackNavigation()
        requestStartupPermissions()
        loadCurrentTab()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            val controller = controllerFuture?.get() ?: return@addListener
            mediaController = controller
            controller.addListener(playerListener)
            attachActivePlayerSurface()
            uiHandler.post(progressUpdateRunnable)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacks(autoHideRunnable)
        uiHandler.removeCallbacks(progressUpdateRunnable)
        mediaController?.removeListener(playerListener)
        watchPlayerView.player = null
        pipPlayerView.player = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        btnBack = findViewById(R.id.btnBack)
        etSearch = findViewById(R.id.etSearch)
        btnClear = findViewById(R.id.btnClear)
        btnMic = findViewById(R.id.btnMic)
        btnMenu = findViewById(R.id.btnMenu)
        chipBar = findViewById(R.id.chipBar)
        chipViews = listOf(
            findViewById(R.id.chipAll),
            findViewById(R.id.chipShorts),
            findViewById(R.id.chipMusic),
            findViewById(R.id.chipVideos),
            findViewById(R.id.chipLong)
        )
        progressBar = findViewById(R.id.progressBar)
        tvEmpty = findViewById(R.id.tvEmpty)
        recyclerView = findViewById(R.id.recyclerView)
        bottomNav = findViewById(R.id.bottomNav)

        watchSheet = findViewById(R.id.watchSheet)
        watchVideoBox = findViewById(R.id.watchVideoBox)
        watchPlayerView = findViewById(R.id.watchPlayerView)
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
        tvWatchAvatar = findViewById(R.id.tvWatchAvatar)
        tvWatchChannel = findViewById(R.id.tvWatchChannel)
        btnSubscribe = findViewById(R.id.btnSubscribe)
        btnLikePill = findViewById(R.id.btnLikePill)
        tvLikeText = findViewById(R.id.tvLikeText)
        btnDislikePill = findViewById(R.id.btnDislikePill)
        btnSharePill = findViewById(R.id.btnSharePill)
        btnAudioModePill = findViewById(R.id.btnAudioModePill)
        tvAudioModePillText = findViewById(R.id.tvAudioModePillText)
        commentCard = findViewById(R.id.commentCard)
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
            popup.menu.add(0, 1, 0, "Speed: 1.0x (Normal)")
            popup.menu.add(0, 2, 1, "Speed: 1.25x")
            popup.menu.add(0, 3, 2, "Speed: 1.5x")
            popup.menu.add(0, 4, 3, "Speed: 2.0x")
            popup.setOnMenuItemClickListener { item ->
                val speed = when (item.itemId) {
                    2 -> 1.25f
                    3 -> 1.5f
                    4 -> 2.0f
                    else -> 1.0f
                }
                mediaController?.setPlaybackSpeed(speed)
                Toast.makeText(this, "Speed: ${speed}x", Toast.LENGTH_SHORT).show()
                true
            }
            popup.show()
        }

        btnWatchPlayPause.setOnClickListener {
            val c = mediaController ?: return@setOnClickListener
            if (c.isPlaying) c.pause() else c.play()
        }

        btnWatchPrev.setOnClickListener {
            scheduleAutoHideControls()
            val c = mediaController ?: return@setOnClickListener
            if (c.hasPreviousMediaItem()) {
                c.seekToPreviousMediaItem()
            } else {
                c.seekTo(0L)
            }
        }

        btnWatchNext.setOnClickListener {
            scheduleAutoHideControls()
            val c = mediaController ?: return@setOnClickListener
            if (c.hasNextMediaItem()) {
                c.seekToNextMediaItem()
            } else {
                playNextRelatedOnline()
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
                mediaController?.seekTo((seekBar?.progress ?: 0).toLong())
                scheduleAutoHideControls()
            }
        })

        btnFullscreen.setOnClickListener {
            toggleFullscreen(!isFullscreen)
            scheduleAutoHideControls()
        }

        btnSubscribe.setOnClickListener {
            isSubscribed = !isSubscribed
            btnSubscribe.text = if (isSubscribed) "Subscribed" else "Subscribe"
            btnSubscribe.alpha = if (isSubscribed) 0.75f else 1.0f
        }

        btnLikePill.setOnClickListener {
            isLiked = !isLiked
            tvLikeText.text = if (isLiked) "Liked" else "Like"
        }

        btnDislikePill.setOnClickListener {
            isLiked = false
            tvLikeText.text = "Like"
        }

        btnSharePill.setOnClickListener {
            val item = currentPlayingItem ?: return@setOnClickListener
            val shareText = if (item.isOnline) {
                "${item.title}\nhttps://youtu.be/${item.id}"
            } else {
                item.title
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            startActivity(Intent.createChooser(sendIntent, "Share"))
        }

        commentCard.setOnClickListener {
            val input = EditText(this).apply { hint = "Comment lakho..." }
            AlertDialog.Builder(this)
                .setTitle("Comments")
                .setView(input)
                .setPositiveButton("Post") { _, _ ->
                    if (input.text.isNotBlank()) {
                        Toast.makeText(this, "Comment add thai gayi", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        btnPipPlayPause.setOnClickListener {
            val c = mediaController ?: return@setOnClickListener
            if (c.isPlaying) c.pause() else c.play()
        }

        btnPipClose.setOnClickListener {
            closeFloatingPip()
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
        attachActivePlayerSurface()
        applyAudioModeUi()
        setDarkStatusBar(true)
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
        setDarkStatusBar(false)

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
        mediaController?.stop()
        mediaController?.clearMediaItems()
        setDarkStatusBar(false)
    }

    private fun attachActivePlayerSurface() {
        val c = mediaController ?: return
        if (isWatchExpanded) {
            pipPlayerView.player = null
            watchPlayerView.player = c
        } else if (isFloatingPipVisible) {
            watchPlayerView.player = null
            pipPlayerView.player = c
        }
    }

    private fun toggleFullscreen(enable: Boolean) {
        isFullscreen = enable
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val params = watchVideoBox.layoutParams
        if (enable) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            watchDetailsScroll.visibility = View.GONE
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            btnFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            watchDetailsScroll.visibility = View.VISIBLE
            params.height = (225 * resources.displayMetrics.density).toInt()
            btnFullscreen.setImageResource(R.drawable.ic_fullscreen)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        watchVideoBox.layoutParams = params
    }

    private fun setDarkStatusBar(dark: Boolean) {
        window.statusBarColor = if (dark) Color.parseColor("#0F0F0F") else Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isFullscreen -> toggleFullscreen(false)
                    isWatchExpanded -> minimizeToFloatingPip()
                    etSearch.text.isNotEmpty() -> {
                        etSearch.setText("")
                        loadCurrentTab()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun setupFeedListeners() {
        btnBack.setOnClickListener {
            if (etSearch.text.isNotEmpty()) {
                etSearch.setText("")
                hideKeyboard()
                loadCurrentTab()
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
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
            popup.menu.add(0, 2, 1, "Server Settings")
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> if (etSearch.text.isNotBlank()) runSearchAction() else loadCurrentTab()
                    2 -> showServerDialog()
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
            etSearch.setText("")
            loadCurrentTab()
            true
        }
    }

    private fun selectFilterChip(filter: String) {
        selectedFilter = filter
        for (chip in chipViews) {
            val active = chip.text.toString() == filter
            chip.setBackgroundResource(if (active) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected)
            chip.setTextColor(if (active) Color.WHITE else Color.parseColor("#0F0F0F"))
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
        val q = etSearch.text.toString().trim()
        if (currentTab == R.id.nav_online) {
            if (q.isEmpty()) {
                loadCurrentTab()
                return
            }
            if (q.startsWith("http://") || q.startsWith("https://")) {
                val vidId = OnlineApiClient.extractVideoId(q)
                if (vidId != null) {
                    val directItem = PlayItem(vidId, "Loading...", "YouTube Link", "", 0L, "", "", null, null, true, false)
                    playOnlineItem(directItem, false)
                    return
                } else {
                    playDirectUrl(q)
                    return
                }
            }
            setLoading(true)
            ioExecutor.execute {
                val results = OnlineApiClient.search(this, q)
                runOnUiThread {
                    setLoading(false)
                    rawOnlineItems = results
                    if (results.isEmpty()) {
                        showItems(emptyList(), "Koi online result nathi malyu. Fari try karo.")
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
                            showItems(emptyList(), "Online feed load na thayu. Search bar ma naam lakho.")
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
        setLoading(true)
        ioExecutor.execute {
            val stream = OnlineApiClient.resolveStream(this, item.id)
            runOnUiThread {
                setLoading(false)
                if (stream == null || stream.candidates.isEmpty()) {
                    Toast.makeText(this, "Stream load na thayu. Bijo video try karo.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                currentOnlineStream = stream
                currentCandidates = stream.candidates
                currentCandidateIndex = 0
                val resolvedItem = item.copy(
                    title = stream.title.ifBlank { item.title },
                    subtitle = stream.author.ifBlank { item.subtitle }
                )
                currentPlayingItem = resolvedItem
                isAudioMode = audioOnly
                playCandidateAt(0)
            }
        }
    }

    private fun playCandidateAt(index: Int) {
        val stream = currentOnlineStream ?: return
        val item = currentPlayingItem ?: return
        val candidate = currentCandidates.getOrNull(index) ?: return
        val playUrl = if (isAudioMode) candidate.audioUrl else candidate.videoUrl
        val mediaItem = buildMediaItem(playUrl, item.title, item.subtitle, stream.thumbnailUrl)
        startPlayback(listOf(mediaItem), 0, item, isAudioMode)
    }

    private fun playNextRelatedOnline() {
        val currentId = currentPlayingItem?.id ?: return
        val idx = currentList.indexOfFirst { it.id == currentId }
        val nextItem = when {
            idx >= 0 && idx + 1 < currentList.size -> currentList[idx + 1]
            currentList.isNotEmpty() -> currentList[0]
            else -> null
        } ?: return
        if (nextItem.isOnline) {
            playOnlineItem(nextItem, isAudioMode)
        }
    }

    private fun playDirectUrl(url: String) {
        currentOnlineStream = null
        currentCandidates = emptyList()
        val isAudio = url.endsWith(".mp3", true) || url.endsWith(".m4a", true)
        val item = PlayItem("direct", "Direct Stream", url, "", 0L, "", "", null, url, true, isAudio)
        currentPlayingItem = item
        val mediaItem = buildMediaItem(url, "Direct Stream", url, null)
        startPlayback(listOf(mediaItem), 0, item, isAudio)
    }

    private fun playOfflineQueue(items: List<PlayItem>, startIndex: Int, audioOnly: Boolean) {
        if (items.isEmpty() || startIndex !in items.indices) return
        currentOnlineStream = null
        currentCandidates = emptyList()
        val mediaItems = items.mapNotNull { it.localUri?.let { uri -> buildMediaItem(uri, it.title, it.subtitle, null) } }
        if (mediaItems.isEmpty()) return
        val selected = items[startIndex]
        currentPlayingItem = selected
        startPlayback(mediaItems, startIndex, selected, audioOnly)
    }

    private fun startPlayback(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        item: PlayItem,
        audioOnly: Boolean
    ) {
        val controller = mediaController
        if (controller == null) {
            Toast.makeText(this, "Player tayar thay che, fari tap karo", Toast.LENGTH_SHORT).show()
            return
        }
        controller.setMediaItems(mediaItems, startIndex, 0L)
        controller.prepare()
        controller.play()

        tvWatchTitle.text = item.title
        tvWatchChannel.text = item.subtitle
        tvWatchAvatar.text = item.subtitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        val meta = listOf(item.viewsText, item.uploadedText).filter { it.isNotBlank() }.joinToString("  •  ")
        tvWatchMeta.text = if (meta.isNotEmpty()) "$meta  •  ...more" else "Ad-Free PlayTube  •  ...more"

        isSubscribed = false
        isLiked = false
        btnSubscribe.text = "Subscribe"
        btnSubscribe.alpha = 1.0f
        tvLikeText.text = "Like"

        relatedAdapter.submitList(currentList.filter { it.id != item.id })

        isAudioMode = audioOnly
        openFullWatchScreen()
    }

    private fun toggleAudioVideoMode() {
        isAudioMode = !isAudioMode
        applyAudioModeUi()

        val stream = currentOnlineStream
        val candidate = currentCandidates.getOrNull(currentCandidateIndex)
        val controller = mediaController
        if (stream != null && candidate != null && controller != null) {
            val pos = controller.currentPosition
            val wasPlaying = controller.isPlaying
            val url = if (isAudioMode) candidate.audioUrl else candidate.videoUrl
            val mediaItem = buildMediaItem(url, stream.title, stream.author, stream.thumbnailUrl)
            controller.setMediaItem(mediaItem, pos)
            controller.prepare()
            controller.playWhenReady = wasPlaying
        }
    }

    private fun applyAudioModeUi() {
        audioCoverOverlay.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        ivPipAudioBg.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        btnTopAudioSwitch.text = if (isAudioMode) "Video" else "Audio"
        tvAudioModePillText.text = if (isAudioMode) "Video Mode" else "Audio Mode"
    }

    private fun buildMediaItem(uri: String, title: String, artist: String, artworkUrl: String?): MediaItem {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
        if (!artworkUrl.isNullOrEmpty()) {
            metaBuilder.setArtworkUri(Uri.parse(artworkUrl))
        }
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun showServerDialog() {
        val input = EditText(this).apply {
            hint = "https://pipedapi.kavin.rocks"
            setText(OnlineApiClient.getCustomServer(this@MainActivity))
        }
        AlertDialog.Builder(this)
            .setTitle("Online Server URL (Optional)")
            .setMessage("Piped ya Invidious server URL lakho (khali rakho to automatic multi-source vapershe):")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                OnlineApiClient.setCustomServer(this, input.text.toString())
                Toast.makeText(this, "Server save thai gayu", Toast.LENGTH_SHORT).show()
                if (currentTab == R.id.nav_online) loadCurrentTab()
            }
            .setNeutralButton("Reset") { _, _ ->
                OnlineApiClient.setCustomServer(this, "")
                Toast.makeText(this, "Default servers reset thaya", Toast.LENGTH_SHORT).show()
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
}
