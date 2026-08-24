package com.snowflow.shared.domain.usecase

import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveContinueWatching(
    repository: PlaybackHistoryRepository,
) {
    val items: Flow<List<PlayableMedia>> = repository.history.map(HistoryPolicy::continueWatching)
}

class ObserveRecentlyPlayed(
    repository: PlaybackHistoryRepository,
) {
    val items: Flow<List<PlayableMedia>> = repository.history.map(HistoryPolicy::recentlyPlayed)
}

