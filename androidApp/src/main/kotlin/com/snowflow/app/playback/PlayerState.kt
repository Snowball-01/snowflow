package com.snowflow.app.playback

import com.snowflow.shared.domain.error.SnowFlowError
import com.snowflow.shared.domain.model.PlayableMedia

enum class PlaybackStatus {
    IDLE,
    LOADING,
    BUFFERING,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR,
}

enum class MediaTrackType {
    AUDIO,
    SUBTITLE,
}

enum class PlayerRepeatMode {
    OFF,
    ONE,
    ALL,
}

data class MediaTrack(
    val id: String,
    val type: MediaTrackType,
    val label: String,
    val details: String,
    val language: String?,
    val isSelected: Boolean,
    val isSupported: Boolean,
)

data class PlayerState(
    val media: PlayableMedia? = null,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val bufferedPositionMs: Long = 0,
    val playbackSpeed: Float = 1.0f,
    val repeatMode: PlayerRepeatMode = PlayerRepeatMode.OFF,
    val isVideoEnabled: Boolean = true,
    val error: SnowFlowError? = null,
    val isControlsVisible: Boolean = true,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val detectedVideoCodec: String? = null,
    val detectedAudioCodec: String? = null,
    val detectedFrameRate: Float? = null,
    val audioTracks: List<MediaTrack> = emptyList(),
    val subtitleTracks: List<MediaTrack> = emptyList(),
    val tracksReady: Boolean = false,
) {
    val isPlaying: Boolean get() = status == PlaybackStatus.PLAYING
    val isLoading: Boolean get() = status == PlaybackStatus.LOADING
    val isBuffering: Boolean get() = status == PlaybackStatus.BUFFERING
}
