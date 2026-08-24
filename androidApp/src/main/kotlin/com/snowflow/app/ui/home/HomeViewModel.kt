package com.snowflow.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import com.snowflow.shared.domain.usecase.HistoryPolicy
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val continueWatching: List<PlayableMedia> = emptyList(),
    val recentlyPlayed: List<PlayableMedia> = emptyList(),
)

class HomeViewModel(
    historyRepository: PlaybackHistoryRepository,
) : ViewModel() {
    val state: StateFlow<HomeUiState> = historyRepository.history
        .map { history ->
            HomeUiState(
                continueWatching = HistoryPolicy.continueWatching(history).take(10),
                recentlyPlayed = HistoryPolicy.recentlyPlayed(history).take(20),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    class Factory(
        private val repository: PlaybackHistoryRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(repository) as T
    }
}

