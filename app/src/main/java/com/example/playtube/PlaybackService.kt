package com.example.playtube

import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class PlaybackService : MediaSessionService() {

    companion object {
        const val EXTRA_AUDIO_URL = "playtube_extra_audio_url"
        const val EXTRA_USER_AGENT = "playtube_extra_user_agent"
    }

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(YouTubeStreamResolver.VR_USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.youtube.com/",
                    "Origin" to "https://www.youtube.com"
                )
            )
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
                    .setDefaultRequestProperties(
                        mapOf(
                            "Referer" to "https://www.youtube.com/",
                            "Origin" to "https://www.youtube.com"
                        )
                    )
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
                1_500,
                3_000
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

        mediaSession = MediaSession.Builder(this, player)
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
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        exoPlayer = null
        mediaSession = null
        super.onDestroy()
    }
}
