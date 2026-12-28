package com.example.playtube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object PlayBridge {
    @Volatile var videoId: String = ""
    @Volatile var title: String = "PlayTube"
    @Volatile var artist: String = "YouTube"
    @Volatile var isPlaying: Boolean = false
    @Volatile var serviceRunning: Boolean = false
    @Volatile var positionMs: Long = 0L
    @Volatile var durationMs: Long = 0L
    @Volatile var commandListener: ((String, Long) -> Unit)? = null
    @Volatile var serviceUpdater: (() -> Unit)? = null
    @Volatile var pipUpdater: (() -> Unit)? = null
    @Volatile var timerResetter: (() -> Unit)? = null
    @Volatile var localArtwork: Bitmap? = null

    fun update(
        newVideoId: String,
        newTitle: String,
        newArtist: String,
        playing: Boolean,
        posMs: Long,
        durMs: Long
    ) {
        val playStateChanged = (isPlaying != playing)
        if (newVideoId.isNotBlank()) videoId = newVideoId
        if (newTitle.isNotBlank()) title = newTitle
        if (newArtist.isNotBlank()) artist = newArtist
        isPlaying = playing
        positionMs = posMs.coerceAtLeast(0L)
        if (durMs > 0L) durationMs = durMs
        serviceUpdater?.invoke()
        if (playStateChanged) {
            pipUpdater?.invoke()
        }
    }

    fun updatePlayStateImmediate(playing: Boolean) {
        val changed = (isPlaying != playing)
        isPlaying = playing
        serviceUpdater?.invoke()
        if (changed) pipUpdater?.invoke()
    }

    fun updatePositionImmediate(posMs: Long) {
        positionMs = posMs.coerceAtLeast(0L)
        serviceUpdater?.invoke()
    }
}

class BackgroundPlayService : Service() {

    companion object {
        const val CHANNEL_ID = "playtube_media_channel"
        const val NOTIF_ID = 1001
        const val ACTION_PLAY = "com.example.playtube.ACTION_PLAY"
        const val ACTION_PAUSE = "com.example.playtube.ACTION_PAUSE"
        const val ACTION_NEXT = "com.example.playtube.ACTION_NEXT"
        const val ACTION_PREV = "com.example.playtube.ACTION_PREV"
        const val ACTION_STOP = "com.example.playtube.ACTION_STOP"
    }

    private lateinit var mediaSession: MediaSessionCompat
    private val artExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val autoStopRunnable = Runnable {
        PlayBridge.commandListener?.invoke("PAUSE", 0L)
        releaseWakeLock()
    }

    private var loadedArtVideoId: String = ""
    private var currentArtwork: Bitmap? = null
    private var lastNotifKey: String = ""
    @Volatile private var isStopping: Boolean = false

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PlayTube::BgPlayLock")
                wakeLock?.setReferenceCounted(false)
            }
            val mins = AppPrefs.getSleepMinutes(this)
            val lockMs = if (mins > 0) mins * 60_000L else 12L * 60L * 60L * 1000L
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(lockMs)
                mainHandler.removeCallbacks(autoStopRunnable)
                if (mins > 0) mainHandler.postDelayed(autoStopRunnable, lockMs)
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            mainHandler.removeCallbacks(autoStopRunnable)
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()

        mediaSession = MediaSessionCompat(this, "PlayTubeSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { PlayBridge.commandListener?.invoke("PLAY", 0L) }
                override fun onPause() { PlayBridge.commandListener?.invoke("PAUSE", 0L) }
                override fun onSkipToNext() { PlayBridge.commandListener?.invoke("NEXT", 0L) }
                override fun onSkipToPrevious() { PlayBridge.commandListener?.invoke("PREV", 0L) }
                override fun onSeekTo(pos: Long) { PlayBridge.commandListener?.invoke("SEEK", pos) }
                override fun onFastForward() { PlayBridge.commandListener?.invoke("FWD", 10_000L) }
                override fun onRewind() { PlayBridge.commandListener?.invoke("REW", 10_000L) }
                override fun onStop() { PlayBridge.commandListener?.invoke("STOP", 0L) }
            })
            isActive = true
        }

        PlayBridge.timerResetter = { mainHandler.post { releaseWakeLock(); if (PlayBridge.isPlaying) acquireWakeLock() } }
        PlayBridge.serviceUpdater = {
            mainHandler.post {
                fetchArtworkIfNeeded(PlayBridge.videoId)
                updateMediaSessionAndNotification(forceNotify = false)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseWakeLock()
            isStopping = true
            lastNotifKey = ""
            PlayBridge.serviceRunning = false
            PlayBridge.serviceUpdater = null
            PlayBridge.timerResetter = null
            mainHandler.removeCallbacksAndMessages(null)
            mediaSession.isActive = false
            PlayBridge.commandListener?.invoke("STOP", 0L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
            stopSelf()
            return START_NOT_STICKY
        }
        isStopping = false
        PlayBridge.serviceRunning = true
        when (intent?.action) {
            ACTION_PLAY -> PlayBridge.commandListener?.invoke("PLAY", 0L)
            ACTION_PAUSE -> PlayBridge.commandListener?.invoke("PAUSE", 0L)
            ACTION_NEXT -> PlayBridge.commandListener?.invoke("NEXT", 0L)
            ACTION_PREV -> PlayBridge.commandListener?.invoke("PREV", 0L)
        }
        fetchArtworkIfNeeded(PlayBridge.videoId)
        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Throwable) {
            // Safe fallback if Android blocks foreground start from background or notification permission denied
        }
        acquireWakeLock()
        updateMediaSessionAndNotification(forceNotify = true)
        return START_STICKY
    }

    private fun fetchArtworkIfNeeded(vid: String) {
        if (vid.isBlank()) return
        if (vid.startsWith("local_")) {
            val bmp = PlayBridge.localArtwork
            if (vid != loadedArtVideoId || currentArtwork !== bmp) {
                loadedArtVideoId = vid
                currentArtwork = bmp
                updateMediaSessionAndNotification(forceNotify = true)
            }
            return
        }
        if (vid == loadedArtVideoId) return
        loadedArtVideoId = vid
        currentArtwork = null
        artExecutor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://i.ytimg.com/vi/$vid/hqdefault.jpg")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode in 200..299) {
                    val bmp = BitmapFactory.decodeStream(conn.inputStream, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inSampleSize = 2 })
                    if (bmp != null) {
                        mainHandler.post {
                            if (loadedArtVideoId == vid) {
                                currentArtwork = bmp
                                updateMediaSessionAndNotification(forceNotify = true)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun updateMediaSessionAndNotification(forceNotify: Boolean) {
        if (isStopping) return
        val state = if (PlayBridge.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val speed = if (PlayBridge.isPlaying) 1.0f else 0.0f
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_FAST_FORWARD or
            PlaybackStateCompat.ACTION_REWIND or
            PlaybackStateCompat.ACTION_STOP

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, PlayBridge.positionMs, speed)
                .build()
        )

        val metaBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, PlayBridge.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, PlayBridge.artist)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, PlayBridge.durationMs)
        currentArtwork?.let { bmp ->
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, bmp)
        }
        mediaSession.setMetadata(metaBuilder.build())

        val notifKey = "${PlayBridge.videoId}|${PlayBridge.title}|${PlayBridge.artist}|${PlayBridge.isPlaying}|${currentArtwork != null}"
        if (forceNotify || notifKey != lastNotifKey) {
            lastNotifKey = notifKey
            try {
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIF_ID, buildNotification())
            } catch (_: Throwable) {}
        }
    }

    private fun actionIntent(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, BackgroundPlayService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("pt_open_player", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseIcon = if (PlayBridge.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseAction = if (PlayBridge.isPlaying) ACTION_PAUSE else ACTION_PLAY
        val playPauseLabel = if (PlayBridge.isPlaying) "Pause" else "Play"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(PlayBridge.title)
            .setContentText(PlayBridge.artist)
            .setContentIntent(openIntent)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(actionIntent(ACTION_STOP, 4))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", actionIntent(ACTION_PREV, 1))
            .addAction(playPauseIcon, playPauseLabel, actionIntent(playPauseAction, 2))
            .addAction(android.R.drawable.ic_media_next, "Next", actionIntent(ACTION_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", actionIntent(ACTION_STOP, 5))
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        currentArtwork?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "PlayTube Background Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isStopping = true
        lastNotifKey = ""
        PlayBridge.serviceRunning = false
        PlayBridge.serviceUpdater = null
        PlayBridge.timerResetter = null
        mainHandler.removeCallbacksAndMessages(null)
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        mediaSession.isActive = false
        mediaSession.release()
        releaseWakeLock()
        artExecutor.shutdownNow()
        super.onDestroy()
    }
}
