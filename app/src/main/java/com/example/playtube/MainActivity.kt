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
    private lateinit var youtubeWebContainer: FrameLayout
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
    private lateinit var btnAudioModePill: LinearLayout
    private lateinit var tvAudioModePillText: TextView
    private lateinit var commentCard: LinearLayout
    private lateinit var tvCommentTitle: TextView
    private lateinit var tvCommentPreview: TextView
    private lateinit var relatedRecyclerView: RecyclerView

    private lateinit var floatingPipCard: MaterialCardView
    private lateinit var pipPlayerView: PlayerView
    private lateinit var pipWebHolder: FrameLayout
    private lateinit var ivPipAudioBg: ImageView
    private lateinit var btnPipPlayPause: ImageButton
    private lateinit var btnPipClose: ImageButton

    private lateinit var adapter: MediaAdapter
    private lateinit var relatedAdapter: MediaAdapter
    private lateinit var ytPlayer: YouTubeWebPlayer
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
    private var currentPlayingItem: PlayItem? = null
    private val watchHistory = mutableListOf<PlayItem>()
    private val subscribedChannels = mutableSetOf<String>()
    private val likedVideos = mutableSetOf<String>()
    private val dislikedVideos = mutableSetOf<String>()
    private val videoComments = mutableMapOf<String, MutableList<String>>()

    private var isPlayingOnlineWeb = false
    private var isWebVideoPlaying = false
    private var onlineDurationMs = 0L
    private var isAudioMode = false
    private var isWatchExpanded = false
    private var isFloatingPipVisible = false
    private var isFullscreen = false
    private var isSeeking = false
    private var isDescriptionExpanded = false
    private var pipInitializedPosition = false

    private val autoHideRunnable = Runnable {
        if (isAnyVideoPlaying() && !isSeeking) {
            hideVideoControls()
        }
    }

    private val offlineProgressRunnable = object : Runnable {
        override fun run() {
            if (!isPlayingOnlineWeb && !isSeeking) {
                val c = mediaController
                if (c != null) {
                    val dur = c.duration.coerceAtLeast(0L)
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    updateSeekbarAndTime(pos, dur)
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

    private val exoListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlayingOnlineWeb) {
                syncPlayPauseIcons(isPlaying)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!isPlayingOnlineWeb) {
                val meta = mediaItem?.mediaMetadata ?: return
                val title = meta.title?.toString() ?: "Playing"
                val channel = meta.artist?.toString() ?: "PlayTube"
                tvWatchTitle.text = title
                tvWatchChannel.text = channel
                tvWatchAvatar.text = channel.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!isPlayingOnlineWeb) {
                Toast.makeText(this@MainActivity, "Offline file error: ${error.errorCodeName}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        window.statusBarColor = Color.parseColor("#0F0F0F")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        bindViews()
        applyExact16By9VideoBoxHeight()
        setupYouTubeWebPlayer()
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
            controller.addListener(exoListener)
            attachActivePlayerSurface()
            uiHandler.post(offlineProgressRunnable)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacks(autoHideRunnable)
        uiHandler.removeCallbacks(offlineProgressRunnable)
        mediaController?.removeListener(exoListener)
        watchPlayerView.player = null
        pipPlayerView.player = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    override fun onDestroy() {
        ytPlayer.destroy()
        super.onDestroy()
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
        youtubeWebContainer = findViewById(R.id.youtubeWebContainer)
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
        btnAudioModePill = findViewById(R.id.btnAudioModePill)
        tvAudioModePillText = findViewById(R.id.tvAudioModePillText)
        commentCard = findViewById(R.id.commentCard)
        tvCommentTitle = findViewById(R.id.tvCommentTitle)
        tvCommentPreview = findViewById(R.id.tvCommentPreview)
        relatedRecyclerView = findViewById(R.id.relatedRecyclerView)

        floatingPipCard = findViewById(R.id.floatingPipCard)
        pipPlayerView = findViewById(R.id.pipPlayerView)
        pipWebHolder = findViewById(R.id.pipWebHolder)
        ivPipAudioBg = findViewById(R.id.ivPipAudioBg)
        btnPipPlayPause = findViewById(R.id.btnPipPlayPause)
        btnPipClose = findViewById(R.id.btnPipClose)
    }

    private fun setupYouTubeWebPlayer() {
        ytPlayer = YouTubeWebPlayer(this, object : YouTubeWebPlayer.Listener {
            override fun onPlaybackStateChanged(isPlaying: Boolean) {
                if (isPlayingOnlineWeb) {
                    isWebVideoPlaying = isPlaying
                    syncPlayPauseIcons(isPlaying)
                }
            }

            override fun onProgressUpdate(positionMs: Long, durationMs: Long) {
                if (isPlayingOnlineWeb && !isSeeking) {
                    onlineDurationMs = durationMs
                    updateSeekbarAndTime(positionMs, durationMs)
                }
            }

            override fun onVideoMetadata(title: String, channel: String) {
                if (isPlayingOnlineWeb) {
                    val curTitle = tvWatchTitle.text?.toString() ?: ""
                    if (curTitle.isBlank() || curTitle == "Loading...") {
                        tvWatchTitle.text = title
                    }
                    if (channel.isNotBlank() && (tvWatchChannel.text.isNullOrBlank() || tvWatchChannel.text == "YouTube Link")) {
                        tvWatchChannel.text = channel
                        tvWatchAvatar.text = channel.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
                    }
                }
            }

            override fun onVideoEnded() {
                if (isPlayingOnlineWeb) {
                    playNextRelatedOnline()
                }
            }
        })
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
            popup.menu.add(0, 1, 0, "Speed: 0.5x")
            popup.menu.add(0, 2, 1, "Speed: 1.0x (Normal)")
            popup.menu.add(0, 3, 2, "Speed: 1.25x")
            popup.menu.add(0, 4, 3, "Speed: 1.5x")
            popup.menu.add(0, 5, 4, "Speed: 2.0x")
            popup.menu.add(0, 6, 5, if (isAudioMode) "Switch to Video Mode" else "Switch to Audio Mode")
            popup.setOnMenuItemClickListener { item ->
                if (item.itemId == 6) {
                    toggleAudioVideoMode()
                    return@setOnMenuItemClickListener true
                }
                val speed = when (item.itemId) {
                    1 -> 0.5f
                    3 -> 1.25f
                    4 -> 1.5f
                    5 -> 2.0f
                    else -> 1.0f
                }
                if (isPlayingOnlineWeb) {
                    ytPlayer.setPlaybackSpeed(speed)
                } else {
                    mediaController?.setPlaybackSpeed(speed)
                }
                Toast.makeText(this, "Playback Speed: ${speed}x", Toast.LENGTH_SHORT).show()
                true
            }
            popup.show()
        }

        btnWatchPlayPause.setOnClickListener { togglePlayPause() }
        btnPipPlayPause.setOnClickListener { togglePlayPause() }

        btnWatchPrev.setOnClickListener {
            scheduleAutoHideControls()
            if (isPlayingOnlineWeb) {
                playPreviousRelatedOnline()
            } else {
                val c = mediaController ?: return@setOnClickListener
                if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem() else c.seekTo(0L)
            }
        }

        btnWatchNext.setOnClickListener {
            scheduleAutoHideControls()
            if (isPlayingOnlineWeb) {
                playNextRelatedOnline()
            } else {
                val c = mediaController ?: return@setOnClickListener
                if (c.hasNextMediaItem()) c.seekToNextMediaItem()
            }
        }

        watchSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = if (isPlayingOnlineWeb) onlineDurationMs else (mediaController?.duration ?: 0L)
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
                if (isPlayingOnlineWeb) {
                    ytPlayer.seekTo(targetMs)
                } else {
                    mediaController?.seekTo(targetMs)
                }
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
            if (likedVideos.contains(id)) {
                likedVideos.remove(id)
            } else {
                likedVideos.add(id)
                dislikedVideos.remove(id)
            }
            refreshActionStates()
        }

        btnDislikePill.setOnClickListener {
            val id = currentPlayingItem?.id ?: return@setOnClickListener
            if (dislikedVideos.contains(id)) {
                dislikedVideos.remove(id)
            } else {
                dislikedVideos.add(id)
                likedVideos.remove(id)
            }
            refreshActionStates()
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
            startActivity(Intent.createChooser(sendIntent, "Share Video"))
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
                    val idx = currentList.indexOfFirst { it.id == chosen.id }.coerceAtLeast(0)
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
    }

    private fun closeSearchBarAndReloadIfNeeded() {
        hideKeyboard()
        val hadText = etSearch.text.isNotEmpty()
        etSearch.setText("")
        searchTopBar.visibility = View.GONE
        homeTopBar.visibility = View.VISIBLE
        if (hadText) {
            loadCurrentTab()
        }
    }

    private fun isAnyVideoPlaying(): Boolean {
        return if (isPlayingOnlineWeb) isWebVideoPlaying else (mediaController?.isPlaying == true)
    }

    private fun togglePlayPause() {
        if (isPlayingOnlineWeb) {
            if (isWebVideoPlaying) {
                ytPlayer.pause()
                isWebVideoPlaying = false
                syncPlayPauseIcons(false)
            } else {
                ytPlayer.play()
                isWebVideoPlaying = true
                syncPlayPauseIcons(true)
            }
        } else {
            val c = mediaController ?: return
            if (c.isPlaying) c.pause() else c.play()
        }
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
            watchSeekBar.max = durMs.toInt()
            watchSeekBar.progress = posMs.toInt()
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
        if (autoHide && isAnyVideoPlaying()) {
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
        ytPlayer.stopAndBlank()
        isPlayingOnlineWeb = false
        isWebVideoPlaying = false
        stopOnlineBackgroundNotification()
        mediaController?.stop()
        mediaController?.clearMediaItems()
    }

    private fun attachActivePlayerSurface() {
        if (isPlayingOnlineWeb) {
            watchPlayerView.visibility = View.GONE
            pipPlayerView.visibility = View.GONE
            watchPlayerView.player = null
            pipPlayerView.player = null

            if (isWatchExpanded) {
                pipWebHolder.visibility = View.GONE
                youtubeWebContainer.visibility = View.VISIBLE
                ytPlayer.attachTo(youtubeWebContainer)
            } else if (isFloatingPipVisible) {
                youtubeWebContainer.visibility = View.GONE
                pipWebHolder.visibility = View.VISIBLE
                ytPlayer.attachTo(pipWebHolder)
            }
        } else {
            youtubeWebContainer.visibility = View.GONE
            pipWebHolder.visibility = View.GONE
            val c = mediaController ?: return
            if (isWatchExpanded) {
                pipPlayerView.visibility = View.GONE
                pipPlayerView.player = null
                watchPlayerView.visibility = View.VISIBLE
                watchPlayerView.player = c
            } else if (isFloatingPipVisible) {
                watchPlayerView.visibility = View.GONE
                watchPlayerView.player = null
                pipPlayerView.visibility = View.VISIBLE
                pipPlayerView.player = c
            }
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
            if (currentTab == R.id.nav_online) {
                selectFilterChip("All")
            }
        }

        btnNotifications.setOnClickListener {
            showWatchHistoryDialog()
        }

        btnSearchOpen.setOnClickListener {
            openSearchBar()
        }

        btnBack.setOnClickListener {
            closeSearchBarAndReloadIfNeeded()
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
        val q = etSearch.text.toString().trim()
        if (currentTab == R.id.nav_online) {
            if (q.isEmpty()) {
                loadCurrentTab()
                return
            }
            val vidId = OnlineApiClient.extractVideoId(q)
            if (vidId != null) {
                val directItem = PlayItem(vidId, "Loading...", "YouTube Link", "", 0L, "", "", null, null, true, false)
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
        mediaController?.pause()
        mediaController?.clearMediaItems()

        isPlayingOnlineWeb = true
        isWebVideoPlaying = true
        onlineDurationMs = item.durationSec * 1000L
        currentPlayingItem = item
        recordHistory(item)

        populateWatchUi(item)
        isAudioMode = audioOnly
        openFullWatchScreen()

        ytPlayer.loadVideo(item.id)
        startOnlineBackgroundNotification(item.title, item.subtitle)
    }

    private fun playPreviousRelatedOnline() {
        val currentId = currentPlayingItem?.id ?: return
        val idx = currentList.indexOfFirst { it.id == currentId }
        val prevItem = when {
            idx > 0 -> currentList[idx - 1]
            currentList.isNotEmpty() -> currentList.last()
            else -> null
        } ?: return
        if (prevItem.isOnline) {
            playOnlineItem(prevItem, isAudioMode)
        }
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

    private fun playOfflineQueue(items: List<PlayItem>, startIndex: Int, audioOnly: Boolean) {
        if (items.isEmpty() || startIndex !in items.indices) return
        val controller = mediaController
        if (controller == null) {
            Toast.makeText(this, "Player tayar thay che, fari tap karo", Toast.LENGTH_SHORT).show()
            return
        }

        ytPlayer.stopAndBlank()
        stopOnlineBackgroundNotification()
        isPlayingOnlineWeb = false
        isWebVideoPlaying = false

        val mediaItems = items.mapNotNull { it.localUri?.let { uri -> buildMediaItem(uri, it.title, it.subtitle, null) } }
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
        if (watchHistory.size > 30) {
            watchHistory.removeAt(watchHistory.lastIndex)
        }
    }

    private fun populateWatchUi(item: PlayItem) {
        tvWatchTitle.text = item.title
        tvWatchChannel.text = item.subtitle
        tvWatchAvatar.text = item.subtitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        val meta = listOf(item.viewsText, item.uploadedText).filter { it.isNotBlank() }.joinToString("  •  ")
        tvWatchMeta.text = if (meta.isNotEmpty()) "$meta  •  ...more" else "Ad-Free PlayTube  •  ...more"

        isDescriptionExpanded = false
        tvWatchDescription.visibility = View.GONE
        tvWatchDescription.text = "${item.title}\nChannel: ${item.subtitle}\n${if (meta.isNotEmpty()) meta else "Ad-Free Streaming"}"

        watchSeekBar.progress = 0
        tvTimeIndicator.text = "0:00 / ${item.durationText.ifBlank { "0:00" }}"

        refreshActionStates()
        relatedAdapter.submitList(currentList.filter { it.id != item.id })
    }

    private fun toggleAudioVideoMode() {
        isAudioMode = !isAudioMode
        applyAudioModeUi()
    }

    private fun applyAudioModeUi() {
        audioCoverOverlay.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        ivPipAudioBg.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        btnTopAudioSwitch.text = if (isAudioMode) "Video" else "Audio"
        tvAudioModePillText.text = if (isAudioMode) "Video Mode" else "Audio Mode"
    }

    private fun startOnlineBackgroundNotification(title: String, sub: String) {
        try {
            val intent = Intent(this, PlaybackService::class.java).apply {
                action = PlaybackService.ACTION_ONLINE_NOTIFY
                putExtra(PlaybackService.EXTRA_TITLE, title)
                putExtra(PlaybackService.EXTRA_SUBTITLE, sub)
            }
            ContextCompat.startForegroundService(this, intent)
        } catch (_: Exception) {
        }
    }

    private fun stopOnlineBackgroundNotification() {
        try {
            val intent = Intent(this, PlaybackService::class.java).apply {
                action = PlaybackService.ACTION_ONLINE_STOP
            }
            startService(intent)
        } catch (_: Exception) {
        }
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
}
