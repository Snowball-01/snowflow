package com.snowflow.app.ui.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snowflow.app.playback.AndroidHybridPlayerEngine
import com.snowflow.app.SnowFlowApplication
import com.snowflow.app.playback.PlaybackStatus
import com.snowflow.app.playback.PlayerRepeatMode
import com.snowflow.app.playback.PlayerState
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.repository.PlaybackHistoryRepository
import com.snowflow.shared.domain.repository.SettingsRepository
import com.snowflow.shared.domain.usecase.HistoryPolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class AbRepeatState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
)

class PlayerViewModel(
    application: Application,
    private val historyRepository: PlaybackHistoryRepository,
    private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {
    val engine: AndroidHybridPlayerEngine = (application as SnowFlowApplication).playerEngine
    val state: StateFlow<PlayerState> = engine.state
    val settings = settingsRepository.settings
    private val mutableSleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = mutableSleepTimerRemainingMs.asStateFlow()
    private val mutableAbRepeat = MutableStateFlow(AbRepeatState())
    val abRepeat: StateFlow<AbRepeatState> = mutableAbRepeat.asStateFlow()

    private var loadedMediaId: String? = null
    private var persistenceJob: Job? = null
    private var autoHideJob: Job? = null
    private var sleepTimerJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                engine.setSeekDurationMs(settings.seekDurationSeconds * 1_000L)
            }
        }
        viewModelScope.launch {
            state.map { playerState -> playerState.isPlaying }.distinctUntilChanged().collect { isPlaying ->
                if (isPlaying) scheduleAutoHide() else showControls()
            }
        }
        viewModelScope.launch {
            state.map { it.positionMs to it.status }.distinctUntilChanged().collect { (positionMs, status) ->
                val repeat = mutableAbRepeat.value
                val pointA = repeat.pointAMs
                val pointB = repeat.pointBMs
                if (status == PlaybackStatus.PLAYING && pointA != null && pointB != null && positionMs >= pointB) {
                    engine.seekTo(pointA)
                }
                if (status == PlaybackStatus.ENDED) persistCurrentProgress()
            }
        }
    }

    fun load(media: PlayableMedia) {
        if (loadedMediaId == media.id) return
        loadedMediaId = media.id
        val active = state.value
        if (active.media?.id == media.id && active.status !in setOf(PlaybackStatus.IDLE, PlaybackStatus.ERROR)) {
            startPersistence()
            return
        }
        val existing = historyRepository.history.value.firstOrNull { it.id == media.id }
        val selected = existing?.let { stored ->
            val duration = media.durationMs.takeIf { it > 0 } ?: stored.durationMs
            media.copy(
                durationMs = duration,
                lastPlaybackPositionMs = stored.lastPlaybackPositionMs,
                lastPlayedAtEpochMs = stored.lastPlayedAtEpochMs,
                completionPercentage = HistoryPolicy.completionPercentage(
                    stored.lastPlaybackPositionMs,
                    duration,
                ),
            )
        } ?: media
        val settings = settingsRepository.settings.value
        val now = System.currentTimeMillis()

        viewModelScope.launch {
            historyRepository.upsert(selected.copy(lastPlayedAtEpochMs = now))
        }
        engine.setSeekDurationMs(settings.seekDurationSeconds * 1_000L)
        engine.setPlaybackSpeed(settings.defaultPlaybackSpeed)
        engine.load(
            media = selected,
            startPositionMs = HistoryPolicy.resumePositionMs(selected, settings.resumePlayback),
        )
        engine.setPlaybackSpeed(settings.defaultPlaybackSpeed)
        startPersistence()
    }

    fun togglePlayPause() {
        engine.togglePlayPause()
        onUserInteraction()
    }

    fun seekTo(positionMs: Long) {
        engine.seekTo(positionMs)
        onUserInteraction()
    }

    fun seekForward() {
        engine.seekForward()
        onUserInteraction()
    }

    fun seekBackward() {
        engine.seekBackward()
        onUserInteraction()
    }

    fun setSpeed(speed: Float) {
        engine.setPlaybackSpeed(speed)
        viewModelScope.launch { settingsRepository.setDefaultPlaybackSpeed(speed) }
        onUserInteraction()
    }

    fun setRepeatMode(mode: PlayerRepeatMode) {
        engine.setRepeatMode(mode)
        onUserInteraction()
    }

    fun setVideoEnabled(enabled: Boolean) {
        engine.setVideoEnabled(enabled)
        onUserInteraction()
    }

    fun setBackgroundPlayback(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setBackgroundPlayback(enabled) }
        onUserInteraction()
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null) {
            mutableSleepTimerRemainingMs.value = null
            return
        }
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerJob = viewModelScope.launch {
            while (true) {
                val remaining = (endAt - System.currentTimeMillis()).coerceAtLeast(0)
                mutableSleepTimerRemainingMs.value = remaining
                if (remaining == 0L) {
                    engine.pause()
                    saveProgress()
                    mutableSleepTimerRemainingMs.value = null
                    break
                }
                delay(1_000L)
            }
        }
        onUserInteraction()
    }

    fun setAbPointA() {
        mutableAbRepeat.value = AbRepeatState(pointAMs = state.value.positionMs)
        onUserInteraction()
    }

    fun setAbPointB(): Boolean {
        val pointA = mutableAbRepeat.value.pointAMs ?: return false
        val pointB = state.value.positionMs
        if (pointB <= pointA + MIN_AB_REPEAT_GAP_MS) return false
        mutableAbRepeat.value = AbRepeatState(pointAMs = pointA, pointBMs = pointB)
        onUserInteraction()
        return true
    }

    fun clearAbRepeat() {
        mutableAbRepeat.value = AbRepeatState()
        onUserInteraction()
    }

    fun selectAudioTrack(trackId: String) {
        engine.selectAudioTrack(trackId)
        onUserInteraction()
    }

    fun selectSubtitleTrack(trackId: String?) {
        engine.selectSubtitleTrack(trackId)
        onUserInteraction()
    }

    fun toggleControls() {
        engine.setControlsVisible(!state.value.isControlsVisible)
        if (state.value.isControlsVisible) scheduleAutoHide() else autoHideJob?.cancel()
    }

    fun onUserInteraction() {
        showControls()
        if (state.value.isPlaying) scheduleAutoHide()
    }

    fun beginUserInteraction() {
        autoHideJob?.cancel()
        showControls()
    }

    fun endUserInteraction() {
        if (state.value.isPlaying) scheduleAutoHide()
    }

    fun setControlsVisible(visible: Boolean) {
        autoHideJob?.cancel()
        engine.setControlsVisible(visible)
        if (visible && state.value.isPlaying) scheduleAutoHide()
    }

    fun retry() = engine.retry()

    fun pauseAndSave() {
        engine.pause()
        saveProgress()
    }

    fun stopAndSave() {
        engine.pause()
        saveProgress()
    }

    fun saveProgress() {
        viewModelScope.launch { persistCurrentProgress() }
    }

    private fun startPersistence() {
        persistenceJob?.cancel()
        persistenceJob = viewModelScope.launch {
            while (true) {
                delay(PROGRESS_SAVE_INTERVAL_MS)
                persistCurrentProgress()
            }
        }
    }

    private suspend fun persistCurrentProgress() {
        val current = state.value
        val mediaId = current.media?.id ?: return
        historyRepository.updateProgress(
            mediaId = mediaId,
            positionMs = current.positionMs,
            durationMs = current.durationMs,
            playedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun showControls() {
        engine.setControlsVisible(true)
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        if (!settingsRepository.settings.value.autoHidePlayerControls) return
        autoHideJob = viewModelScope.launch {
            delay(CONTROLS_AUTO_HIDE_MS)
            if (state.value.isPlaying) engine.setControlsVisible(false)
        }
    }

    override fun onCleared() {
        // The Application-owned engine is intentionally retained for the
        // foreground playback service. It is reused if the Activity returns.
        saveProgress()
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val historyRepository: PlaybackHistoryRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = PlayerViewModel(
            application = application,
            historyRepository = historyRepository,
            settingsRepository = settingsRepository,
        ) as T
    }

    private companion object {
        const val CONTROLS_AUTO_HIDE_MS = 3_500L
        const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        const val MIN_AB_REPEAT_GAP_MS = 1_000L
    }
}
