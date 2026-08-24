package com.snowflow.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snowflow.shared.domain.model.AppTheme
import com.snowflow.shared.domain.model.PlaybackSettings
import com.snowflow.shared.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: SettingsRepository,
) : ViewModel() {
    val settings: StateFlow<PlaybackSettings> = repository.settings

    fun setSpeed(speed: Float) = viewModelScope.launch {
        repository.setDefaultPlaybackSpeed(speed)
    }

    fun setResume(enabled: Boolean) = viewModelScope.launch {
        repository.setResumePlayback(enabled)
    }

    fun setSeekDuration(seconds: Int) = viewModelScope.launch {
        repository.setSeekDuration(seconds)
    }

    fun setAutoHide(enabled: Boolean) = viewModelScope.launch {
        repository.setAutoHidePlayerControls(enabled)
    }

    fun setBackgroundPlayback(enabled: Boolean) = viewModelScope.launch {
        repository.setBackgroundPlayback(enabled)
    }

    fun setTheme(theme: AppTheme) = viewModelScope.launch {
        repository.setTheme(theme)
    }

    class Factory(private val repository: SettingsRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(repository) as T
    }
}
