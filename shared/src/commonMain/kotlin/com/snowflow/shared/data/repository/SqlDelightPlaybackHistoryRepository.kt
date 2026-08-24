package com.snowflow.shared.data.repository

import com.snowflow.shared.data.local.Media_history
import com.snowflow.shared.data.local.SnowFlowDatabase
import com.snowflow.shared.domain.model.MediaDetails
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import com.snowflow.shared.domain.usecase.HistoryPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SqlDelightPlaybackHistoryRepository(
    private val database: SnowFlowDatabase,
) : PlaybackHistoryRepository {
    private val mutex = Mutex()
    private val mutableHistory = MutableStateFlow(readAll())

    override val history: StateFlow<List<PlayableMedia>> = mutableHistory.asStateFlow()

    override suspend fun upsert(media: PlayableMedia) {
        mutex.withLock {
            database.mediaHistoryQueries.upsert(
                id = media.id,
                title = media.title,
                uri = media.uri,
                source_type = media.sourceType.name,
                duration_ms = media.durationMs,
                last_playback_position_ms = media.lastPlaybackPositionMs,
                thumbnail_uri = media.thumbnailUri,
                created_at_epoch_ms = media.createdAtEpochMs,
                last_played_at_epoch_ms = media.lastPlayedAtEpochMs,
                completion_percentage = media.completionPercentage,
                resolution = media.details.resolution,
                video_codec = media.details.videoCodec,
                audio_codec = media.details.audioCodec,
                frame_rate = media.details.frameRate,
                file_size_bytes = media.details.fileSizeBytes,
            )
            refresh()
        }
    }

    override suspend fun updateProgress(
        mediaId: String,
        positionMs: Long,
        durationMs: Long,
        playedAtEpochMs: Long,
    ) {
        mutex.withLock {
            val existing = database.mediaHistoryQueries.selectById(mediaId).executeAsOneOrNull()
                ?: return
            val safePosition = positionMs.coerceAtLeast(0)
            val safeDuration = durationMs.coerceAtLeast(0)
            database.mediaHistoryQueries.upsert(
                id = existing.id,
                title = existing.title,
                uri = existing.uri,
                source_type = existing.source_type,
                duration_ms = safeDuration,
                last_playback_position_ms = safePosition,
                thumbnail_uri = existing.thumbnail_uri,
                created_at_epoch_ms = existing.created_at_epoch_ms,
                last_played_at_epoch_ms = playedAtEpochMs,
                completion_percentage = HistoryPolicy.completionPercentage(safePosition, safeDuration),
                resolution = existing.resolution,
                video_codec = existing.video_codec,
                audio_codec = existing.audio_codec,
                frame_rate = existing.frame_rate,
                file_size_bytes = existing.file_size_bytes,
            )
            refresh()
        }
    }

    override suspend fun remove(mediaId: String) {
        mutex.withLock {
            database.mediaHistoryQueries.deleteById(mediaId)
            refresh()
        }
    }

    private fun refresh() {
        mutableHistory.value = readAll()
    }

    private fun readAll(): List<PlayableMedia> =
        database.mediaHistoryQueries.selectAll().executeAsList().map { row -> row.toDomain() }

    private fun Media_history.toDomain() = PlayableMedia(
        id = id,
        title = title,
        uri = uri,
        sourceType = runCatching { SourceType.valueOf(source_type) }.getOrDefault(SourceType.LOCAL),
        durationMs = duration_ms,
        lastPlaybackPositionMs = last_playback_position_ms,
        thumbnailUri = thumbnail_uri,
        createdAtEpochMs = created_at_epoch_ms,
        lastPlayedAtEpochMs = last_played_at_epoch_ms,
        completionPercentage = completion_percentage,
        details = MediaDetails(
            resolution = resolution,
            videoCodec = video_codec,
            audioCodec = audio_codec,
            frameRate = frame_rate,
            fileSizeBytes = file_size_bytes,
        ),
    )
}
