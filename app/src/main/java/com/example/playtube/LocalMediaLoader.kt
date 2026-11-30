package com.example.playtube

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore

object LocalMediaLoader {

    private val excludedKeywords = listOf(
        "call",
        "recording",
        "recordings",
        "recorder",
        "voice_rec",
        "voicerecorder",
        "sound_recorder",
        "soundrecorder",
        "callrec",
        "call_rec",
        "acr",
        "cubeacr",
        "truecaller",
        "miui/sound_recorder",
        "coloros/recorder",
        "oppo/recorder",
        "samsung/voicerecorder",
        "oneplus/soundrecorder",
        "vivo/recorder",
        "xiaomi/sound_recorder"
    )

    private fun isExcludedRecording(
        titleOrName: String,
        folderOrArtist: String,
        relativePath: String? = null
    ): Boolean {
        val combined = listOfNotNull(
            titleOrName.lowercase(),
            folderOrArtist.lowercase(),
            relativePath?.lowercase()
        ).joinToString(" / ")

        if (excludedKeywords.any { combined.contains(it) }) {
            return true
        }

        val cleanName = titleOrName.trim().lowercase()
        return cleanName.startsWith("rec_") ||
            cleanName.startsWith("call_") ||
            cleanName.startsWith("voice_") ||
            cleanName.matches(Regex("^rec[-_ ]?\\d+.*")) ||
            cleanName.matches(Regex("^call[-_ ]?\\d+.*"))
    }

    fun loadVideos(context: Context): List<PlayItem> {
        val list = mutableListOf<PlayItem>()
        val hasRelPath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            if (hasRelPath) add(MediaStore.Video.Media.RELATIVE_PATH)
        }.toTypedArray()

        val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sort
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val relPathCol = if (hasRelPath) cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "Video"
                val folder = cursor.getString(bucketCol) ?: "Phone Video"
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null

                if (isExcludedRecording(name, folder, relPath)) continue

                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val durSec = cursor.getLong(durCol) / 1000L
                list.add(
                    PlayItem(
                        id = "vid_$id",
                        title = name.substringBeforeLast("."),
                        subtitle = folder,
                        durationText = OnlineApiClient.formatSeconds(durSec),
                        durationSec = durSec,
                        viewsText = "Offline Video",
                        thumbnailUrl = uri.toString(),
                        localUri = uri.toString(),
                        isOnline = false,
                        isSong = false
                    )
                )
            }
        }
        return list
    }

    fun loadSongs(context: Context): List<PlayItem> {
        val list = mutableListOf<PlayItem>()
        val hasRelPath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.DURATION)
            if (hasRelPath) add(MediaStore.Audio.Media.RELATIVE_PATH)
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.DURATION} >= 5000"
        val sort = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sort
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val displayCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val relPathCol = if (hasRelPath) cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val title = cursor.getString(titleCol) ?: "Audio"
                val displayName = if (displayCol >= 0) cursor.getString(displayCol).orEmpty() else ""
                val rawArtist = cursor.getString(artistCol)
                val artist = rawArtist?.takeIf { it != "<unknown>" } ?: "Local Music"
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null

                if (
                    isExcludedRecording(title, artist, relPath) ||
                    (displayName.isNotBlank() && isExcludedRecording(displayName, artist, relPath))
                ) {
                    continue
                }

                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                val durSec = cursor.getLong(durCol) / 1000L
                list.add(
                    PlayItem(
                        id = "aud_$id",
                        title = title,
                        subtitle = artist,
                        durationText = OnlineApiClient.formatSeconds(durSec),
                        durationSec = durSec,
                        viewsText = "Offline Song",
                        thumbnailUrl = null,
                        localUri = uri.toString(),
                        isOnline = false,
                        isSong = true
                    )
                )
            }
        }
        return list
    }
}
