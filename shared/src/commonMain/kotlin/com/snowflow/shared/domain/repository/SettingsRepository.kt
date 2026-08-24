package com.snowflow.shared.domain.repository

import com.snowflow.shared.domain.model.AppTheme
import com.snowflow.shared.domain.model.PlaybackSettings
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val settings: StateFlow<PlaybackSettings>

    suspend fun setDefaultPlaybackSpeed(speed: Float)
    suspend fun setResumePlayback(enabled: Boolean)
    suspend fun setSeekDuration(seconds: Int)
    suspend fun setAutoHidePlayerControls(enabled: Boolean)
    suspend fun setBackgroundPlayback(enabled: Boolean)
    suspend fun setTheme(theme: AppTheme)
}
