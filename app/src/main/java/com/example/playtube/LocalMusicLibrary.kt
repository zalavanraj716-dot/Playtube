package com.example.playtube
import android.view.inputmethod.InputMethodManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
    private val cache = object : LruCache<Long, Bitmap>(48) {}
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
                    val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
                    if (bmp != null) return bmp
                }
            }
            null
        } catch (_: Throwable) { null }
    }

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

    fun loadBitmapOnly(ctx: Context, song: LocalSong, onBitmap: (Bitmap?) -> Unit) {
        cache.get(song.id)?.let { onBitmap(it); return }
        executor.execute {
            val bmp = decodeArt(ctx.applicationContext, song)
            if (bmp != null) cache.put(song.id, bmp)
            mainHandler.post { onBitmap(bmp) }
        }
    }

    fun load(ctx: Context, song: LocalSong, target: ImageView, onBitmap: ((Bitmap?) -> Unit)? = null) {
        target.tag = song.id
        cache.get(song.id)?.takeIf { !it.isRecycled }?.let { bmp ->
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
                    if (bmp != null && !bmp.isRecycled) {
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

    private fun decodeDownsampled(bytes: ByteArray, maxDim: Int = 320): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while ((bounds.outWidth / sample) > maxDim * 2 || (bounds.outHeight / sample) > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) { null }
    }

    fun decodeArt(ctx: Context, song: LocalSong): Bitmap? {
        cache.get(song.id)?.let { return it }

        findSavedArt(ctx, song)?.let { saved ->
            cache.put(song.id, saved)
            return saved
        }

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, song.contentUri)
            val pic = mmr.embeddedPicture
            if (pic != null && pic.isNotEmpty()) {
                val raw = decodeDownsampled(pic, 320)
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val thumb = ctx.contentResolver.loadThumbnail(song.contentUri, Size(320, 320), null)
                val clean = cropLetterboxBars(thumb)
                cache.put(song.id, clean)
                return clean
            } catch (_: Throwable) {}
        } else {
            song.albumArtUri?.let { artUri ->
                try {
                    ctx.contentResolver.openInputStream(artUri)?.use { inp ->
                        val raw = BitmapFactory.decodeStream(inp, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inSampleSize = 2 })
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
    private const val KEY_SORT_MODE = "music_sort_mode_v1"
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

    fun getSortMode(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_SORT_MODE, "Custom") ?: "Custom"

    fun saveSortMode(ctx: Context, mode: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_SORT_MODE, mode).apply()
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

            val folderCounts = LinkedHashMap<String, Int>()
            rawSongs.forEach { s ->
                folderCounts[s.folderPath] = (folderCounts[s.folderPath] ?: 0) + 1
            }
            val allFolders = folderCounts.map { (path, cnt) ->
                FolderInfo(path, cnt, isCallRecordingPath(path))
            }.sortedWith(compareBy<FolderInfo> { it.isCallRecording }.thenByDescending { it.path.contains("PlayTube", true) }.thenByDescending { it.count })

            val useCustom = hasCustomFolders(appCtx)
            val chosenSet = if (useCustom) getSelectedFolders(appCtx) else emptySet()
            val filtered = if (useCustom) {
                rawSongs.filter { it.folderPath in chosenSet }
            } else {
                rawSongs.filter { !isCallRecordingPath(it.folderPath, it.displayName) }
            }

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
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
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
                        NeumorphStyle.chipSelected(dp(15).toFloat(), p.isDark)
                    } else {
                        NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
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
                NeumorphStyle.chipSelected(dp(14).toFloat(), p.isDark)
            )
        }
        root.addView(applyBtn)

        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dialog.window)
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.setOnDismissListener { onDismiss() }
        dialog.showSafe()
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
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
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
                text = "Music Queue (${songs.size})"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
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
                    NeumorphStyle.chipSelected(dp(15).toFloat(), p.isDark)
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
        NeumorphStyle.applyPopupBlur(ctx, dialog.window, bottomSheet = true)
        dialog.showSafe()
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
    @Volatile private var stereoBalance: Float = 0f
    @Volatile private var playbackSpeed: Float = 1.0f
    @Volatile private var playbackPitch: Float = 1.0f
    @Volatile private var isDucked: Boolean = false
    @Volatile private var preferredOutputDevice: android.media.AudioDeviceInfo? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastAppCtx: Context? = null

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
                isDucked = true; applyCurrentVolume()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                isDucked = false; applyCurrentVolume()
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

    fun setPreferredOutputDevice(dev: android.media.AudioDeviceInfo?) {
        preferredOutputDevice = dev
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            try { player?.setPreferredDevice(dev) } catch (_: Throwable) {}
        }
    }

    fun getPlaybackSpeed(): Float = playbackSpeed
    fun getPlaybackPitch(): Float = playbackPitch

    fun setPlaybackSpeed(speed: Float, pitch: Float = 1.0f) {
        playbackSpeed = speed.coerceIn(0.5f, 2.0f)
        playbackPitch = pitch.coerceIn(0.6f, 1.5f)
        applyPlaybackParams()
    }

    private fun applyPlaybackParams() {
        val mp = player ?: return
        if (isPreparing) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val wasPlaying = mp.isPlaying
                val params = mp.playbackParams
                params.speed = playbackSpeed
                params.pitch = playbackPitch
                mp.playbackParams = params
                if (!wasPlaying && mp.isPlaying) mp.pause()
            } catch (_: Throwable) {}
        }
    }

    fun applyBalance(balance: Float) {
        stereoBalance = balance.coerceIn(-1f, 1f)
        applyCurrentVolume()
    }

    private fun applyCurrentVolume() {
        val duckMul = if (isDucked) 0.25f else 1.0f
        val left = (if (stereoBalance > 0f) (1f - stereoBalance) else 1f).coerceIn(0.04f, 1f) * duckMul
        val right = (if (stereoBalance < 0f) (1f + stereoBalance) else 1f).coerceIn(0.04f, 1f) * duckMul
        try { player?.setVolume(left, right) } catch (_: Throwable) {}
    }

    fun setLooping(loop: Boolean) {
        looping = loop
        try { player?.isLooping = loop } catch (_: Throwable) {}
    }

    fun play(ctx: Context, song: LocalSong) {
        releaseInternal()
        activeSong = song
        isPreparing = true
        desiredPlaying = true
        isDucked = false
        pausedByFocusLoss = false
        lastAppCtx = ctx.applicationContext
        playbackSpeed = MusicStatsStore.getSavedSpeed(ctx)
        playbackPitch = MusicStatsStore.getSavedPitch(ctx)
        MusicStatsStore.recordPlay(ctx, song.id)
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
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && preferredOutputDevice != null) { try { player?.setPreferredDevice(preferredOutputDevice) } catch (_: Throwable) {} }
                    applyCurrentVolume()
                    if (desiredPlaying) { p.start(); applyPlaybackParams(); SoundEffectsEngine.onPlaybackResumed(appCtx) }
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
        isDucked = false
        pausedByFocusLoss = false
        if (ctx != null) {
            lastAppCtx = ctx.applicationContext
            requestFocus(ctx)
        }
        if (!isPreparing) {
            try {
                player?.let {
                    applyCurrentVolume()
                    if (!it.isPlaying) { it.start(); applyPlaybackParams() }
                }
            } catch (_: Throwable) {}
            (ctx?.applicationContext ?: lastAppCtx)?.let { SoundEffectsEngine.onPlaybackResumed(it) }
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
    private val onSongOptions: (song: LocalSong, pos: Int, total: Int) -> Unit,
    private val onMoveItem: (fromPos: Int, toPos: Int) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
) : RecyclerView.Adapter<LocalMusicAdapter.SongVH>() {

    private val items = mutableListOf<LocalSong>()
    private var playingSongId: Long = -1L
    private var isPlaybackActive: Boolean = false
    private var isDark: Boolean = true
    private var reorderEnabled: Boolean = true

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long = items.getOrNull(position)?.id ?: RecyclerView.NO_ID

    fun submit(list: List<LocalSong>, allowReorder: Boolean) {
        reorderEnabled = allowReorder
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun getItemAt(pos: Int): LocalSong? = items.getOrNull(pos)

    fun setPlaybackActive(active: Boolean) {
        if (isPlaybackActive == active) return
        isPlaybackActive = active
        if (playingSongId != -1L) notifyDataSetChanged()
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
        if (from !in items.indices || to !in items.indices || from == to) return false
        if (from < to) {
            for (i in from until to) Collections.swap(items, i, i + 1)
        } else {
            for (i in from downTo to + 1) Collections.swap(items, i, i - 1)
        }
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
        val eqScrim: FrameLayout,
        val eqBars: MiniEqBarsView,
        val titleTv: TextView,
        val subTv: TextView,
        val btnMore: ImageView,
        val dragHandle: ImageView
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongVH {
        val ctx = parent.context
        fun dp(v: Int) = AppTheme.dp(ctx, v)

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(8), dp(4), dp(8))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(4), dp(10), dp(4))
            }
        }
        val artBox = FrameLayout(ctx).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(13).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50)).apply { marginEnd = dp(10) }
        }
        val artImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val eqScrim = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#880B0D18"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val eqBars = MiniEqBarsView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(18), Gravity.CENTER)
        }
        eqScrim.addView(eqBars)
        artBox.addView(artImg); artBox.addView(eqScrim)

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

        val btnMore = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(36))
            AppTheme.attachBounce(this)
        }
        val dragHandle = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(44))
        }

        TouchSoundEngine.tagSound(btnMore, TouchSoundEngine.SoundType.SHEET_OPEN)
        card.addView(artBox); card.addView(infoCol); card.addView(btnMore); card.addView(dragHandle)
        return SongVH(card, artBox, artImg, eqScrim, eqBars, titleTv, subTv, btnMore, dragHandle)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(holder: SongVH, position: Int) {
        val song = items[position]
        val ctx = holder.card.context
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        holder.card.animate().cancel()
        holder.card.translationX = 0f
        holder.card.translationY = 0f
        holder.card.translationZ = 0f
        holder.card.alpha = 1f
        holder.card.scaleX = 1f
        holder.card.scaleY = 1f
        val isActive = (song.id == playingSongId)

        holder.card.background = if (isActive) {
            NeumorphStyle.chipSelected(dp(17).toFloat(), p.isDark)
        } else {
            NeumorphStyle.raised(dp(17).toFloat(), p.isDark)
        }

        holder.artBox.setBackgroundColor(if (p.isDark) Color.parseColor("#1D2030") else Color.parseColor("#E3E9F5"))
        LocalArtLoader.load(ctx, song, holder.artImg)

        holder.eqScrim.visibility = if (isActive) View.VISIBLE else View.GONE
        holder.eqBars.active = isActive && isPlaybackActive

        holder.titleTv.text = song.title
        holder.titleTv.setTextColor(if (isActive) NeumorphStyle.accentColor(p.isDark) else p.textPrimary)
        val extTag = song.displayName.substringAfterLast('.', "").uppercase(Locale.US).take(4)
        val badge = if (extTag.isNotBlank()) " • $extTag" else ""
        holder.subTv.text = "${song.artist}  •  ${formatDur(song.durationMs)}$badge"
        holder.subTv.setTextColor(p.textSecondary)

        PremiumGlass.apply3d(holder.card, if (isActive) 7f else 4.5f, p.isDark)
        PremiumGlass.apply3d(holder.artBox, 5f, p.isDark)
        val showReorder = reorderEnabled && items.size > 1
        holder.dragHandle.visibility = if (showReorder) View.VISIBLE else View.GONE
        holder.btnMore.setImageDrawable(UiIcons.moreVert(dp(17), p.textSecondary))
        holder.dragHandle.setImageDrawable(UiIcons.dragHandle(dp(15), p.textSecondary))

        holder.card.setOnClickListener {
            val idx = holder.bindingAdapterPosition
            items.getOrNull(idx)?.let { onSongClick(it) }
        }
        holder.btnMore.setOnClickListener {
            val idx = holder.bindingAdapterPosition
            items.getOrNull(idx)?.let { onSongOptions(it, idx, items.size) }
        }
        holder.dragHandle.setOnTouchListener { v, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                onStartDrag(holder)
                true
            } else false
        }
    }
}

// Obsidian-Inspired Music Library Panel (Hero Header, Play All / Shuffle, Filter Chips, Swipe-to-Play-Next & Drag Reorder)
class LocalMusicPanelView(
    ctx: Context,
    private val onSongSelected: (song: LocalSong, orderedList: List<LocalSong>) -> Unit,
    private val onShuffleAll: (orderedList: List<LocalSong>) -> Unit,
    private val onOrderChanged: (orderedList: List<LocalSong>) -> Unit,
    private val onRequestPermission: () -> Unit,
    private val onPlayNextSong: (LocalSong) -> Unit = {},
    private val onDeleteSong: (LocalSong) -> Unit = {}
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)

    private val heroCard: LinearLayout
    private val titleTv: TextView
    private val countTv: TextView
    private val btnSpeedPill: TextView
    private val btnFolders: ImageView
    private val btnRefresh: ImageView
    private val btnPlayAllPill: IconPillButton
    private val btnShufflePill: IconPillButton
    private val filterInput: EditText
    private val chipRow: LinearLayout
    private val sortChipViews = mutableListOf<Pair<String, TextView>>()
    private val recycler: RecyclerView
    private val emptyBox: LinearLayout
    private val emptyMsgTv: TextView
    private val btnGrantPerm: IconPillButton
    private val adapter: LocalMusicAdapter
    private val touchHelper: ItemTouchHelper

    private val masterSongs = mutableListOf<LocalSong>()
    private val availableFolders = mutableListOf<FolderInfo>()
    private var filterText = ""
    private var activeSortMode = LocalMusicStore.getSortMode(ctx)
    private var activePlayingId = -1L

    private var musicSubTab: String = "songs"
    private var sortMode: Int = 0
    private var lastFilteredSongs: List<LocalSong> = emptyList()
    private lateinit var subTabBar: LinearLayout
    private var tabSongsBtn: TextView
    private var tabFoldersBtn: TextView
    private var tabFavsBtn: TextView
    private var quickActionRow: LinearLayout
    private var btnPlayAll: TextView
    private var btnShuffleAll: TextView
    private lateinit var btnSortMode: TextView

    init {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Obsidian Frosted Hero Card
        heroCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(6), dp(10), dp(8))
            }
        }

        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleTv = TextView(ctx).apply {
            text = "Music Library"; textSize = 18.5f; setTypeface(null, Typeface.BOLD)
        }
        countTv = TextView(ctx).apply {
            text = "0 tracks • Swipe right to Play Next"; textSize = 11f
        }
        titleCol.addView(titleTv); titleCol.addView(countTv)

        btnFolders = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.softPop(this)
                MusicFoldersSheet.show(context, availableFolders.toList(), onApply = { reloadSongs() })
            }
        }
        btnRefresh = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            AppTheme.attachBounce(this)
            setOnClickListener { IconMicroAnim.spin360(this); reloadSongs() }
        }
        btnSpeedPill = TextView(ctx).apply {
            text = MusicSpeedSheet.formatTag(MusicStatsStore.getSavedSpeed(ctx))
            textSize = 11f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(7), dp(11), dp(7)); minimumHeight = dp(34)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                IconMicroAnim.softPop(this)
                MusicSpeedSheet.show(context) { spd ->
                    text = MusicSpeedSheet.formatTag(spd)
                }
            }
        }
        topRow.addView(titleCol); topRow.addView(btnSpeedPill); topRow.addView(btnFolders); topRow.addView(btnRefresh)
        heroCard.addView(topRow)

        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        btnPlayAllPill = IconPillButton(ctx, "Play All") {
            val list = currentDisplayList()
            if (list.isNotEmpty()) onSongSelected(list[0], list)
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        btnShufflePill = IconPillButton(ctx, "Shuffle") {
            val list = currentDisplayList()
            if (list.isNotEmpty()) onShuffleAll(list)
        }.apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        TouchSoundEngine.tagSound(btnPlayAllPill, TouchSoundEngine.SoundType.PLAY_PAUSE)
        TouchSoundEngine.tagSound(btnShufflePill, TouchSoundEngine.SoundType.SKIP)
        TouchSoundEngine.tagSound(btnSpeedPill, TouchSoundEngine.SoundType.SKIP)
        TouchSoundEngine.tagSound(btnFolders, TouchSoundEngine.SoundType.SHEET_OPEN)
        TouchSoundEngine.tagSound(btnRefresh, TouchSoundEngine.SoundType.SKIP)
        actionRow.addView(btnPlayAllPill); actionRow.addView(btnShufflePill)
        heroCard.addView(actionRow)
        col.addView(heroCard)

        // Search Input
        filterInput = EditText(ctx).apply {
            hint = "Search songs, artists..."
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

        // Sort / Filter Chips (Custom Order | Recent | A-Z | PlayTube)
        val chipScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(12), 0, dp(12), dp(6))
            }
        }
        chipRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Custom", "Recent", "A-Z", "PlayTube", "Favs", "Most Played", "Played").forEach { mode ->
            val tv = TextView(ctx).apply {
                text = when (mode) { "Custom" -> "All Songs"; "Favs" -> "♥ Favs"; "Played" -> "History"; else -> mode }
                textSize = 11.5f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(9), dp(14), dp(9)); minimumHeight = dp(38)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    activeSortMode = mode
                    LocalMusicStore.saveSortMode(context, mode)
                    refreshChipStyles()
                    applyFilter()
                }
            }
            sortChipViews.add(mode to tv)
            chipRow.addView(tv)
        }
        chipScroll.addView(chipRow)
        col.addView(chipScroll)

        val contentBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        lateinit var helperRef: ItemTouchHelper
        var adapterRef: LocalMusicAdapter? = null
        var rvRef: RecyclerView? = null
        var dragOrderDirty = false

        fun ensureCustomOrderForDrag() {
            if (activeSortMode != "Custom" || sortMode != 0) {
                val cur = lastFilteredSongs
                if (cur.isNotEmpty()) {
                    val seen = cur.map { it.id }.toHashSet()
                    val rest = masterSongs.filter { it.id !in seen }
                    masterSongs.clear()
                    masterSongs.addAll(cur)
                    masterSongs.addAll(rest)
                }
                activeSortMode = "Custom"
                sortMode = 0
                refreshChipStyles()
                refreshSubTabUi()
            }
        }

        adapter = LocalMusicAdapter(
            onSongClick = { song -> onSongSelected(song, currentDisplayList()) },
            onSongOptions = { song, pos, total -> showLocalSongOptions(song, pos, total) },
            onMoveItem = { from, to ->
                if (from in masterSongs.indices && to in masterSongs.indices && from != to) {
                    if (from < to) {
                        for (i in from until to) Collections.swap(masterSongs, i, i + 1)
                    } else {
                        for (i in from downTo to + 1) Collections.swap(masterSongs, i, i - 1)
                    }
                    dragOrderDirty = true
                }
            },
            onStartDrag = { vh ->
                if (filterText.isBlank() && musicSubTab == "songs" && (adapterRef?.itemCount ?: 0) > 1) {
                    ensureCustomOrderForDrag()
                    helperRef.startDrag(vh)
                }
            }
        )

        adapterRef = adapter
        helperRef = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.END
        ) {
            private val swipeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0A84FF")
                style = Paint.Style.FILL
            }
            private val swipeTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = dp(12).toFloat()
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.LEFT
            }

            @Suppress("UNNECESSARY_SAFE_CALL")
            override fun isLongPressDragEnabled(): Boolean =
                filterText.isBlank() && musicSubTab == "songs" && (adapterRef?.itemCount ?: 0) > 1

            override fun isItemViewSwipeEnabled(): Boolean = !dragOrderDirty

            override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.26f

            override fun getSwipeEscapeVelocity(defaultValue: Float): Float = defaultValue * 2.5f

            override fun onChildDraw(
                c: Canvas,
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    val v = vh.itemView
                    val maxSwipe = (v.width * 0.36f).coerceAtLeast(dp(96).toFloat())
                    val clampedDx = dX.coerceIn(0f, maxSwipe)
                    if (clampedDx > dp(6)) {
                        val left = v.left.toFloat()
                        val top = v.top.toFloat() + dp(4)
                        val right = (left + clampedDx + dp(14)).coerceAtMost(v.right.toFloat())
                        val bottom = v.bottom.toFloat() - dp(4)
                        val rad = dp(17).toFloat()
                        c.drawRoundRect(RectF(left, top, right, bottom), rad, rad, swipeBgPaint)
                        val ty = (top + bottom) * 0.5f - (swipeTxtPaint.descent() + swipeTxtPaint.ascent()) * 0.5f
                        c.drawText("Play Next", left + dp(16), ty, swipeTxtPaint)
                    }
                    v.translationX = clampedDx
                    return
                }
                super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive)
            }

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                    ensureCustomOrderForDrag()
                    (rvRef ?: (vh.itemView.parent as? RecyclerView))?.let { RubberBandPhysics.setPaused(it, true) }
                    vh.itemView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    vh.itemView.animate().scaleX(1.02f).scaleY(1.02f).alpha(0.94f).setDuration(90L).start()
                    vh.itemView.translationZ = dp(10).toFloat()
                }
            }

            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                return adapter.swapItems(from, to)
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                RubberBandPhysics.setPaused(rv, false)
                vh.itemView.animate().cancel()
                vh.itemView.translationX = 0f
                vh.itemView.translationY = 0f
                vh.itemView.translationZ = 0f
                vh.itemView.scaleX = 1f
                vh.itemView.scaleY = 1f
                vh.itemView.alpha = 1f
                if (dragOrderDirty) {
                    dragOrderDirty = false
                    val snap = masterSongs.toList()
                    lastFilteredSongs = snap
                    val appCtx = context.applicationContext
                    Thread { LocalMusicStore.saveOrder(appCtx, snap) }.start()
                    onOrderChanged(snap)
                }
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.bindingAdapterPosition
                val swiped = adapter.getItemAt(pos)
                vh.itemView.animate().cancel()
                vh.itemView.translationX = 0f
                vh.itemView.translationY = 0f
                vh.itemView.alpha = 1f
                if (swiped != null) {
                    queueSongNextInOrder(swiped)
                    onPlayNextSong(swiped)
                    Toast.makeText(context, "Up Next: ${swiped.title}", Toast.LENGTH_SHORT).show()
                }
                if (pos != RecyclerView.NO_POSITION) {
                    adapter.notifyItemChanged(pos)
                }
                applyFilter()
                // Flush ItemTouchHelper recover state & guarantee every visible card is back at translationX = 0f!
                rvRef?.post {
                    val rv = rvRef ?: return@post
                    helperRef.attachToRecyclerView(null)
                    helperRef.attachToRecyclerView(rv)
                    for (i in 0 until rv.childCount) {
                        val child = rv.getChildAt(i)
                        child.animate().cancel()
                        child.translationX = 0f
                        child.translationY = 0f
                        child.alpha = 1f
                        child.scaleX = 1f
                        child.scaleY = 1f
                    }
                }
            }
        })
        touchHelper = helperRef

        recycler = RecyclerView(ctx).apply {
            RubberBandPhysics.attach(this)
            layoutManager = LinearLayoutManager(ctx)
            (itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false
            setItemViewCacheSize(16)
            setHasFixedSize(true)
            clipChildren = false
            adapter = this@LocalMusicPanelView.adapter
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(138))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && filterInput.hasFocus()) {
                    filterInput.clearFocus()
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.hideSoftInputFromWindow(filterInput.windowToken, 0)
                }
            }
        })
        rvRef = recycler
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

        subTabBar = LinearLayout(ctx).apply {
            visibility = View.GONE
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
                leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(8)
            }
        }
        fun mkSubTab(label: String, key: String) = TextView(ctx).apply {
            text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            AppTheme.attachBounce(this)
            setOnClickListener {
                musicSubTab = key
                refreshSubTabUi()
                applyFilter()
            }
        }
        tabSongsBtn = mkSubTab("Songs", "songs")
        tabFoldersBtn = mkSubTab("Folders", "folders")
        tabFavsBtn = mkSubTab("Favorites", "favs")
        subTabBar.addView(tabSongsBtn); subTabBar.addView(tabFoldersBtn); subTabBar.addView(tabFavsBtn)
        contentBox.addView(subTabBar)

        quickActionRow = LinearLayout(ctx).apply {
            visibility = View.GONE
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        btnPlayAll = TextView(ctx).apply {
            text = "▶  Play All"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                val list = currentDisplayedSongs()
                if (list.isNotEmpty()) onSongSelected(list.first(), list)
            }
        }
        btnShuffleAll = TextView(ctx).apply {
            text = "Shuffle"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(7) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                val list = currentDisplayedSongs().shuffled()
                if (list.isNotEmpty()) onSongSelected(list.first(), list)
            }
        }
        btnSortMode = TextView(ctx).apply {
            text = "Sort: New"; textSize = 11.5f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            AppTheme.attachBounce(this)
            setOnClickListener {
                sortMode = (sortMode + 1) % 3
                btnSortMode.text = when (sortMode) { 1 -> "Sort: A-Z"; 2 -> "Sort: Artist"; else -> "Sort: New" }
                applyFilter()
            }
        }
        quickActionRow.addView(btnPlayAll); quickActionRow.addView(btnShuffleAll); quickActionRow.addView(btnSortMode)
        contentBox.addView(quickActionRow)

        contentBox.addView(recycler); contentBox.addView(emptyBox)
        col.addView(contentBox)
        addView(col)
        applyTheme()
    }

    private fun showLocalSongOptions(song: LocalSong, pos: Int, total: Int) {
        val p = AppTheme.of(context)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(TextView(context).apply {
            text = song.title; textSize = 13.5f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(2) }
        })
        root.addView(TextView(context).apply {
            text = song.artist; textSize = 11f; setTextColor(p.textSecondary)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        })
        fun addRow(ic: android.graphics.drawable.Drawable, label: String, onClick: () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = NeumorphStyle.raised(dp(14).toFloat(), p.isDark)
                PremiumGlass.apply3d(this, 4f, p.isDark)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                AppTheme.attachBounce(this)
                setOnClickListener { dialog.dismiss(); onClick() }
            }
            row.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER; setImageDrawable(ic)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
            })
            row.addView(TextView(context).apply {
                text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            })
            root.addView(row)
        }
        addRow(UiIcons.skipNext(dp(16), p.textPrimary), "Play Next") {
            queueSongNextInOrder(song)
            onPlayNextSong(song)
            applyFilter()
        }
        val canReorder = filterText.isBlank() && activeSortMode == "Custom"
        if (canReorder && pos > 0) {
            addRow(UiIcons.arrowUp(dp(16), p.textPrimary), "Move Up") { if (adapter.swapItems(pos, pos - 1)) { val snap = masterSongs.toList(); lastFilteredSongs = snap; Thread { LocalMusicStore.saveOrder(context.applicationContext, snap) }.start(); onOrderChanged(snap) } }
        }
        if (canReorder && pos in 0 until total - 1) {
            addRow(UiIcons.arrowDown(dp(16), p.textPrimary), "Move Down") { if (adapter.swapItems(pos, pos + 1)) { val snap = masterSongs.toList(); lastFilteredSongs = snap; Thread { LocalMusicStore.saveOrder(context.applicationContext, snap) }.start(); onOrderChanged(snap) } }
        }
        val isFavNow = LocalMusicFavStore.isFav(context, song.id)
        addRow(UiIcons.heart(dp(16), if (isFavNow) Color.parseColor("#FF3B5C") else p.textPrimary, isFavNow), if (isFavNow) "Remove from Favorites" else "Add to Favorites") {
            val now = LocalMusicFavStore.toggle(context, song.id)
            Toast.makeText(context, if (now) "Added to Music Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
            if (musicSubTab == "favs") { applyFilter() }
        }
        addRow(AppIcons.history(dp(16), NeumorphStyle.accentColor(p.isDark)), "Speed / Slowed (${MusicSpeedSheet.formatTag(LocalAudioPlayer.getPlaybackSpeed())})") {
            MusicSpeedSheet.show(context) { spd -> btnSpeedPill.text = MusicSpeedSheet.formatTag(spd) }
        }
        val plays = MusicStatsStore.getPlayCount(context, song.id)
        addRow(UiIcons.folder(dp(16), p.textSecondary), "Folder: ${song.folderPath.take(22)} • ${plays} plays") {
            Toast.makeText(context, "${song.displayName} • ${song.folderPath}", Toast.LENGTH_LONG).show()
        }
        addRow(AppIcons.share(dp(16), p.textPrimary), "Share Audio") {
            try {
                val si = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "audio/*"
                    putExtra(android.content.Intent.EXTRA_STREAM, song.contentUri)
                    putExtra(android.content.Intent.EXTRA_SUBJECT, song.title)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(android.content.Intent.createChooser(si, "Share ${song.title}"))
            } catch (_: Throwable) {}
        }
        val delRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#22EF4444"))
                setStroke(dp(1), Color.parseColor("#66EF4444"))
            }
            PremiumGlass.apply3d(this, 4f, p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                dialog.dismiss()
                val confirm = Dialog(context)
                confirm.requestWindowFeature(Window.FEATURE_NO_TITLE)
                val cr = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(16), dp(15), dp(16), dp(16))
                    background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
                }
                cr.addView(TextView(context).apply {
                    text = "Delete Song?"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                })
                cr.addView(TextView(context).apply {
                    text = "Delete \"${song.title}\" permanently from your phone?"
                    textSize = 12.5f; setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) }
                })
                val bRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                val bCancel = TextView(context).apply {
                    text = "Cancel"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    gravity = Gravity.CENTER; setPadding(dp(12), dp(9), dp(12), dp(9))
                    background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                    AppTheme.attachBounce(this); setOnClickListener { confirm.dismiss() }
                }
                val bDel = HoldToConfirmButton(context, "Hold to Delete") {
                    confirm.dismiss()
                    onDeleteSong(song)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.35f)
                }
                bRow.addView(bCancel); bRow.addView(bDel); cr.addView(bRow)
                confirm.setContentView(cr)
                UiIcons.applyDialogPosition(context, confirm.window)
                confirm.also { NeumorphStyle.applyPopupBlur(it.context, it.window, bottomSheet = true) }.showSafe()
            }
        }
        delRow.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.close(dp(16), Color.parseColor("#EF4444")))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
        })
        delRow.addView(TextView(context).apply {
            text = "Delete Song"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#EF4444"))
        })
        root.addView(delRow)
        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f
        dialog.setContentView(root)
        UiIcons.applyDialogPosition(context, dialog.window)
        NeumorphStyle.applyPopupBlur(context, dialog.window, bottomSheet = true)
        dialog.showSafe()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(185L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }

    private fun queueSongNextInOrder(song: LocalSong) {
        val curIdx = masterSongs.indexOfFirst { it.id == song.id }
        if (curIdx < 0) return
        val playingIdx = masterSongs.indexOfFirst { it.id == activePlayingId }
        val item = masterSongs.removeAt(curIdx)
        val targetIdx = if (playingIdx >= 0) {
            val adj = if (curIdx < playingIdx) playingIdx else (playingIdx + 1)
            adj.coerceIn(0, masterSongs.size)
        } else 0
        masterSongs.add(targetIdx, item)
        LocalMusicStore.saveOrder(context, masterSongs)
        onOrderChanged(masterSongs.toList())
    }

    private fun currentDisplayList(): List<LocalSong> {
        val q = filterText.lowercase(Locale.US)
        val base = when (activeSortMode) {
            "Recent" -> masterSongs.sortedByDescending { it.dateAdded }
            "A-Z" -> masterSongs.sortedBy { it.title.lowercase(Locale.US) }
            "PlayTube" -> masterSongs.filter { it.folderPath.contains("playtube", true) }
            "Favs" -> masterSongs.filter { LocalMusicFavStore.isFav(context, it.id) }
            "Most Played" -> masterSongs.filter { MusicStatsStore.getPlayCount(context, it.id) > 0 }.sortedByDescending { MusicStatsStore.getPlayCount(context, it.id) }
            "Played" -> masterSongs.filter { MusicStatsStore.getLastPlayedMs(context, it.id) > 0L }.sortedByDescending { MusicStatsStore.getLastPlayedMs(context, it.id) }
            else -> masterSongs.toList()
        }
        return if (q.isBlank()) base
        else base.filter { it.title.lowercase(Locale.US).contains(q) || it.artist.lowercase(Locale.US).contains(q) }
    }

    fun getSongs(): List<LocalSong> = masterSongs.toList()

    fun setPlaybackPlaying(playing: Boolean) {
        adapter.setPlaybackActive(playing)
    }

    fun setPlayingSongId(id: Long) {
        activePlayingId = id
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
        LocalMusicStore.loadLibraryAsync(context) { visible, folders ->
            masterSongs.clear(); masterSongs.addAll(visible)
            availableFolders.clear(); availableFolders.addAll(folders)
            val totalMins = (visible.sumOf { it.durationMs } / 60_000L).coerceAtLeast(0L)
            countTv.text = "${visible.size} tracks • ${totalMins} min • Swipe right for Play Next"
            applyFilter()
            onOrderChanged(masterSongs.toList())
        }
    }

    private fun refreshChipStyles() {
        val p = AppTheme.of(context)
        sortChipViews.forEach { (mode, tv) ->
            val sel = (mode == activeSortMode)
            tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
            tv.background = if (sel) {
                NeumorphStyle.chipSelected(dp(15).toFloat(), p.isDark)
            } else {
                NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
            }
        }
    }

    private fun applyFilter() {
        val filtered = currentDisplayList()
        val allowReorder = filterText.isBlank() && activeSortMode == "Custom"
        var outList = filtered
        if (musicSubTab == "favs") {
            outList = outList.filter { LocalMusicFavStore.isFav(context, it.id) }
        } else if (musicSubTab == "folders") {
            outList = outList.sortedWith(compareByDescending<LocalSong> { it.album.contains("PlayTube", true) }.thenBy { it.album.lowercase(java.util.Locale.US) })
        }
        outList = when (sortMode) {
            1 -> outList.sortedBy { it.title.lowercase(java.util.Locale.US) }
            2 -> outList.sortedBy { it.artist.lowercase(java.util.Locale.US) }
            else -> outList
        }
        lastFilteredSongs = outList
        adapter.submit(outList, allowReorder = allowReorder && musicSubTab == "songs")
        if (outList.isEmpty()) {
            recycler.visibility = View.GONE
            emptyBox.visibility = View.VISIBLE
            btnGrantPerm.visibility = View.GONE
            emptyMsgTv.text = if (masterSongs.isEmpty()) {
                "No songs in selected folders.\nTap the Folder icon above to choose folders, or download songs from any video."
            } else {
                "No songs matching your filter"
            }
        } else {
            emptyBox.visibility = View.GONE
            recycler.visibility = View.VISIBLE
        }
    }

    private fun currentDisplayedSongs(): List<LocalSong> =
        if (lastFilteredSongs.isNotEmpty()) lastFilteredSongs else masterSongs

    private fun refreshSubTabUi() {
        val p = AppTheme.of(context)
        if (!::subTabBar.isInitialized) return
        subTabBar.background = NeumorphStyle.inset(dp(15).toFloat(), p.isDark)
        fun style(tv: TextView, sel: Boolean) {
            tv.setTextColor(if (sel) NeumorphStyle.accentColor(p.isDark) else p.textSecondary)
            tv.background = if (sel) NeumorphStyle.raised(dp(12).toFloat(), p.isDark) else null
        }
        style(tabSongsBtn, musicSubTab == "songs")
        style(tabFoldersBtn, musicSubTab == "folders")
        style(tabFavsBtn, musicSubTab == "favs")
        btnPlayAll.background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
        btnPlayAll.setTextColor(NeumorphStyle.accentColor(p.isDark))
        btnShuffleAll.background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
        btnShuffleAll.setTextColor(p.textPrimary)
        btnSortMode.background = NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
        btnSortMode.setTextColor(p.textSecondary)
    }

    fun applyTheme() {
        refreshSubTabUi()
        val p = AppTheme.of(context)
        setBackgroundColor(p.bg)
        heroCard.background = NeumorphStyle.raised(dp(22).toFloat(), p.isDark)
        titleTv.setTextColor(p.textPrimary)
        countTv.setTextColor(p.textSecondary)
        PremiumGlass.apply3d(heroCard, 7f, p.isDark)
        btnSpeedPill.text = MusicSpeedSheet.formatTag(MusicStatsStore.getSavedSpeed(context))
        btnSpeedPill.setTextColor(NeumorphStyle.accentColor(p.isDark))
        btnSpeedPill.background = NeumorphStyle.raised(dp(11).toFloat(), p.isDark)
        btnFolders.background = FluidTransitions.borderlessBg(context)
        btnFolders.elevation = 0f
        btnFolders.setImageDrawable(UiIcons.folder(dp(20), p.textPrimary))
        btnRefresh.background = FluidTransitions.borderlessBg(context)
        btnRefresh.elevation = 0f
        btnRefresh.setImageDrawable(ExtraIcons.refresh(dp(20), p.textPrimary))

        btnPlayAllPill.update(
            AppIcons.play(dp(14), Color.WHITE),
            "Play All",
            Color.WHITE,
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF375F"), Color.parseColor("#0A84FF"))
            ).apply { cornerRadius = dp(15).toFloat() }
        )
        btnShufflePill.update(
            UiIcons.shuffle(dp(14), p.textPrimary),
            "Shuffle",
            p.textPrimary,
            NeumorphStyle.raised(dp(15).toFloat(), p.isDark)
        )

        filterInput.setTextColor(p.textPrimary)
        filterInput.setHintTextColor(p.textMuted)
        filterInput.background = NeumorphStyle.inset(dp(16).toFloat(), p.isDark)
        refreshChipStyles()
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


object ExternalSongFactory {
    fun fromUri(ctx: Context, uri: android.net.Uri, hintTitle: String = ""): LocalSong {
        var rawName = hintTitle
        if (rawName.isBlank()) {
            try {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) rawName = c.getString(0).orEmpty()
                }
            } catch (_: Throwable) {}
        }
        if (rawName.isBlank()) rawName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio Track"
        val cleanTitle = rawName.substringBeforeLast('.').ifBlank { rawName }
        return LocalSong(id = uri.toString().hashCode().toLong(), title = cleanTitle, artist = "PlayTube Audio", album = "PlayTube", durationMs = 0L, contentUri = uri, albumArtUri = null, dateAdded = 0L, folderPath = "", displayName = rawName)
    }
}


object LocalMusicFavStore {
    private const val PREF = "playtube_local_music_favs"
    private const val KEY = "fav_song_ids"

    private fun read(ctx: Context): HashSet<Long> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }.toHashSet()
    }

    fun isFav(ctx: Context, id: Long): Boolean = id in read(ctx)

    fun toggle(ctx: Context, id: Long): Boolean {
        val s = read(ctx)
        val nowFav = if (id in s) { s.remove(id); false } else { s.add(id); true }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, s.joinToString(",")).apply()
        return nowFav
    }
}
