package com.example.playtube

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

object HdVideoMuxer {

    private const val CHANNEL_ID = "playtube_hd_downloads"

    fun downloadAndMux(
        context: Context,
        videoUrl: String,
        audioUrl: String,
        rawTitle: String,
        qualityLabel: String,
        onFinished: (Boolean, String) -> Unit
    ) {
        val appCtx = context.applicationContext
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)

        val notifId = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        val safeName = rawTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .take(45)
            .trim()
            .ifEmpty { "PlayTube_HD" }
        val qTag = qualityLabel.replace(Regex("[^a-zA-Z0-9]"), "")
        val finalFileName = "${safeName}_${qTag}.mp4"

        val stamp = System.currentTimeMillis()
        val tempVideo = File(appCtx.cacheDir, "pt_v_$stamp.mp4")
        val tempAudio = File(appCtx.cacheDir, "pt_a_$stamp.m4a")
        val tempMuxed = File(appCtx.cacheDir, "pt_m_$stamp.mp4")

        try {
            updateProgress(appCtx, nm, notifId, finalFileName, "Downloading video track...", 5)
            downloadStreamToFile(videoUrl, tempVideo) { pct ->
                updateProgress(appCtx, nm, notifId, finalFileName, "Downloading video ($pct%)...", (pct * 0.55).toInt())
            }

            updateProgress(appCtx, nm, notifId, finalFileName, "Downloading audio track...", 60)
            downloadStreamToFile(audioUrl, tempAudio) { pct ->
                updateProgress(appCtx, nm, notifId, finalFileName, "Downloading audio ($pct%)...", 55 + (pct * 0.25).toInt())
            }

            updateProgress(appCtx, nm, notifId, finalFileName, "Muxing HD MP4 (Hardware)...", 85)
            muxMp4AndM4a(tempVideo, tempAudio, tempMuxed)

            updateProgress(appCtx, nm, notifId, finalFileName, "Saving to Downloads/PlayTube...", 96)
            saveToPublicDownloads(appCtx, tempMuxed, finalFileName)

            val doneNotif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle("Download Complete")
                .setContentText("Saved: Downloads/PlayTube/$finalFileName")
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, doneNotif)
            onFinished(true, "Saved: Downloads/PlayTube/$finalFileName")
        } catch (e: Exception) {
            val errNotif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle("Download Failed")
                .setContentText(e.message ?: "Muxing error")
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, errNotif)
            onFinished(false, e.message ?: "Muxing failed")
        } finally {
            tempVideo.delete()
            tempAudio.delete()
            tempMuxed.delete()
        }
    }

    private fun downloadStreamToFile(
        streamUrl: String,
        destFile: File,
        onPercent: (Int) -> Unit
    ) {
        val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", YouTubeStreamResolver.VR_USER_AGENT)
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw RuntimeException("HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastReportedPct = -1

            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct - lastReportedPct >= 5) {
                                lastReportedPct = pct
                                onPercent(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun muxMp4AndM4a(videoFile: File, audioFile: File, outputFile: File) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val vTrackIndex = findTrack(videoExtractor, "video/")
            val aTrackIndex = findTrack(audioExtractor, "audio/")
            if (vTrackIndex < 0 || aTrackIndex < 0) {
                throw RuntimeException("Invalid audio/video stream tracks")
            }

            videoExtractor.selectTrack(vTrackIndex)
            audioExtractor.selectTrack(aTrackIndex)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(vTrackIndex))
            val outAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(aTrackIndex))
            muxer.start()

            val buffer = ByteBuffer.allocate(1024 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            copySamples(videoExtractor, muxer, outVideoTrack, buffer, bufferInfo)
            copySamples(audioExtractor, muxer, outAudioTrack, buffer, bufferInfo)

            muxer.stop()
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            videoExtractor.release()
            audioExtractor.release()
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        var lastPts = -1L
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val pts = extractor.sampleTime
            if (pts >= lastPts) {
                lastPts = pts
                val exFlags = extractor.sampleFlags
                var codecFlags = 0
                if ((exFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = pts
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
            }
            extractor.advance()
        }
    }

    private fun saveToPublicDownloads(context: Context, sourceFile: File, fileName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PlayTube")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw RuntimeException("MediaStore insert failed")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "PlayTube"
            )
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, fileName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out)
                }
            }
        }
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "PlayTube HD Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateProgress(
        context: Context,
        nm: NotificationManager,
        notifId: Int,
        title: String,
        status: String,
        percent: Int
    ) {
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(status)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .build()
        nm.notify(notifId, notif)
    }
}
