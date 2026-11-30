package com.example.playtube

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
import com.google.android.material.button.MaterialButton
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var btnBack: ImageButton
    private lateinit var etSearch: EditText
    private lateinit var btnClear: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var chipBar: HorizontalScrollView
    private lateinit var chipViews: List<TextView>

    private lateinit var playerContainer: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var audioCoverOverlay: LinearLayout
    private lateinit var tvNowTitle: TextView
    private lateinit var tvNowSub: TextView
    private lateinit var btnModeToggle: MaterialButton
    private lateinit var btnMinimize: MaterialButton
    private lateinit var progressBar: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var miniPlayer: LinearLayout
    private lateinit var miniTextArea: LinearLayout
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniSub: TextView
    private lateinit var btnMiniPlayPause: ImageButton
    private lateinit var btnMiniNext: ImageButton
    private lateinit var bottomNav: BottomNavigationView

    private lateinit var adapter: MediaAdapter
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var currentTab = R.id.nav_online
    private var selectedFilter = "All"
    private var rawOnlineItems: List<PlayItem> = emptyList()
    private var currentList: List<PlayItem> = emptyList()
    private var cachedVideos: List<PlayItem> = emptyList()
    private var cachedSongs: List<PlayItem> = emptyList()
    private var currentOnlineStream: ResolvedStream? = null
    private var isAudioMode = false
    private var isMinimized = false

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
            btnMiniPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val meta = mediaItem?.mediaMetadata ?: return
            val title = meta.title?.toString() ?: "Playing"
            val sub = meta.artist?.toString() ?: ""
            tvNowTitle.text = title
            tvNowSub.text = sub
            tvMiniTitle.text = title
            tvMiniSub.text = sub
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(
                this@MainActivity,
                "Playback error: ${error.errorCodeName}. Bijo video try karo.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecycler()
        setupListeners()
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
            playerView.player = controller
            controller.addListener(playerListener)
            syncPlayerBarState(controller)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        super.onStop()
        mediaController?.removeListener(playerListener)
        playerView.player = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }

    private fun bindViews() {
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

        playerContainer = findViewById(R.id.playerContainer)
        playerView = findViewById(R.id.playerView)
        audioCoverOverlay = findViewById(R.id.audioCoverOverlay)
        tvNowTitle = findViewById(R.id.tvNowTitle)
        tvNowSub = findViewById(R.id.tvNowSub)
        btnModeToggle = findViewById(R.id.btnModeToggle)
        btnMinimize = findViewById(R.id.btnMinimize)
        progressBar = findViewById(R.id.progressBar)
        tvEmpty = findViewById(R.id.tvEmpty)
        recyclerView = findViewById(R.id.recyclerView)
        miniPlayer = findViewById(R.id.miniPlayer)
        miniTextArea = findViewById(R.id.miniTextArea)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniSub = findViewById(R.id.tvMiniSub)
        btnMiniPlayPause = findViewById(R.id.btnMiniPlayPause)
        btnMiniNext = findViewById(R.id.btnMiniNext)
        bottomNav = findViewById(R.id.bottomNav)
    }

    private fun setupRecycler() {
        adapter = MediaAdapter(this) { item, index, audioOnly ->
            if (item.isOnline) {
                playOnlineItem(item, audioOnly)
            } else {
                playOfflineQueue(currentList, index, audioOnly)
            }
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
    }

    private fun setupListeners() {
        btnBack.setOnClickListener {
            if (etSearch.text.isNotEmpty()) {
                etSearch.setText("")
                hideKeyboard()
                loadCurrentTab()
            } else if (playerContainer.visibility == View.VISIBLE) {
                isMinimized = true
                playerContainer.visibility = View.GONE
                miniPlayer.visibility = View.VISIBLE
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
            chip.setOnClickListener {
                selectFilterChip(chip.text.toString())
            }
        }

        btnModeToggle.setOnClickListener { toggleAudioVideoMode() }

        btnMinimize.setOnClickListener {
            isMinimized = true
            playerContainer.visibility = View.GONE
            miniPlayer.visibility = View.VISIBLE
        }

        miniTextArea.setOnClickListener {
            isMinimized = false
            miniPlayer.visibility = View.GONE
            playerContainer.visibility = View.VISIBLE
        }

        btnMiniPlayPause.setOnClickListener {
            val c = mediaController ?: return@setOnClickListener
            if (c.isPlaying) c.pause() else c.play()
        }

        btnMiniNext.setOnClickListener {
            val c = mediaController ?: return@setOnClickListener
            if (c.hasNextMediaItem()) c.seekToNextMediaItem()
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
                if (stream == null) {
                    Toast.makeText(this, "Stream load na thayu. Bijo video try karo.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                currentOnlineStream = stream
                isAudioMode = audioOnly
                val playUrl = if (audioOnly) (stream.audioUrl ?: stream.videoUrl) else (stream.videoUrl ?: stream.audioUrl)
                if (playUrl == null) return@runOnUiThread

                val mediaItem = buildMediaItem(playUrl, stream.title, stream.author, stream.thumbnailUrl)
                startPlayback(listOf(mediaItem), 0, stream.title, stream.author, audioOnly)
            }
        }
    }

    private fun playDirectUrl(url: String) {
        currentOnlineStream = null
        val isAudio = url.endsWith(".mp3", true) || url.endsWith(".m4a", true)
        val mediaItem = buildMediaItem(url, "Direct Stream", url, null)
        startPlayback(listOf(mediaItem), 0, "Direct Stream", url, isAudio)
    }

    private fun playOfflineQueue(items: List<PlayItem>, startIndex: Int, audioOnly: Boolean) {
        if (items.isEmpty() || startIndex !in items.indices) return
        currentOnlineStream = null
        val mediaItems = items.mapNotNull { it.localUri?.let { uri -> buildMediaItem(uri, it.title, it.subtitle, null) } }
        if (mediaItems.isEmpty()) return
        val selected = items[startIndex]
        startPlayback(mediaItems, startIndex, selected.title, selected.subtitle, audioOnly)
    }

    private fun startPlayback(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        title: String,
        subtitle: String,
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

        tvNowTitle.text = title
        tvNowSub.text = subtitle
        tvMiniTitle.text = title
        tvMiniSub.text = subtitle
        btnMiniPlayPause.setImageResource(R.drawable.ic_pause)

        isAudioMode = audioOnly
        applyAudioModeUi()

        isMinimized = false
        miniPlayer.visibility = View.GONE
        playerContainer.visibility = View.VISIBLE
    }

    private fun toggleAudioVideoMode() {
        isAudioMode = !isAudioMode
        applyAudioModeUi()

        val stream = currentOnlineStream
        val controller = mediaController
        if (stream != null && controller != null) {
            val pos = controller.currentPosition
            val wasPlaying = controller.isPlaying
            val url = if (isAudioMode) (stream.audioUrl ?: stream.videoUrl) else (stream.videoUrl ?: stream.audioUrl)
            if (url != null) {
                val mediaItem = buildMediaItem(url, stream.title, stream.author, stream.thumbnailUrl)
                controller.setMediaItem(mediaItem, pos)
                controller.prepare()
                controller.playWhenReady = wasPlaying
            }
        }
    }

    private fun applyAudioModeUi() {
        audioCoverOverlay.visibility = if (isAudioMode) View.VISIBLE else View.GONE
        btnModeToggle.text = if (isAudioMode) "Video Mode" else "Audio Mode"
    }

    private fun syncPlayerBarState(controller: MediaController) {
        if (controller.mediaItemCount > 0) {
            val meta = controller.currentMediaItem?.mediaMetadata
            tvNowTitle.text = meta?.title?.toString() ?: "Playing"
            tvNowSub.text = meta?.artist?.toString() ?: ""
            tvMiniTitle.text = tvNowTitle.text
            tvMiniSub.text = tvNowSub.text
            btnMiniPlayPause.setImageResource(if (controller.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            if (isMinimized) {
                playerContainer.visibility = View.GONE
                miniPlayer.visibility = View.VISIBLE
            } else {
                miniPlayer.visibility = View.GONE
                playerContainer.visibility = View.VISIBLE
            }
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
            .setTitle("Online Server URL (Optional)")
            .setMessage("Piped ya Invidious server URL lakho (khali rakho to automatic InnerTube + servers vapershe):")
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
