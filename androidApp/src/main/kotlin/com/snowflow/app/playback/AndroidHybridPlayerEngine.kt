package com.snowflow.app.playback

import android.content.Context
import android.net.Uri
import com.snowflow.shared.domain.model.PlayableMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale

/** Native-first playback with a narrowly scoped libVLC compatibility path. */
class AndroidHybridPlayerEngine(context: Context) : PlayerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val nativeEngine = AndroidExoPlayerEngine(context)
    internal val compatibilityEngine = AndroidVlcPlayerEngine(context)
    private val mutableUsingCompatibilityEngine = MutableStateFlow(false)
    val usingCompatibilityEngine: StateFlow<Boolean> = mutableUsingCompatibilityEngine
    private var lastLoad: Triple<PlayableMedia, Long, Boolean>? = null
    private var compatibilityRecoveryAttempted = false
    private var requestedRepeatMode = PlayerRepeatMode.OFF
    private var requestedVideoEnabled = true
    private val active: PlayerController
        get() = if (mutableUsingCompatibilityEngine.value) compatibilityEngine else nativeEngine

    override val state: StateFlow<PlayerState> = combine(
        mutableUsingCompatibilityEngine,
        nativeEngine.state,
        compatibilityEngine.state,
    ) { compatibility, native, vlc -> if (compatibility) vlc else native }
        .stateIn(scope, SharingStarted.Eagerly, PlayerState())

    init {
        scope.launch {
            nativeEngine.state.collectLatest { nativeState ->
                val request = lastLoad
                val allAudioUnsupported = nativeState.tracksReady &&
                    nativeState.audioTracks.isNotEmpty() &&
                    nativeState.audioTracks.none(MediaTrack::isSupported)
                if (!mutableUsingCompatibilityEngine.value &&
                    !compatibilityRecoveryAttempted &&
                    (nativeState.status == PlaybackStatus.ERROR || allAudioUnsupported) &&
                    request != null
                ) {
                    compatibilityRecoveryAttempted = true
                    val (media, requestedPosition, autoplay) = request
                    compatibilityEngine.setRepeatMode(requestedRepeatMode)
                    compatibilityEngine.setVideoEnabled(requestedVideoEnabled)
                    compatibilityEngine.setPlaybackSpeed(nativeState.playbackSpeed)
                    mutableUsingCompatibilityEngine.value = true
                    compatibilityEngine.load(
                        media,
                        maxOf(nativeState.positionMs, requestedPosition),
                        autoplay,
                    )
                }
            }
        }
    }

    override fun load(media: PlayableMedia, startPositionMs: Long, autoplay: Boolean) {
        val compatibility = requiresCompatibilityEngine(media.uri)
        lastLoad = Triple(media, startPositionMs, autoplay)
        compatibilityRecoveryAttempted = compatibility
        mutableUsingCompatibilityEngine.value = compatibility
        if (compatibility) nativeEngine.pause() else compatibilityEngine.pause()
        active.setRepeatMode(requestedRepeatMode)
        active.setVideoEnabled(requestedVideoEnabled)
        active.load(media, startPositionMs, autoplay)
    }

    fun attachCompatibilityVideo(layout: VLCVideoLayout) = compatibilityEngine.attachVideoLayout(layout)
    fun detachCompatibilityVideo(layout: VLCVideoLayout) = compatibilityEngine.detachVideoLayout(layout)

    override fun play() = active.play()
    override fun pause() = active.pause()
    override fun togglePlayPause() = active.togglePlayPause()
    override fun seekTo(positionMs: Long) = active.seekTo(positionMs)
    override fun seekForward() = active.seekForward()
    override fun seekBackward() = active.seekBackward()
    override fun setSeekDurationMs(durationMs: Long) {
        nativeEngine.setSeekDurationMs(durationMs)
        compatibilityEngine.setSeekDurationMs(durationMs)
    }
    override fun setPlaybackSpeed(speed: Float) {
        nativeEngine.setPlaybackSpeed(speed)
        compatibilityEngine.setPlaybackSpeed(speed)
    }
    override fun setRepeatMode(mode: PlayerRepeatMode) {
        requestedRepeatMode = mode
        active.setRepeatMode(mode)
    }
    override fun setVideoEnabled(enabled: Boolean) {
        requestedVideoEnabled = enabled
        active.setVideoEnabled(enabled)
    }
    override fun selectAudioTrack(trackId: String) = active.selectAudioTrack(trackId)
    override fun selectSubtitleTrack(trackId: String?) = active.selectSubtitleTrack(trackId)
    override fun setControlsVisible(visible: Boolean) = active.setControlsVisible(visible)
    override fun retry() = active.retry()

    override fun release() {
        scope.cancel()
        nativeEngine.release()
        compatibilityEngine.release()
    }
}

private fun requiresCompatibilityEngine(uri: String): Boolean {
    val parsed = Uri.parse(uri)
    if (parsed.scheme?.lowercase(Locale.ROOT) in setOf(
            "rtsp", "rtsps", "rtmp", "rtmps", "rtp", "udp", "smb", "ftp", "sftp",
        )
    ) return true
    val extension = parsed.path
        ?.substringAfterLast('.', missingDelimiterValue = "")
        ?.lowercase(Locale.ROOT)
    return extension in setOf(
        "mkv", "webm", "avi", "divx", "flv", "wmv", "asf", "vob",
        "mpg", "mpeg", "mpegts", "mts", "m2ts", "ts", "ogv", "ogg",
        "oga", "opus", "flac", "mpd", "ism", "isml",
    )
}
