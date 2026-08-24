package com.snowflow.shared.data.repository

import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class InMemoryPlaybackHistoryRepositoryTest {
    @Test
    fun insertionAddsAndReplacingUpdatesWithoutDuplicating() = runTest {
        val repository = InMemoryPlaybackHistoryRepository()
        repository.upsert(media(title = "Original"))
        repository.upsert(media(title = "Updated"))

        assertEquals(1, repository.history.value.size)
        assertEquals("Updated", repository.history.value.single().title)
    }

    @Test
    fun progressUpdateCalculatesCompletionAndResortsHistory() = runTest {
        val repository = InMemoryPlaybackHistoryRepository(
            listOf(media(id = "first", playedAt = 20), media(id = "second", playedAt = 10)),
        )
        repository.updateProgress("second", positionMs = 50, durationMs = 100, playedAtEpochMs = 30)

        assertEquals("second", repository.history.value.first().id)
        assertEquals(0.5, repository.history.value.first().completionPercentage)
    }

    private fun media(
        id: String = "id",
        title: String = "Title",
        playedAt: Long = 0,
    ) = PlayableMedia(
        id = id,
        title = title,
        uri = "https://example.com/video.mp4",
        sourceType = SourceType.NETWORK,
        createdAtEpochMs = 0,
        lastPlayedAtEpochMs = playedAt,
    )
}
