package com.snowflow.shared.domain.usecase

import com.snowflow.shared.domain.model.PlayableMedia

object HistoryPolicy {
    const val DEFAULT_COMPLETION_THRESHOLD = 0.95

    fun completionPercentage(positionMs: Long, durationMs: Long): Double {
        if (durationMs <= 0) return 0.0
        return (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
    }

    fun resumePositionMs(
        media: PlayableMedia,
        resumeEnabled: Boolean,
        completionThreshold: Double = DEFAULT_COMPLETION_THRESHOLD,
    ): Long {
        if (!resumeEnabled || media.lastPlaybackPositionMs <= 0) return 0
        val completion = completionPercentage(media.lastPlaybackPositionMs, media.durationMs)
        return if (media.durationMs > 0 && completion >= completionThreshold) {
            0
        } else {
            media.lastPlaybackPositionMs
        }
    }

    fun continueWatching(
        history: List<PlayableMedia>,
        completionThreshold: Double = DEFAULT_COMPLETION_THRESHOLD,
    ): List<PlayableMedia> = history
        .asSequence()
        .filter { it.durationMs > 0 && it.lastPlaybackPositionMs > 0 }
        .filter {
            completionPercentage(it.lastPlaybackPositionMs, it.durationMs) < completionThreshold
        }
        .sortedByDescending(PlayableMedia::lastPlayedAtEpochMs)
        .toList()

    fun recentlyPlayed(history: List<PlayableMedia>): List<PlayableMedia> =
        history.sortedByDescending(PlayableMedia::lastPlayedAtEpochMs)
}

