package com.snowflow.app.playback

import com.snowflow.shared.domain.model.PlayableMedia
import kotlinx.coroutines.flow.StateFlow

interface PlayerController {
    val state: StateFlow<PlayerState>

    fun load(media: PlayableMedia, startPositionMs: Long = 0, autoplay: Boolean = true)
    fun play()
    fun pause()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun seekForward()
    fun seekBackward()
    fun setSeekDurationMs(durationMs: Long)
    fun setPlaybackSpeed(speed: Float)
    fun setRepeatMode(mode: PlayerRepeatMode)
    fun setVideoEnabled(enabled: Boolean)
    fun selectAudioTrack(trackId: String)
    fun selectSubtitleTrack(trackId: String?)
    fun setControlsVisible(visible: Boolean)
    fun retry()
    fun release()
}
