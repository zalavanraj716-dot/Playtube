package com.example.playtube

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.CopyOnWriteArraySet

class PlaybackService : MediaSessionService() {

    companion object {
        const val EXTRA_AUDIO_URL = "playtube_extra_audio_url"
        const val EXTRA_USER_AGENT = "playtube_extra_user_agent"
    }

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @OptIn(UnstableApi::class)
    private inner class WebAwarePlayer(delegate: ExoPlayer) : ForwardingPlayer(delegate) {
        private val listeners = CopyOnWriteArraySet<Player.Listener>()

        override fun addListener(listener: Player.Listener) {
            listeners.add(listener)
            super.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            listeners.remove(listener)
            super.removeListener(listener)
        }

        private fun buildWebMediaItem(): MediaItem {
            val meta = buildWebMetadata()
            val uri = Uri.parse("https://m.youtube.com/watch?v=${WebPlaybackBridge.videoId}")
            return MediaItem.Builder()
                .setMediaId(WebPlaybackBridge.videoId.ifBlank { "web_item" })
                .setUri(uri)
                .setMediaMetadata(meta)
                .build()
        }

        private fun buildWebMetadata(): MediaMetadata {
            val builder = MediaMetadata.Builder()
                .setTitle(WebPlaybackBridge.title)
                .setArtist(WebPlaybackBridge.artist)
                .setDisplayTitle(WebPlaybackBridge.title)
                .setSubtitle(WebPlaybackBridge.artist)
            val art = WebPlaybackBridge.artworkUrl
            if (art.isNotBlank()) {
                builder.setArtworkUri(Uri.parse(art))
            }
            return builder.build()
        }

        fun notifyWebStateUpdated() {
            val active = WebPlaybackBridge.isActive
            val playing = WebPlaybackBridge.isPlaying
            val state = if (active) Player.STATE_READY else super.getPlaybackState()
            val meta = if (active) buildWebMetadata() else super.getMediaMetadata()
            val tl = currentTimeline
            val cmds = availableCommands

            for (l in listeners) {
                try {
                    l.onAvailableCommandsChanged(cmds)
                    l.onTimelineChanged(tl, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
                    l.onMediaMetadataChanged(meta)
                    l.onPlaybackStateChanged(state)
                    l.onPlayWhenReadyChanged(
                        if (active) playing else super.getPlayWhenReady(),
                        Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                    )
                    l.onIsPlayingChanged(if (active) playing else super.isPlaying())
                } catch (_: Exception) {
                }
            }
        }

        override fun getPlaybackState(): Int {
            return if (WebPlaybackBridge.isActive) Player.STATE_READY else super.getPlaybackState()
        }

        override fun getPlaybackSuppressionReason(): Int {
            return if (WebPlaybackBridge.isActive) Player.PLAYBACK_SUPPRESSION_REASON_NONE
            else super.getPlaybackSuppressionReason()
        }

        override fun getPlayWhenReady(): Boolean {
            return if (WebPlaybackBridge.isActive) WebPlaybackBridge.isPlaying else super.getPlayWhenReady()
        }

        override fun isPlaying(): Boolean {
            return if (WebPlaybackBridge.isActive) WebPlaybackBridge.isPlaying else super.isPlaying()
        }

        override fun getDuration(): Long {
            if (!WebPlaybackBridge.isActive) return super.getDuration()
            val d = WebPlaybackBridge.durationMs
            return if (d > 0L) d else C.TIME_UNSET
        }

        override fun getCurrentPosition(): Long {
            return if (WebPlaybackBridge.isActive) WebPlaybackBridge.getEstimatedPositionMs()
            else super.getCurrentPosition()
        }

        override fun getBufferedPosition(): Long {
            return if (WebPlaybackBridge.isActive) WebPlaybackBridge.getEstimatedPositionMs()
            else super.getBufferedPosition()
        }

        override fun getMediaMetadata(): MediaMetadata {
            return if (WebPlaybackBridge.isActive) buildWebMetadata() else super.getMediaMetadata()
        }

        override fun getPlaylistMetadata(): MediaMetadata {
            return if (WebPlaybackBridge.isActive) buildWebMetadata() else super.getPlaylistMetadata()
        }

        override fun getCurrentMediaItemIndex(): Int {
            return if (WebPlaybackBridge.isActive) 0 else super.getCurrentMediaItemIndex()
        }

        override fun getCurrentPeriodIndex(): Int {
            return if (WebPlaybackBridge.isActive) 0 else super.getCurrentPeriodIndex()
        }

        override fun getCurrentTimeline(): Timeline {
            if (!WebPlaybackBridge.isActive) return super.getCurrentTimeline()
            val d = WebPlaybackBridge.durationMs
            val durUs = if (d > 0L) d * 1000L else C.TIME_UNSET
            return SinglePeriodTimeline(
                durUs,
                true,
                false,
                false,
                null,
                buildWebMediaItem()
            )
        }

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands().buildUpon()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                )
            if (WebPlaybackBridge.isActive) {
                base.addAll(
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_STOP,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_METADATA
                )
            }
            return base.build()
        }

        override fun play() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("PLAY")
            } else {
                super.play()
            }
        }

        override fun pause() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("PAUSE")
            } else {
                super.pause()
            }
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand(if (playWhenReady) "PLAY" else "PAUSE")
            } else {
                super.setPlayWhenReady(playWhenReady)
            }
        }

        override fun seekTo(positionMs: Long) {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchSeek(positionMs)
            } else {
                super.seekTo(positionMs)
            }
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchSeek(positionMs)
            } else {
                super.seekTo(mediaItemIndex, positionMs)
            }
        }

        override fun seekToPrevious() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("PREV")
            } else {
                super.seekToPrevious()
            }
        }

        override fun seekToPreviousMediaItem() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("PREV")
            } else {
                super.seekToPreviousMediaItem()
            }
        }

        override fun seekToNext() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("NEXT")
            } else {
                super.seekToNext()
            }
        }

        override fun seekToNextMediaItem() {
            if (WebPlaybackBridge.isActive) {
                WebPlaybackBridge.dispatchCommand("NEXT")
            } else {
                super.seekToNextMediaItem()
            }
        }

        override fun seekBack() {
            if (WebPlaybackBridge.isActive) {
                val target = (WebPlaybackBridge.getEstimatedPositionMs() - 10_000L).coerceAtLeast(0L)
                WebPlaybackBridge.dispatchSeek(target)
            } else {
                super.seekBack()
            }
        }

        override fun seekForward() {
            if (WebPlaybackBridge.isActive) {
                val target = WebPlaybackBridge.getEstimatedPositionMs() + 10_000L
                WebPlaybackBridge.dispatchSeek(target)
            } else {
                super.seekForward()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(YouTubeStreamResolver.VR_USER_AGENT)
            .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)

        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val defaultFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val mergingFactory = object : MediaSource.Factory by defaultFactory {
            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val ua = mediaItem.mediaMetadata.extras?.getString(EXTRA_USER_AGENT)
                    ?.takeIf { it.isNotBlank() } ?: YouTubeStreamResolver.VR_USER_AGENT
                val itemHttpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setDefaultRequestProperties(mapOf("Accept" to "*/*"))
                    .setConnectTimeoutMs(15_000)
                    .setReadTimeoutMs(20_000)
                    .setAllowCrossProtocolRedirects(true)
                val itemDataSourceFactory = DefaultDataSource.Factory(this@PlaybackService, itemHttpFactory)
                val itemDefaultFactory = DefaultMediaSourceFactory(itemDataSourceFactory)

                val primarySource = itemDefaultFactory.createMediaSource(mediaItem)
                val extraAudio = mediaItem.mediaMetadata.extras?.getString(EXTRA_AUDIO_URL)
                return if (!extraAudio.isNullOrBlank()) {
                    val audioSource = ProgressiveMediaSource.Factory(itemHttpFactory)
                        .createMediaSource(MediaItem.fromUri(extraAudio))
                    MergingMediaSource(true, primarySource, audioSource)
                } else {
                    primarySource
                }
            }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                20_000,
                60_000,
                800,
                1_500
            )
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mergingFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer = player
        val webAwarePlayer = WebAwarePlayer(player)

        WebPlaybackBridge.serviceListener = object : WebPlaybackBridge.ServiceListener {
            override fun onWebStateChanged() {
                mainHandler.post {
                    webAwarePlayer.notifyWebStateUpdated()
                }
            }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPending = PendingIntent.getActivity(
            this,
            101,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, webAwarePlayer)
            .setSessionActivity(sessionActivityPending)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: List<MediaItem>
                ): ListenableFuture<List<MediaItem>> {
                    val updated: List<MediaItem> = mediaItems.map { item ->
                        val reqUri = item.requestMetadata.mediaUri
                            ?: item.localConfiguration?.uri
                            ?: item.mediaId.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                        if (reqUri != null) {
                            item.buildUpon()
                                .setUri(reqUri)
                                .setRequestMetadata(
                                    item.requestMetadata.buildUpon().setMediaUri(reqUri).build()
                                )
                                .build()
                        } else {
                            item
                        }
                    }
                    return Futures.immediateFuture(updated)
                }

                override fun onPlaybackResumption(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    val currentItem = player.currentMediaItem
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val items = if (currentItem != null) listOf(currentItem) else emptyList()
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(items, 0, pos)
                    )
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        val active = (player != null && player.playWhenReady && player.mediaItemCount > 0) ||
            WebPlaybackBridge.isPlaying
        if (!active) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        WebPlaybackBridge.serviceListener = null
        mediaSession?.run {
            player.release()
            release()
        }
        exoPlayer = null
        mediaSession = null
        super.onDestroy()
    }
}
