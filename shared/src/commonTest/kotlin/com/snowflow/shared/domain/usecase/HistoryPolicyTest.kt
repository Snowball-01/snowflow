package com.snowflow.shared.domain.usecase

import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryPolicyTest {
    @Test
    fun completionPercentageIsCalculatedAndClamped() {
        assertEquals(0.5, HistoryPolicy.completionPercentage(50, 100))
        assertEquals(0.0, HistoryPolicy.completionPercentage(50, 0))
        assertEquals(1.0, HistoryPolicy.completionPercentage(150, 100))
    }

    @Test
    fun unfinishedMediaResumes() {
        val media = media(position = 40, duration = 100)
        assertEquals(40, HistoryPolicy.resumePositionMs(media, resumeEnabled = true))
    }

    @Test
    fun mediaAtNinetyFivePercentStartsFromBeginning() {
        val media = media(position = 95, duration = 100)
        assertEquals(0, HistoryPolicy.resumePositionMs(media, resumeEnabled = true))
    }

    @Test
    fun disabledResumeStartsFromBeginning() {
        val media = media(position = 40, duration = 100)
        assertEquals(0, HistoryPolicy.resumePositionMs(media, resumeEnabled = false))
    }

    @Test
    fun continueWatchingContainsOnlyStartedUnfinishedItems() {
        val items = listOf(
            media(id = "unstarted", position = 0, duration = 100),
            media(id = "watching", position = 45, duration = 100),
            media(id = "complete", position = 95, duration = 100),
        )
        assertEquals(listOf("watching"), HistoryPolicy.continueWatching(items).map { it.id })
    }

    @Test
    fun recentlyPlayedIsSortedNewestFirst() {
        val items = listOf(media(id = "old", playedAt = 10), media(id = "new", playedAt = 20))
        assertEquals(listOf("new", "old"), HistoryPolicy.recentlyPlayed(items).map { it.id })
    }

    private fun media(
        id: String = "media",
        position: Long = 0,
        duration: Long = 100,
        playedAt: Long = 0,
    ) = PlayableMedia(
        id = id,
        title = id,
        uri = "https://example.com/$id.mp4",
        sourceType = SourceType.NETWORK,
        durationMs = duration,
        lastPlaybackPositionMs = position,
        createdAtEpochMs = 0,
        lastPlayedAtEpochMs = playedAt,
    )
}

