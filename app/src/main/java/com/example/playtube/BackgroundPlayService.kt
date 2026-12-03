package com.example.playtube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle

object PlayBridge {
    @Volatile var title: String = "PlayTube"
    @Volatile var artist: String = "YouTube"
    @Volatile var isPlaying: Boolean = false
    @Volatile var commandListener: ((String) -> Unit)? = null
    @Volatile var serviceUpdater: (() -> Unit)? = null

    fun update(newTitle: String, newArtist: String, playing: Boolean) {
        if (newTitle.isNotBlank()) title = newTitle
        if (newArtist.isNotBlank()) artist = newArtist
        isPlaying = playing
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
    }

    private lateinit var mediaSession: MediaSessionCompat

    override fun onCreate() {
        super.onCreate()
        createChannel()

        mediaSession = MediaSessionCompat(this, "PlayTubeSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { PlayBridge.commandListener?.invoke("PLAY") }
                override fun onPause() { PlayBridge.commandListener?.invoke("PAUSE") }
                override fun onSkipToNext() { PlayBridge.commandListener?.invoke("NEXT") }
                override fun onSkipToPrevious() { PlayBridge.commandListener?.invoke("PREV") }
            })
            isActive = true
        }

        PlayBridge.serviceUpdater = {
            updateMediaSessionAndNotification()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> PlayBridge.commandListener?.invoke("PLAY")
            ACTION_PAUSE -> PlayBridge.commandListener?.invoke("PAUSE")
            ACTION_NEXT -> PlayBridge.commandListener?.invoke("NEXT")
            ACTION_PREV -> PlayBridge.commandListener?.invoke("PREV")
        }
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        updateMediaSessionAndNotification()
        return START_STICKY
    }

    private fun updateMediaSessionAndNotification() {
        val state = if (PlayBridge.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build()
        )
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, PlayBridge.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, PlayBridge.artist)
                .build()
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(PlayBridge.title)
            .setContentText(PlayBridge.artist)
            .setContentIntent(openIntent)
            .setOngoing(PlayBridge.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", actionIntent(ACTION_PREV, 1))
            .addAction(playPauseIcon, playPauseLabel, actionIntent(playPauseAction, 2))
            .addAction(android.R.drawable.ic_media_next, "Next", actionIntent(ACTION_NEXT, 3))
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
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
        PlayBridge.serviceUpdater = null
        mediaSession.isActive = false
        mediaSession.release()
        super.onDestroy()
    }
}
