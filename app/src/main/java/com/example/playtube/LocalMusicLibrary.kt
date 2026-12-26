package com.example.playtube

import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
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
    val dateAdded: Long,
    val folderPath: String,
    val displayName: String
)

data class FolderInfo(
    val path: String,
    val count: Int,
    val isCallRecording: Boolean
)

object LocalArtLoader {
    private val cache = object : LruCache<Long, Bitmap>(28) {}
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun artKey(name: String): String =
        name.lowercase(Locale.US)
            .replace(Regex("_audio\\.(m4a|webm|mp3|opus)$"), "")
            .replace(Regex("\\.(m4a|webm|mp3|opus|wav|aac)$"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
            .trim('_')
            .take(48)

    fun saveDownloadedArt(ctx: Context, title: String, bmp: Bitmap) {
        try {
            val dir = File(ctx.filesDir, "song_art").apply { mkdirs() }
            val key = artKey(title)
            if (key.isBlank()) return
            val f = File(dir, "$key.jpg")
            FileOutputStream(f).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        } catch (_: Throwable) {}
    }

    private fun findSavedArt(ctx: Context, song: LocalSong): Bitmap? {
        return try {
            val dir = File(ctx.filesDir, "song_art")
            if (!dir.exists()) return null
            val keys = listOf(artKey(song.title), artKey(song.displayName)).filter { it.isNotBlank() }.distinct()
            for (k in keys) {
                val f = File(dir, "$k.jpg")
                if (f.exists() && f.length() > 200L) {
                    val bmp = BitmapFactory.decodeFile(f.absolutePath)
                    if (bmp != null) return bmp
                }
            }
            null
        } catch (_: Throwable) { null }
    }

    // Auto-crops black letterbox top/bottom bars from 4:3 thumbnails (like YouTube hqdefault)
    fun cropLetterboxBars(src: Bitmap): Bitmap {
        return try {
            val w = src.width
            val h = src.height
            if (w < 100 || h < 100) return src
            fun rowIsBlack(y: Int): Boolean {
                var sum = 0
                val samples = 12
                for (i in 1..samples) {
                    val x = (w * i) / (samples + 1)
                    val px = src.getPixel(x, y)
                    sum += ((Color.red(px) + Color.green(px) + Color.blue(px)) / 3)
                }
                return (sum / samples) < 16
            }
            var top = 0
            val maxCut = (h * 0.22f).toInt()
            while (top < maxCut && rowIsBlack(top)) top++
            var bot = h - 1
            while ((h - 1 - bot) < maxCut && rowIsBlack(bot)) bot--
            val newH = bot - top + 1
            if (top >= 4 && newH >= (h * 0.55f).toInt()) {
                Bitmap.createBitmap(src, 0, top, w, newH)
            } else src
        } catch (_: Throwable) { src }
    }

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

    private fun decodeDownsampled(bytes: ByteArray, maxDim: Int = 512): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while ((bounds.outWidth / sample) > maxDim * 2 || (bounds.outHeight / sample) > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) { null }
    }

    fun decodeArt(ctx: Context, song: LocalSong): Bitmap? {
        cache.get(song.id)?.let { return it }

        // 1. Saved PlayTube YouTube poster art
        findSavedArt(ctx, song)?.let { saved ->
            cache.put(song.id, saved)
            return saved
        }

        // 2. Embedded cover art via MediaMetadataRetriever (exact per-file art, downsampled for zero lag!)
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, song.contentUri)
            val pic = mmr.embeddedPicture
            if (pic != null && pic.isNotEmpty()) {
                val raw = decodeDownsampled(pic, 512)
                if (raw != null) {
                    val clean = cropLetterboxBars(raw)
                    cache.put(song.id, clean)
                    return clean
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
        }

        // 3. Android Q+ exact per-file loadThumbnail (NEVER mixes up album art across different songs in same folder!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val thumb = ctx.contentResolver.loadThumbnail(song.contentUri, Size(512, 512), null)
                val clean = cropLetterboxBars(thumb)
                cache.put(song.id, clean)
                return clean
            } catch (_: Throwable) {}
        } else {
            song.albumArtUri?.let { artUri ->
                try {
                    ctx.contentResolver.openInputStream(artUri)?.use { inp ->
                        val raw = BitmapFactory.decodeStream(inp)
                        if (raw != null) {
                            val clean = cropLetterboxBars(raw)
                            cache.put(song.id, clean)
                            return clean
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        return null
    }
}

object LocalMusicStore {
    private const val PREF = "playtube_local_music_prefs"
    private const val KEY_ORDER = "song_order_csv_v1"
    private const val KEY_FOLDERS = "selected_folders_json_v1"
    private const val KEY_FOLDERS_SET = "selected_folders_configured_v1"
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val callRecKeywords = listOf(
        "call", "record", "recording", "callrec", "voice", "sound_recorder",
        "audiorecorder", "voice_note", "voicenote", "whatsapp voice", "whatsapp audio",
        "acr", "cubeacr", "call_rec", "phone_record", "miui/sound", "recordings"
    )

    fun isCallRecordingPath(folderPath: String, displayName: String = ""): Boolean {
        val fp = folderPath.lowercase(Locale.US)
        val dn = displayName.lowercase(Locale.US)
        if (fp.contains("playtube")) return false
        if (callRecKeywords.any { fp.contains(it) }) return true
        if (dn.startsWith("call recording") || dn.startsWith("call_rec") || dn.startsWith("voice ")) return true
        return false
    }

    fun hasCustomFolders(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_FOLDERS_SET, false)

    fun getSelectedFolders(ctx: Context): Set<String> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_FOLDERS, "[]") ?: "[]"
        val out = HashSet<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) out.add(s)
            }
        } catch (_: Exception) {}
        return out
    }

    fun saveSelectedFolders(ctx: Context, folders: Set<String>) {
        val arr = JSONArray()
        folders.forEach { arr.put(it) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_FOLDERS, arr.toString())
            .putBoolean(KEY_FOLDERS_SET, true)
            .apply()
    }

    fun saveOrder(ctx: Context, songs: List<LocalSong>) {
        val csv = songs.joinToString(",") { it.id.toString() }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_ORDER, csv).apply()
    }

    private fun loadOrder(ctx: Context): List<Long> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_ORDER, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toLongOrNull() }
    }

    fun loadLibraryAsync(
        ctx: Context,
        onLoaded: (visibleSongs: List<LocalSong>, allFolders: List<FolderInfo>) -> Unit
    ) {
        val appCtx = ctx.applicationContext
        executor.execute {
            val rawSongs = mutableListOf<LocalSong>()
            val projection = mutableListOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.DISPLAY_NAME
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                projection.add(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                projection.add(MediaStore.Audio.Media.DATA)
            }

            val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 15000)"
            try {
                appCtx.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection.toTypedArray(),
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
                    val cDisp = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val cFolder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cur.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                    } else {
                        @Suppress("DEPRECATION")
                        cur.getColumnIndex(MediaStore.Audio.Media.DATA)
                    }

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
                        val dispName = cur.getString(cDisp)?.trim().orEmpty()

                        val rawFolder = if (cFolder >= 0) cur.getString(cFolder).orEmpty() else ""
                        val folderPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            rawFolder.trim('/').ifBlank { "Internal Storage" }
                        } else {
                            val parent = File(rawFolder).parentFile?.absolutePath.orEmpty()
                            parent.substringAfter("0/", parent).trim('/').ifBlank { "Internal Storage" }
                        }

                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val artUri = if (albumId > 0L) {
                            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
                        } else null

                        rawSongs.add(LocalSong(id, title, artist, album, dur, contentUri, artUri, dateAdded, folderPath, dispName))
                    }
                }
            } catch (_: Throwable) {}

            // Build folder summary list
            val folderCounts = LinkedHashMap<String, Int>()
            rawSongs.forEach { s ->
                folderCounts[s.folderPath] = (folderCounts[s.folderPath] ?: 0) + 1
            }
            val allFolders = folderCounts.map { (path, cnt) ->
                FolderInfo(path, cnt, isCallRecordingPath(path))
            }.sortedWith(compareBy<FolderInfo> { it.isCallRecording }.thenByDescending { it.path.contains("PlayTube", true) }.thenByDescending { it.count })

            // Filter by user-selected folders, OR by default exclude ALL Call Recordings / Voice Recorder folders!
            val useCustom = hasCustomFolders(appCtx)
            val chosenSet = if (useCustom) getSelectedFolders(appCtx) else emptySet()
            val filtered = if (useCustom) {
                rawSongs.filter { it.folderPath in chosenSet }
            } else {
                rawSongs.filter { !isCallRecordingPath(it.folderPath, it.displayName) }
            }

            // Apply custom user up/down order (new downloads appear at top)
            val savedOrder = loadOrder(appCtx)
            val ordered = if (savedOrder.isEmpty()) {
                filtered
            } else {
                val byId = filtered.associateBy { it.id }
                val savedSet = savedOrder.toHashSet()
                val newSongs = filtered.filter { it.id !in savedSet }.sortedByDescending { it.dateAdded }
                val existingOrdered = savedOrder.mapNotNull { byId[it] }
                newSongs + existingOrdered
            }

            mainHandler.post { onLoaded(ordered, allFolders) }
        }
    }
}

object MusicFoldersSheet {
    fun show(
        ctx: Context,
        folders: List<FolderInfo>,
        onApply: (Set<String>) -> Unit,
        onDismiss: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val selected = HashSet<String>()
        if (LocalMusicStore.hasCustomFolders(ctx)) {
            selected.addAll(LocalMusicStore.getSelectedFolders(ctx))
        } else {
            folders.filter { !it.isCallRecording }.forEach { selected.add(it.path) }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(20).toFloat(), dp(1), p.isDark)
        }

        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.folder(dp(17), p.textPrimary))
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
            })
            addView(TextView(ctx).apply {
                text = "Select Music Folders"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
        }
        root.addView(hdr)

        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (folders.isEmpty()) {
            listCol.addView(TextView(ctx).apply {
                text = "No audio folders found on device."
                textSize = 12f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                setPadding(dp(10), dp(18), dp(10), dp(18))
            })
        } else {
            folders.forEach { f ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                    AppTheme.attachBounce(this)
                }
                val folderIcon = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
                }
                val info = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                }
                val nameTv = TextView(ctx).apply {
                    text = f.path; textSize = 12f; setTypeface(null, Typeface.BOLD)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
                }
                val subTv = TextView(ctx).apply {
                    val tag = if (f.isCallRecording) " • Call / Voice Recording" else ""
                    text = "${f.count} files$tag"; textSize = 10.5f
                }
                info.addView(nameTv); info.addView(subTv)
                val checkIcon = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                }

                fun refreshRow() {
                    val active = f.path in selected
                    val fg = if (active) p.chipSelText else p.textPrimary
                    val subFg = if (active) p.chipSelText else p.textSecondary
                    row.background = if (active) {
                        GradientDrawable().apply { cornerRadius = dp(13).toFloat(); setColor(p.chipSelBg) }
                    } else {
                        PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(13).toFloat(), dp(1), p.isDark)
                    }
                    folderIcon.setImageDrawable(UiIcons.folder(dp(16), fg))
                    nameTv.setTextColor(fg)
                    subTv.setTextColor(subFg)
                    checkIcon.visibility = if (active) View.VISIBLE else View.INVISIBLE
                    checkIcon.setImageDrawable(UiIcons.check(dp(16), fg))
                }
                refreshRow()
                row.setOnClickListener {
                    if (f.path in selected) selected.remove(f.path) else selected.add(f.path)
                    refreshRow()
                }
                row.addView(folderIcon); row.addView(info); row.addView(checkIcon)
                listCol.addView(row)
            }
        }

        val scroll = ScrollView(ctx).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(290))
            )
        }
        root.addView(scroll)

        val applyBtn = IconPillButton(ctx, "Apply Folders") {
            LocalMusicStore.saveSelectedFolders(ctx, selected)
            dialog.dismiss()
            onApply(selected)
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            update(
                UiIcons.check(dp(15), p.chipSelText),
                "Apply Selected Folders",
                p.chipSelText,
                GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
            )
        }
        root.addView(applyBtn)

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

object LocalQueueSheet {
    fun show(
        ctx: Context,
        songs: List<LocalSong>,
        activeId: Long,
        onSelect: (LocalSong) -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(20).toFloat(), dp(1), p.isDark)
        }
        val hdr = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(UiIcons.queueList(dp(17), p.textPrimary))
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) }
            })
            addView(TextView(ctx).apply {
                text = "Music Playlist (${songs.size})"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
        }
        root.addView(hdr)

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        songs.forEach { song ->
            val active = (song.id == activeId)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = if (active) {
                    GradientDrawable().apply { cornerRadius = dp(13).toFloat(); setColor(p.chipSelBg) }
                } else {
                    PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(13).toFloat(), dp(1), p.isDark)
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener { dialog.dismiss(); onSelect(song) }
            }
            val info = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(ctx).apply {
                    text = song.title; textSize = 12f; setTypeface(null, Typeface.BOLD)
                    setTextColor(if (active) p.chipSelText else p.textPrimary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    text = song.artist; textSize = 10.5f
                    setTextColor(if (active) p.chipSelText else p.textSecondary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
            }
            row.addView(info)
            col.addView(row)
        }
        val scroll = ScrollView(ctx).apply {
            addView(col)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiIcons.compactDialogMaxHeight(ctx).coerceAtMost(dp(320))
            )
        }
        root.addView(scroll)
        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

object LocalAudioPlayer {
    private var player: MediaPlayer? = null
    private var activeSong: LocalSong? = null
    private var looping: Boolean = false
    @Volatile private var isPreparing: Boolean = false
    @Volatile private var desiredPlaying: Boolean = false
    @Volatile private var pausedByFocusLoss: Boolean = false
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((song: LocalSong, playing: Boolean, posMs: Long, durMs: Long) -> Unit)? = null
    var onCompleted: (() -> Unit)? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByFocusLoss = false
                pause(abandonFocus = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (isPlaying()) {
                    pausedByFocusLoss = true
                    pause(abandonFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try { player?.setVolume(0.25f, 0.25f) } catch (_: Throwable) {}
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try { player?.setVolume(1.0f, 1.0f) } catch (_: Throwable) {}
                if (pausedByFocusLoss) {
                    pausedByFocusLoss = false
                    resume()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun requestFocus(ctx: Context) {
        try {
            val am = audioManager ?: (ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager).also {
                audioManager = it
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener, mainHandler)
                    .build().also { focusRequest = it }
                am.requestAudioFocus(req)
            } else {
                am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        } catch (_: Throwable) {}
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        try {
            val am = audioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                am.abandonAudioFocus(focusListener)
            }
        } catch (_: Throwable) {}
    }

    private val ticker = object : Runnable {
        override fun run() {
            val mp = player ?: return
            val song = activeSong ?: return
            if (isPreparing) {
                mainHandler.postDelayed(this, 260L)
                return
            }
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

    fun isPlaying(): Boolean = if (isPreparing) desiredPlaying else try {
        player?.isPlaying == true
    } catch (_: Throwable) { false }

    fun positionMs(): Long = if (isPreparing) 0L else try {
        player?.currentPosition?.toLong()?.coerceAtLeast(0L) ?: 0L
    } catch (_: Throwable) { 0L }

    fun durationMs(): Long = if (isPreparing) (activeSong?.durationMs ?: 0L) else try {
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
        isPreparing = true
        desiredPlaying = true
        pausedByFocusLoss = false
        requestFocus(ctx)
        emitNow()

        val appCtx = ctx.applicationContext
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setWakeMode(appCtx, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(appCtx, song.contentUri)
            mp.isLooping = looping
            mp.setOnPreparedListener { p ->
                if (player !== p) return@setOnPreparedListener
                isPreparing = false
                try {
                    p.setVolume(1.0f, 1.0f)
                    if (desiredPlaying) p.start()
                    emitNow()
                    mainHandler.removeCallbacks(ticker)
                    if (desiredPlaying) mainHandler.postDelayed(ticker, 300L)
                } catch (_: Throwable) {}
            }
            mp.setOnErrorListener { failedMp, _, _ ->
                if (player === failedMp) {
                    isPreparing = false
                    desiredPlaying = false
                    emitNow()
                }
                true
            }
            mp.setOnCompletionListener { finished ->
                if (player === finished && !isPreparing && !looping) {
                    desiredPlaying = false
                    emitNow()
                    onCompleted?.invoke()
                }
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            isPreparing = false
            desiredPlaying = false
            releaseInternal()
        }
    }

    fun pause(abandonFocus: Boolean = true) {
        desiredPlaying = false
        if (abandonFocus) pausedByFocusLoss = false
        if (!isPreparing) {
            try { player?.let { if (it.isPlaying) it.pause() } } catch (_: Throwable) {}
        }
        mainHandler.removeCallbacks(ticker)
        if (abandonFocus) abandonFocus()
        emitNow()
    }

    fun resume(ctx: Context? = null) {
        desiredPlaying = true
        pausedByFocusLoss = false
        if (ctx != null) requestFocus(ctx)
        if (!isPreparing) {
            try {
                player?.let {
                    it.setVolume(1.0f, 1.0f)
                    if (!it.isPlaying) it.start()
                }
            } catch (_: Throwable) {}
            mainHandler.removeCallbacks(ticker)
            mainHandler.postDelayed(ticker, 300L)
        }
        emitNow()
    }

    fun seekTo(ms: Long) {
        if (isPreparing) return
        try {
            val dur = durationMs()
            val target = if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
            player?.seekTo(target.toInt())
        } catch (_: Throwable) {}
        emitNow()
    }

    fun stop() {
        isPreparing = false
        desiredPlaying = false
        pausedByFocusLoss = false
        releaseInternal()
        abandonFocus()
        activeSong = null
    }

    private fun releaseInternal() {
        mainHandler.removeCallbacks(ticker)
        val old = player
        player = null
        try { old?.setOnPreparedListener(null); old?.setOnCompletionListener(null); old?.setOnErrorListener(null) } catch (_: Throwable) {}
        try { old?.stop() } catch (_: Throwable) {}
        try { old?.reset() } catch (_: Throwable) {}
        try { old?.release() } catch (_: Throwable) {}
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

    override fun getItemCount(): Int = items.size

    private fun formatDur(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L)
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
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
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
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(34))
            AppTheme.attachBounce(this)
        }
        val btnDown = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(34))
            AppTheme.attachBounce(this)
        }
        val dragHandle = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(38))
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
                p.cardBot, Color.parseColor("#AA6366F1"), dp(16).toFloat(), dp(1), p.isDark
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

        holder.card.setOnClickListener { val idx = holder.bindingAdapterPosition; items.getOrNull(idx)?.let { onSongClick(it) } }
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
    private val btnFolders: ImageView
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
    private val availableFolders = mutableListOf<FolderInfo>()
    private var filterText = ""

    init {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        headerBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
                setMargins(dp(10), dp(6), dp(10), dp(6))
            }
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleTv = TextView(ctx).apply {
            text = "Downloaded Music"; textSize = 16.5f; setTypeface(null, Typeface.BOLD)
        }
        countTv = TextView(ctx).apply {
            text = "0 songs • Select folders above"; textSize = 10.5f
        }
        titleCol.addView(titleTv); titleCol.addView(countTv)

        // Folder Picker Icon Button (excludes Call Recordings by default + lets user choose folders!)
        btnFolders = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                MusicFoldersSheet.show(context, availableFolders.toList(), onApply = { reloadSongs() })
            }
        }
        btnShuffleAll = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener { if (masterSongs.isNotEmpty()) onShuffleAll(masterSongs.toList()) }
        }
        btnRefresh = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this)
            setOnClickListener { reloadSongs() }
        }
        headerBar.addView(titleCol); headerBar.addView(btnFolders); headerBar.addView(btnShuffleAll); headerBar.addView(btnRefresh)
        col.addView(headerBar)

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

        emptyBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(80))
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        emptyMsgTv = TextView(ctx).apply {
            text = "No songs found in selected folders."
            textSize = 13.5f; gravity = Gravity.CENTER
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
    fun setPlayingSongId(id: Long) { adapter.setPlayingId(id) }

    fun showPermissionNeeded() {
        recycler.visibility = View.GONE
        emptyBox.visibility = View.VISIBLE
        emptyMsgTv.text = "Allow audio permission to see and play your phone's downloaded songs."
        btnGrantPerm.visibility = View.VISIBLE
        countTv.text = "Permission required"
    }

    fun reloadSongs() {
        btnGrantPerm.visibility = View.GONE
        LocalMusicStore.loadLibraryAsync(context) { visible, folders ->
            masterSongs.clear(); masterSongs.addAll(visible)
            availableFolders.clear(); availableFolders.addAll(folders)
            countTv.text = "${visible.size} songs • Call recordings hidden"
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
                "No songs in selected folders.\nTap the Folder icon above to choose folders, or download songs from any video."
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
        btnFolders.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnFolders.setImageDrawable(UiIcons.folder(dp(18), p.textPrimary))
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
