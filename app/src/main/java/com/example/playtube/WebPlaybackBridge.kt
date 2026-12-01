package com.example.playtube

object WebPlaybackBridge {

    interface ServiceListener {
        fun onWebStateChanged()
    }

    interface UiCommandHandler {
        fun onWebMediaCommand(command: String, seekPosMs: Long = 0L)
    }

    @Volatile var isActive: Boolean = false
    @Volatile var videoId: String = ""
    @Volatile var title: String = "PlayTube"
    @Volatile var artist: String = "YouTube"
    @Volatile var artworkUrl: String = ""
    @Volatile var isPlaying: Boolean = false
    @Volatile var positionMs: Long = 0L
    @Volatile var durationMs: Long = 0L
    @Volatile var lastUpdateElapsedMs: Long = 0L

    @Volatile var serviceListener: ServiceListener? = null
    @Volatile var uiCommandHandler: UiCommandHandler? = null

    fun startWebPlayback(
        id: String,
        videoTitle: String,
        channelName: String,
        thumbUrl: String?,
        durMs: Long
    ) {
        isActive = true
        videoId = id
        title = videoTitle.ifBlank { "PlayTube Video" }
        artist = channelName.ifBlank { "YouTube" }
        artworkUrl = thumbUrl?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        isPlaying = true
        positionMs = 0L
        durationMs = durMs.coerceAtLeast(0L)
        lastUpdateElapsedMs = android.os.SystemClock.elapsedRealtime()
        serviceListener?.onWebStateChanged()
    }

    fun updatePlaybackState(playing: Boolean, posMs: Long, durMs: Long) {
        if (!isActive) return
        val changed = (isPlaying != playing) ||
            (durMs > 0L && kotlin.math.abs(durationMs - durMs) > 1000L) ||
            (kotlin.math.abs(getEstimatedPositionMs() - posMs) > 1500L)
        isPlaying = playing
        positionMs = posMs.coerceAtLeast(0L)
        if (durMs > 0L) durationMs = durMs
        lastUpdateElapsedMs = android.os.SystemClock.elapsedRealtime()
        if (changed) {
            serviceListener?.onWebStateChanged()
        }
    }

    fun getEstimatedPositionMs(): Long {
        if (!isActive) return 0L
        if (!isPlaying) return positionMs
        val delta = (android.os.SystemClock.elapsedRealtime() - lastUpdateElapsedMs).coerceAtLeast(0L)
        val est = positionMs + delta
        return if (durationMs > 0L) est.coerceAtMost(durationMs) else est
    }

    fun stopWebPlayback() {
        if (!isActive) return
        isActive = false
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        serviceListener?.onWebStateChanged()
    }

    fun dispatchCommand(cmd: String) {
        uiCommandHandler?.onWebMediaCommand(cmd, 0L)
    }

    fun dispatchSeek(posMs: Long) {
        positionMs = posMs.coerceAtLeast(0L)
        lastUpdateElapsedMs = android.os.SystemClock.elapsedRealtime()
        serviceListener?.onWebStateChanged()
        uiCommandHandler?.onWebMediaCommand("SEEK", positionMs)
    }
}
