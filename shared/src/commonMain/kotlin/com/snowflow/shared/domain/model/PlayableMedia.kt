package com.snowflow.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class PlayableMedia(
    val id: String,
    val title: String,
    val uri: String,
    val sourceType: SourceType,
    val durationMs: Long = 0,
    val lastPlaybackPositionMs: Long = 0,
    val thumbnailUri: String? = null,
    val createdAtEpochMs: Long,
    val lastPlayedAtEpochMs: Long = createdAtEpochMs,
    val completionPercentage: Double = 0.0,
    val details: MediaDetails = MediaDetails(),
)

