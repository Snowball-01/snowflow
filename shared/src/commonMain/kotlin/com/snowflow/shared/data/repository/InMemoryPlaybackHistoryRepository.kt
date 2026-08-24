package com.snowflow.shared.data.repository

import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import com.snowflow.shared.domain.usecase.HistoryPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryPlaybackHistoryRepository(
    initialItems: List<PlayableMedia> = emptyList(),
) : PlaybackHistoryRepository {
    private val mutex = Mutex()
    private val mutableHistory = MutableStateFlow(HistoryPolicy.recentlyPlayed(initialItems))

    override val history: StateFlow<List<PlayableMedia>> = mutableHistory.asStateFlow()

    override suspend fun upsert(media: PlayableMedia) {
        mutex.withLock {
            mutableHistory.value = HistoryPolicy.recentlyPlayed(
                mutableHistory.value.filterNot { it.id == media.id } + media,
            )
        }
    }

    override suspend fun updateProgress(
        mediaId: String,
        positionMs: Long,
        durationMs: Long,
        playedAtEpochMs: Long,
    ) {
        mutex.withLock {
            mutableHistory.value = HistoryPolicy.recentlyPlayed(
                mutableHistory.value.map { media ->
                    if (media.id != mediaId) {
                        media
                    } else {
                        media.copy(
                            durationMs = durationMs.coerceAtLeast(0),
                            lastPlaybackPositionMs = positionMs.coerceAtLeast(0),
                            lastPlayedAtEpochMs = playedAtEpochMs,
                            completionPercentage = HistoryPolicy.completionPercentage(positionMs, durationMs),
                        )
                    }
                },
            )
        }
    }

    override suspend fun remove(mediaId: String) {
        mutex.withLock {
            mutableHistory.value = mutableHistory.value.filterNot { it.id == mediaId }
        }
    }
}

