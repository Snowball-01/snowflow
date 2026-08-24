package com.snowflow.shared.domain.repository

import com.snowflow.shared.domain.model.PlayableMedia
import kotlinx.coroutines.flow.StateFlow

interface PlaybackHistoryRepository {
    val history: StateFlow<List<PlayableMedia>>

    suspend fun upsert(media: PlayableMedia)

    suspend fun updateProgress(
        mediaId: String,
        positionMs: Long,
        durationMs: Long,
        playedAtEpochMs: Long,
    )

    suspend fun remove(mediaId: String)
}

