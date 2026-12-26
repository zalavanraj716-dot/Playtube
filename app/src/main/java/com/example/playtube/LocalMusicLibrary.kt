package com.example.playtube

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors

data class LocalSong(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: Uri,
    val albumArtUri: Uri?,
    val dateAdded: Long
)

object LocalArtLoader {
    private val cache = object : LruCache<Long, Bitmap>(28) {}
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(ctx: Context, song: LocalSong, target: ImageView, onBitmap: ((Bitmap?) -> Unit)? = null) {
        target.tag = song.id
        cache.get(song.id)?.let { bmp ->
            target.scaleType = ImageView.ScaleType.CENTER_CROP
            target.setImageBitmap(bmp)
            onBitmap?.invoke(bmp)
            return
        }
        val p = AppTheme.of(ctx)
        target.scaleType = ImageView.ScaleType.CENTER
        target.setImageDrawable(UiIcons.musicNote(AppTheme.dp(ctx, 22), p.textSecondary))

        executor.execute {
            val bmp = decodeArt(ctx.applicationContext, song)
            if (bmp != null) cache.put(song.id, bmp)
            mainHandler.post {
                if (target.tag == song.id) {
                    if (bmp != null) {
                        target.scaleType = ImageView.ScaleType.CENTER_CROP
                        target.setImageBitmap(bmp)
                    } else {
                        target.scaleType = ImageView.ScaleType.CENTER
                        target.setImageDrawable(UiIcons.musicNote(AppTheme.dp(ctx, 22), p.textSecondary))
                    }
                }
                onBitmap?.invoke(bmp)
            }
        }
    }

    fun decodeArt(ctx: Context, song: LocalSong): Bitmap? {
        cache.get(song.id)?.let { return it }
        // 1. Embedded cover art via MediaMetadataRetriever
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, song.contentUri)
            val pic = mmr.embeddedPicture
            if (pic != null && pic.isNotEmpty()) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                val bmp = BitmapFactory.decodeByteArray(pic, 0, pic.size, opts)
                if (bmp != null) {
                    cache.put(song.id, bmp)
                    return bmp
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
        }
        // 2. MediaStore album art fallback
        song.albumArtUri?.let { artUri ->
            try {
                ctx.contentResolver.openInputStream(artUri)?.use { inp ->
                    val bmp = BitmapFactory.decodeStream(inp)
                    if (bmp != null) {
                        cache.put(song.id, bmp)
                        return bmp
                    }
                }
            } catch (_: Throwable) {}
        }
        return null
    }
}

object LocalMusicStore {
    private const val PREF = "playtube_local_music_prefs"
    private const val KEY_ORDER = "song_order_csv_v1"
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun saveOrder(ctx: Context, songs: List<LocalSong>) {
        val csv = songs.joinToString(",") { it.id.toString() }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_ORDER, csv).apply()
    }

    private fun loadOrder(ctx: Context): List<Long> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_ORDER, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toLongOrNull() }
    }

    fun loadSongsAsync(ctx: Context, onLoaded: (List<LocalSong>) -> Unit) {
        val appCtx = ctx.applicationContext
        executor.execute {
            val rawSongs = mutableListOf<LocalSong>()
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_ADDED
            )
            val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 15000)"
            try {
                appCtx.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                )?.use { cur ->
                    val cId = cur.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val cTitle = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val cArtist = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val cAlbum = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val cAlbumId = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val cDur = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val cDate = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                    while (cur.moveToNext()) {
                        val id = cur.getLong(cId)
                        val dur = cur.getLong(cDur)
                        if (dur < 5000L) continue
                        val title = cur.getString(cTitle)?.trim().orEmpty().ifBlank { "Audio Track" }
                        val rawArtist = cur.getString(cArtist)?.trim().orEmpty()
                        val artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Local Music" else rawArtist
                        val album = cur.getString(cAlbum)?.trim().orEmpty()
                        val albumId = cur.getLong(cAlbumId)
                        val dateAdded = cur.getLong(cDate)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val artUri = if (albumId > 0L) {
                            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
                        } else null
                        rawSongs.add(LocalSong(id, title, artist, album, dur, contentUri, artUri, dateAdded))
                    }
                }
            } catch (_: Throwable) {}

            // Apply custom user up/down order (newly downloaded songs always appear right at the top!)
            val savedOrder = loadOrder(appCtx)
            val ordered = if (savedOrder.isEmpty()) {
                rawSongs
            } else {
                val byId = rawSongs.associateBy { it.id }
                val savedSet = savedOrder.toHashSet()
                val newSongs = rawSongs.filter { it.id !in savedSet }.sortedByDescending { it.dateAdded }
                val existingOrdered = savedOrder.mapNotNull { byId[it] }
                newSongs + existingOrdered
            }

            mainHandler.post { onLoaded(ordered) }
        }
    }
}

object LocalAudioPlayer {
    private var player: MediaPlayer? = null
    private var activeSong: LocalSong? = null
    private var looping: Boolean = false
    private val mainHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((song: LocalSong, playing: Boolean, posMs: Long, durMs: Long) -> Unit)? = null
    var onCompleted: (() -> Unit)? = null

    private val ticker = object : Runnable {
        override fun run() {
            val mp = player ?: return
            val song = activeSong ?: return
            try {
                val playing = mp.isPlaying
                val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                val dur = mp.duration.toLong().coerceAtLeast(song.durationMs)
                onStateChanged?.invoke(song, playing, pos, dur)
                if (playing) mainHandler.postDelayed(this, 420L)
            } catch (_: Throwable) {}
        }
    }

    fun currentSong(): LocalSong? = activeSong

    fun isPlaying(): Boolean = try { player?.isPlaying == true } catch (_: Throwable) { false }

    fun positionMs(): Long = try { player?.currentPosition?.toLong()?.coerceAtLeast(0L) ?: 0L } catch (_: Throwable) { 0L }

    fun durationMs(): Long = try {
        val d = player?.duration?.toLong() ?: 0L
        if (d > 0L) d else (activeSong?.durationMs ?: 0L)
    } catch (_: Throwable) { activeSong?.durationMs ?: 0L }

    fun setLooping(loop: Boolean) {
        looping = loop
        try { player?.isLooping = loop } catch (_: Throwable) {}
    }

    fun play(ctx: Context, song: LocalSong) {
        releaseInternal()
        activeSong = song
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(ctx.applicationContext, song.contentUri)
            mp.isLooping = looping
            mp.setOnPreparedListener { p ->
                try {
                    p.start()
                    emitNow()
                    mainHandler.removeCallbacks(ticker)
                    mainHandler.postDelayed(ticker, 300L)
                } catch (_: Throwable) {}
            }
            mp.setOnCompletionListener {
                if (!looping) {
                    emitNow()
                    onCompleted?.invoke()
                }
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            releaseInternal()
        }
    }

    fun pause() {
        try {
            player?.let { if (it.isPlaying) it.pause() }
        } catch (_: Throwable) {}
        mainHandler.removeCallbacks(ticker)
        emitNow()
    }

    fun resume() {
        try {
            player?.let { if (!it.isPlaying) it.start() }
        } catch (_: Throwable) {}
        emitNow()
        mainHandler.removeCallbacks(ticker)
        mainHandler.postDelayed(ticker, 300L)
    }

    fun seekTo(ms: Long) {
        try {
            val dur = durationMs()
            val target = if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
            player?.seekTo(target.toInt())
        } catch (_: Throwable) {}
        emitNow()
    }

    fun stop() {
        releaseInternal()
        activeSong = null
    }

    private fun releaseInternal() {
        mainHandler.removeCallbacks(ticker)
        try { player?.stop() } catch (_: Throwable) {}
        try { player?.reset() } catch (_: Throwable) {}
        try { player?.release() } catch (_: Throwable) {}
        player = null
    }

    private fun emitNow() {
        val song = activeSong ?: return
        onStateChanged?.invoke(song, isPlaying(), positionMs(), durationMs())
    }
}

class LocalMusicAdapter(
    private val onSongClick: (LocalSong) -> Unit,
    private val onMoveItem: (fromPos: Int, toPos: Int) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
) : RecyclerView.Adapter<LocalMusicAdapter.SongVH>() {

    private val items = mutableListOf<LocalSong>()
    private var playingSongId: Long = -1L
    private var isDark: Boolean = true
    private var reorderEnabled: Boolean = true

    fun submit(list: List<LocalSong>, allowReorder: Boolean) {
        reorderEnabled = allowReorder
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun setPlayingId(id: Long) {
        if (playingSongId == id) return
        playingSongId = id
        notifyDataSetChanged()
    }

    fun setDark(dark: Boolean) {
        if (isDark != dark) {
            isDark = dark
            notifyDataSetChanged()
        }
    }

    fun swapItems(from: Int, to: Int): Boolean {
        if (!reorderEnabled || from !in items.indices || to !in items.indices || from == to) return false
        Collections.swap(items, from, to)
        notifyItemMoved(from, to)
        onMoveItem(from, to)
        return true
    }

    fun currentItems(): List<LocalSong> = items.toList()

    override fun getItemCount(): Int = items.size

    private fun formatDur(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val m = sec / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%d:%02d", m, s)
    }

    class SongVH(
        val card: LinearLayout,
        val artBox: FrameLayout,
        val artImg: ImageView,
        val titleTv: TextView,
        val subTv: TextView,
        val btnUp: ImageView,
        val btnDown: ImageView,
        val dragHandle: ImageView
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongVH {
        val ctx = parent.context
        fun dp(v: Int) = AppTheme.dp(ctx, v)

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(6), dp(8))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(4), dp(10), dp(4))
            }
            AppTheme.attachBounce(this)
        }
        val artBox = FrameLayout(ctx).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(12).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) }
        }
        val artImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artBox.addView(artImg)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
        }
        val titleTv = TextView(ctx).apply {
            textSize = 13.5f; setTypeface(null, Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = TextView(ctx).apply {
            textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
        }
        infoCol.addView(titleTv); infoCol.addView(subTv)

        val btnUp = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(34))
            AppTheme.attachBounce(this)
        }
        val btnDown = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(34))
            AppTheme.attachBounce(this)
        }
        val dragHandle = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(38))
        }

        card.addView(artBox); card.addView(infoCol); card.addView(btnUp); card.addView(btnDown); card.addView(dragHandle)
        return SongVH(card, artBox, artImg, titleTv, subTv, btnUp, btnDown, dragHandle)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(holder: SongVH, position: Int) {
        val song = items[position]
        val ctx = holder.card.context
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val isActive = (song.id == playingSongId)

        holder.card.background = if (isActive) {
            PremiumGlass.rect(
                if (p.isDark) Color.parseColor("#386366F1") else Color.parseColor("#266366F1"),
                p.cardBot,
                Color.parseColor("#AA6366F1"),
                dp(16).toFloat(),
                dp(1),
                p.isDark
            )
        } else {
            PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(16).toFloat(), dp(1), p.isDark)
        }

        holder.artBox.setBackgroundColor(if (p.isDark) Color.parseColor("#1D2030") else Color.parseColor("#E3E9F5"))
        LocalArtLoader.load(ctx, song, holder.artImg)

        holder.titleTv.text = song.title
        holder.titleTv.setTextColor(if (isActive) Color.parseColor("#FF4D6D") else p.textPrimary)
        holder.subTv.text = "${song.artist}  •  ${formatDur(song.durationMs)}"
        holder.subTv.setTextColor(p.textSecondary)

        val showReorder = reorderEnabled && items.size > 1
        holder.btnUp.visibility = if (showReorder) View.VISIBLE else View.GONE
        holder.btnDown.visibility = if (showReorder) View.VISIBLE else View.GONE
        holder.dragHandle.visibility = if (showReorder) View.VISIBLE else View.GONE

        holder.btnUp.setImageDrawable(UiIcons.arrowUp(dp(14), if (position == 0) p.textMuted else p.textSecondary))
        holder.btnDown.setImageDrawable(UiIcons.arrowDown(dp(14), if (position == items.lastIndex) p.textMuted else p.textSecondary))
        holder.dragHandle.setImageDrawable(UiIcons.dragHandle(dp(16), p.textSecondary))

        holder.card.setOnClickListener { onSongClick(song) }
        holder.btnUp.setOnClickListener {
            val idx = holder.bindingAdapterPosition
            if (idx > 0) swapItems(idx, idx - 1)
        }
        holder.btnDown.setOnClickListener {
            val idx = holder.bindingAdapterPosition
            if (idx in 0 until items.lastIndex) swapItems(idx, idx + 1)
        }
        holder.dragHandle.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                onStartDrag(holder)
                true
            } else false
        }
    }
}

class LocalMusicPanelView(
    ctx: Context,
    private val onSongSelected: (song: LocalSong, orderedList: List<LocalSong>) -> Unit,
    private val onShuffleAll: (orderedList: List<LocalSong>) -> Unit,
    private val onOrderChanged: (orderedList: List<LocalSong>) -> Unit,
    private val onRequestPermission: () -> Unit
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)

    private val headerBar: LinearLayout
    private val titleTv: TextView
    private val countTv: TextView
    private val btnShuffleAll: ImageView
    private val btnRefresh: ImageView
    private val filterInput: EditText
    private val recycler: RecyclerView
    private val emptyBox: LinearLayout
    private val emptyMsgTv: TextView
    private val btnGrantPerm: IconPillButton
    private val adapter: LocalMusicAdapter
    private val touchHelper: ItemTouchHelper

    private val masterSongs = mutableListOf<LocalSong>()
    private var filterText = ""

    init {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Top Bar
        headerBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
                setMargins(dp(10), dp(6), dp(10), dp(6))
            }
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleTv = TextView(ctx).apply {
            text = "Downloaded Music"; textSize = 17f; setTypeface(null, Typeface.BOLD)
        }
        countTv = TextView(ctx).apply {
            text = "0 songs • Drag or tap arrows to reorder"; textSize = 11f
        }
        titleCol.addView(titleTv); titleCol.addView(countTv)

        btnShuffleAll = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { if (masterSongs.isNotEmpty()) onShuffleAll(masterSongs.toList()) }
        }
        btnRefresh = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this)
            setOnClickListener { reloadSongs() }
        }
        headerBar.addView(titleCol); headerBar.addView(btnShuffleAll); headerBar.addView(btnRefresh)
        col.addView(headerBar)

        // Quick Filter Input
        filterInput = EditText(ctx).apply {
            hint = "Search downloaded songs..."
            textSize = 13.5f; isSingleLine = true
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                setMargins(dp(12), 0, dp(12), dp(6))
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    filterText = s?.toString()?.trim().orEmpty()
                    applyFilter()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        col.addView(filterInput)

        val contentBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        lateinit var helperRef: ItemTouchHelper
        adapter = LocalMusicAdapter(
            onSongClick = { song -> onSongSelected(song, masterSongs.toList()) },
            onMoveItem = { from, to ->
                if (filterText.isBlank() && from in masterSongs.indices && to in masterSongs.indices) {
                    Collections.swap(masterSongs, from, to)
                    LocalMusicStore.saveOrder(context, masterSongs)
                    onOrderChanged(masterSongs.toList())
                }
            },
            onStartDrag = { vh -> helperRef.startDrag(vh) }
        )

        helperRef = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled(): Boolean = filterText.isBlank()
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                return adapter.swapItems(vh.bindingAdapterPosition, target.bindingAdapterPosition)
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
        })
        touchHelper = helperRef

        recycler = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = this@LocalMusicPanelView.adapter
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(132))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        touchHelper.attachToRecyclerView(recycler)

        // Empty / Permission State
        emptyBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(80))
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        emptyMsgTv = TextView(ctx).apply {
            text = "No downloaded songs found."
            textSize = 14f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) }
        }
        btnGrantPerm = IconPillButton(ctx, "Allow Music Access") { onRequestPermission() }.apply {
            visibility = View.GONE
        }
        emptyBox.addView(emptyMsgTv); emptyBox.addView(btnGrantPerm)

        contentBox.addView(recycler); contentBox.addView(emptyBox)
        col.addView(contentBox)
        addView(col)
        applyTheme()
    }

    fun getSongs(): List<LocalSong> = masterSongs.toList()

    fun setPlayingSongId(id: Long) {
        adapter.setPlayingId(id)
    }

    fun showPermissionNeeded() {
        recycler.visibility = View.GONE
        emptyBox.visibility = View.VISIBLE
        emptyMsgTv.text = "Allow audio permission to see and play your phone's downloaded songs."
        btnGrantPerm.visibility = View.VISIBLE
        countTv.text = "Permission required"
    }

    fun reloadSongs() {
        btnGrantPerm.visibility = View.GONE
        LocalMusicStore.loadSongsAsync(context) { list ->
            masterSongs.clear()
            masterSongs.addAll(list)
            countTv.text = "${list.size} songs • Drag or tap arrows to reorder"
            applyFilter()
            onOrderChanged(masterSongs.toList())
        }
    }

    private fun applyFilter() {
        val q = filterText.lowercase(Locale.US)
        val filtered = if (q.isBlank()) masterSongs.toList()
        else masterSongs.filter { it.title.lowercase(Locale.US).contains(q) || it.artist.lowercase(Locale.US).contains(q) }

        adapter.submit(filtered, allowReorder = q.isBlank())
        if (filtered.isEmpty()) {
            recycler.visibility = View.GONE
            emptyBox.visibility = View.VISIBLE
            btnGrantPerm.visibility = View.GONE
            emptyMsgTv.text = if (masterSongs.isEmpty()) {
                "No downloaded songs found yet.\nDownload any song from a video and it will appear here!"
            } else {
                "No songs matching \"$filterText\""
            }
        } else {
            emptyBox.visibility = View.GONE
            recycler.visibility = View.VISIBLE
        }
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        setBackgroundColor(p.bg)
        headerBar.background = PremiumGlass.rect(p.barTop, p.barBot, p.barStroke, dp(22).toFloat(), dp(1), p.isDark)
        titleTv.setTextColor(p.textPrimary)
        countTv.setTextColor(p.textSecondary)
        btnShuffleAll.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnShuffleAll.setImageDrawable(UiIcons.shuffle(dp(18), p.textPrimary))
        btnRefresh.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnRefresh.setImageDrawable(ExtraIcons.refresh(dp(18), p.textPrimary))
        filterInput.setTextColor(p.textPrimary)
        filterInput.setHintTextColor(p.textMuted)
        filterInput.background = PremiumGlass.rect(p.inputBg, p.inputBg, p.chipStroke, dp(16).toFloat(), dp(1), p.isDark)
        emptyMsgTv.setTextColor(p.textSecondary)
        btnGrantPerm.update(
            UiIcons.musicNote(dp(15), p.chipSelText),
            "Allow Music Access",
            p.chipSelText,
            GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(p.chipSelBg) }
        )
        adapter.setDark(p.isDark)
    }
}
