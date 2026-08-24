package com.snowflow.shared.presentation

import com.snowflow.shared.di.SnowFlowComponent
import com.snowflow.shared.domain.model.AppTheme
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.PlaybackSettings
import com.snowflow.shared.domain.usecase.HistoryPolicy
import com.snowflow.shared.util.UrlValidationResult
import com.snowflow.shared.util.UrlValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class LibrarySnapshot(
    val continueWatching: List<PlayableMedia>,
    val recentlyPlayed: List<PlayableMedia>,
)

class ObservationToken internal constructor(private val job: Job) {
    fun close() = job.cancel()
}

class SnowFlowFacade(
    private val component: SnowFlowComponent,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val currentSettings: PlaybackSettings
        get() = component.settingsRepository.settings.value

    fun observeLibrary(onChange: (LibrarySnapshot) -> Unit): ObservationToken {
        val job = scope.launch {
            component.historyRepository.history.collectLatest { history ->
                onChange(
                    LibrarySnapshot(
                        continueWatching = HistoryPolicy.continueWatching(history),
                        recentlyPlayed = HistoryPolicy.recentlyPlayed(history),
                    ),
                )
            }
        }
        return ObservationToken(job)
    }

    fun observeSettings(onChange: (PlaybackSettings) -> Unit): ObservationToken {
        val job = scope.launch {
            component.settingsRepository.settings.collectLatest(onChange)
        }
        return ObservationToken(job)
    }

    fun validatedNetworkUrl(value: String): String? =
        (UrlValidator.validate(value) as? UrlValidationResult.Valid)?.normalizedUrl

    fun resumePositionMs(media: PlayableMedia): Long = HistoryPolicy.resumePositionMs(
        media = media,
        resumeEnabled = currentSettings.resumePlayback,
    )

    fun record(media: PlayableMedia) {
        scope.launch { component.historyRepository.upsert(media) }
    }

    fun remove(mediaId: String) {
        scope.launch { component.historyRepository.remove(mediaId) }
    }

    fun updateProgress(mediaId: String, positionMs: Long, durationMs: Long, playedAtEpochMs: Long) {
        scope.launch {
            component.historyRepository.updateProgress(mediaId, positionMs, durationMs, playedAtEpochMs)
        }
    }

    fun setDefaultPlaybackSpeed(speed: Float) {
        scope.launch { component.settingsRepository.setDefaultPlaybackSpeed(speed) }
    }

    fun setResumePlayback(enabled: Boolean) {
        scope.launch { component.settingsRepository.setResumePlayback(enabled) }
    }

    fun setSeekDuration(seconds: Int) {
        scope.launch { component.settingsRepository.setSeekDuration(seconds) }
    }

    fun setAutoHidePlayerControls(enabled: Boolean) {
        scope.launch { component.settingsRepository.setAutoHidePlayerControls(enabled) }
    }

    fun setBackgroundPlayback(enabled: Boolean) {
        scope.launch { component.settingsRepository.setBackgroundPlayback(enabled) }
    }

    fun setTheme(theme: AppTheme) {
        scope.launch { component.settingsRepository.setTheme(theme) }
    }

    fun close() = scope.cancel()
}
