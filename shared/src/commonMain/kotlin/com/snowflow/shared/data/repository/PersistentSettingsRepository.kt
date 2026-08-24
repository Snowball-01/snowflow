package com.snowflow.shared.data.repository

import com.snowflow.shared.data.local.KeyValueStore
import com.snowflow.shared.domain.model.AppTheme
import com.snowflow.shared.domain.model.PlaybackSettings
import com.snowflow.shared.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

class PersistentSettingsRepository(
    private val store: KeyValueStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SettingsRepository {
    private val mutex = Mutex()
    private val mutableSettings = MutableStateFlow(readSettings())

    override val settings: StateFlow<PlaybackSettings> = mutableSettings.asStateFlow()

    override suspend fun setDefaultPlaybackSpeed(speed: Float) = update {
        require(speed in PlaybackSettings.SUPPORTED_SPEEDS)
        copy(defaultPlaybackSpeed = speed)
    }

    override suspend fun setResumePlayback(enabled: Boolean) = update {
        copy(resumePlayback = enabled)
    }

    override suspend fun setSeekDuration(seconds: Int) = update {
        require(seconds in PlaybackSettings.SUPPORTED_SEEK_DURATIONS)
        copy(seekDurationSeconds = seconds)
    }

    override suspend fun setAutoHidePlayerControls(enabled: Boolean) = update {
        copy(autoHidePlayerControls = enabled)
    }

    override suspend fun setBackgroundPlayback(enabled: Boolean) = update {
        copy(backgroundPlayback = enabled)
    }

    override suspend fun setTheme(theme: AppTheme) = update {
        copy(theme = theme)
    }

    private suspend fun update(transform: PlaybackSettings.() -> PlaybackSettings) {
        mutex.withLock {
            val updated = mutableSettings.value.transform()
            store.putString(SETTINGS_KEY, json.encodeToString(PlaybackSettings.serializer(), updated))
            mutableSettings.value = updated
        }
    }

    private fun readSettings(): PlaybackSettings = store.getString(SETTINGS_KEY)
        ?.let { encoded ->
            runCatching { json.decodeFromString(PlaybackSettings.serializer(), encoded) }.getOrNull()
        }
        ?: PlaybackSettings()

    private companion object {
        const val SETTINGS_KEY = "playback_settings"
    }
}
