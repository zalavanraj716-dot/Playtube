package com.example.playtube

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore

object LocalMediaLoader {

    fun loadVideos(context: Context): List<PlayItem> {
        val list = mutableListOf<PlayItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )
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

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val name = cursor.getString(nameCol) ?: "Video"
                val durSec = cursor.getLong(durCol) / 1000L
                val folder = cursor.getString(bucketCol) ?: "Phone Video"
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
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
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
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                val title = cursor.getString(titleCol) ?: "Audio"
                val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Local Music"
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
