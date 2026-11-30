package com.example.playtube

data class PlayItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val durationText: String,
    val durationSec: Long = 0L,
    val viewsText: String = "",
    val uploadedText: String = "",
    val thumbnailUrl: String?,
    val localUri: String?,
    val isOnline: Boolean,
    val isSong: Boolean
)

data class StreamCandidate(
    val videoUrl: String,
    val audioUrl: String,
    val sourceLabel: String
)

data class ResolvedStream(
    val candidates: List<StreamCandidate>,
    val title: String,
    val author: String,
    val thumbnailUrl: String?
)
