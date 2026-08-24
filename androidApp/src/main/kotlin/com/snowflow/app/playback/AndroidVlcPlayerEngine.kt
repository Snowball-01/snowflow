package com.snowflow.app.playback

import android.content.Context
import android.net.Uri
import android.util.Log
import com.snowflow.shared.domain.error.SnowFlowError
import com.snowflow.shared.domain.model.PlayableMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Compatibility player used only when the platform-native codec stack cannot
 * decode a source. libVLC is LGPL and supplies software audio decoders for
 * formats such as E-AC-3 while retaining hardware video decoding where safe.
 */
class AndroidVlcPlayerEngine(context: Context) : PlayerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PlayerState())
    private val libVlc = LibVLC(
        context.applicationContext,
        arrayListOf(
            "--audio-time-stretch",
            "--network-caching=$NETWORK_CACHE_MS",
            "--file-caching=$FILE_CACHE_MS",
            "--http-reconnect",
            "--no-drop-late-frames",
        ),
    )
    private val mediaPlayer = MediaPlayer(libVlc)
    private var seekDurationMs = DEFAULT_SEEK_MS
    private var pendingStartPositionMs = 0L
    private var pendingAutoplay = true
    private var initialStartApplied = false
    private var lastLoad: Triple<PlayableMedia, Long, Boolean>? = null
    private var repeatMode = PlayerRepeatMode.OFF
    private var attachedLayout: VLCVideoLayout? = null
    private var defaultAudioSelectionApplied = false

    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()

    init {
        mediaPlayer.setEventListener(::onPlayerEvent)
        scope.launch {
            while (isActive) {
                synchronizeProgress()
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    fun attachVideoLayout(layout: VLCVideoLayout) {
        if (attachedLayout === layout) return
        if (attachedLayout != null) mediaPlayer.detachViews()
        attachedLayout = layout
        mediaPlayer.attachViews(layout, null, true, false)
    }

    fun detachVideoLayout(layout: VLCVideoLayout) {
        if (attachedLayout !== layout) return
        mediaPlayer.detachViews()
        attachedLayout = null
    }

    override fun load(media: PlayableMedia, startPositionMs: Long, autoplay: Boolean) {
        pendingStartPositionMs = startPositionMs.coerceAtLeast(0)
        pendingAutoplay = autoplay
        initialStartApplied = false
        defaultAudioSelectionApplied = false
        lastLoad = Triple(media, pendingStartPositionMs, autoplay)
        mutableState.value = PlayerState(
            media = media,
            status = PlaybackStatus.LOADING,
            positionMs = pendingStartPositionMs,
            playbackSpeed = state.value.playbackSpeed,
            repeatMode = repeatMode,
            isVideoEnabled = state.value.isVideoEnabled,
        )

        val source = Media(libVlc, Uri.parse(media.uri)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=$NETWORK_CACHE_MS")
            addOption(":file-caching=$FILE_CACHE_MS")
            addOption(":http-reconnect")
        }
        mediaPlayer.media = source
        source.release()
        if (autoplay) mediaPlayer.play()
    }

    override fun play() {
        if (state.value.status == PlaybackStatus.ENDED) {
            mediaPlayer.time = 0
            mutableState.value = state.value.copy(positionMs = 0, status = PlaybackStatus.PAUSED)
        }
        pendingAutoplay = true
        mediaPlayer.play()
    }

    override fun pause() {
        pendingAutoplay = false
        mediaPlayer.pause()
        mutableState.value = state.value.copy(status = PlaybackStatus.PAUSED)
    }

    override fun togglePlayPause() = if (mediaPlayer.isPlaying) pause() else play()

    override fun seekTo(positionMs: Long) {
        val duration = mediaPlayer.length.takeIf { it > 0 } ?: Long.MAX_VALUE
        val bounded = positionMs.coerceIn(0, duration)
        mediaPlayer.time = bounded
        mutableState.value = state.value.copy(positionMs = bounded)
    }

    override fun seekForward() = seekTo(mediaPlayer.time + seekDurationMs)

    override fun seekBackward() = seekTo(mediaPlayer.time - seekDurationMs)

    override fun setSeekDurationMs(durationMs: Long) {
        seekDurationMs = durationMs.coerceAtLeast(1_000)
    }

    override fun setPlaybackSpeed(speed: Float) {
        mediaPlayer.rate = speed
        mutableState.value = state.value.copy(playbackSpeed = speed)
    }

    override fun setRepeatMode(mode: PlayerRepeatMode) {
        repeatMode = mode
        mutableState.value = state.value.copy(repeatMode = mode)
    }

    override fun setVideoEnabled(enabled: Boolean) {
        mutableState.value = state.value.copy(isVideoEnabled = enabled)
    }

    override fun selectAudioTrack(trackId: String) {
        trackId.removePrefix(AUDIO_TRACK_PREFIX).toIntOrNull()?.let(mediaPlayer::setAudioTrack)
        synchronizeTracks()
    }

    override fun selectSubtitleTrack(trackId: String?) {
        val id = trackId?.removePrefix(SUBTITLE_TRACK_PREFIX)?.toIntOrNull() ?: -1
        mediaPlayer.setSpuTrack(id)
        synchronizeTracks()
    }

    override fun setControlsVisible(visible: Boolean) {
        mutableState.value = state.value.copy(isControlsVisible = visible)
    }

    override fun retry() {
        lastLoad?.let { (media, position, autoplay) ->
            load(media, state.value.positionMs.takeIf { it > 0 } ?: position, autoplay)
        }
    }

    override fun release() {
        scope.cancel()
        runCatching { mediaPlayer.detachViews() }
        mediaPlayer.stop()
        mediaPlayer.release()
        libVlc.release()
    }

    private fun onPlayerEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Opening -> updateStatus(PlaybackStatus.LOADING)
            MediaPlayer.Event.Buffering -> {
                if (event.buffering < 100f) updateStatus(PlaybackStatus.BUFFERING)
            }
            MediaPlayer.Event.Playing -> {
                applyInitialStartIfNeeded()
                updateStatus(PlaybackStatus.PLAYING)
                synchronizeTracks()
            }
            MediaPlayer.Event.Paused -> updateStatus(PlaybackStatus.PAUSED)
            MediaPlayer.Event.Stopped -> updateStatus(PlaybackStatus.PAUSED)
            MediaPlayer.Event.EndReached -> {
                if (repeatMode == PlayerRepeatMode.OFF) {
                    updateStatus(PlaybackStatus.ENDED)
                } else {
                    mediaPlayer.time = 0
                    mediaPlayer.play()
                }
            }
            MediaPlayer.Event.EncounteredError -> {
                Log.e(TAG, "libVLC could not play ${state.value.media?.uri}")
                mutableState.value = state.value.copy(
                    status = PlaybackStatus.ERROR,
                    error = SnowFlowError.PlaybackError,
                )
            }
            MediaPlayer.Event.LengthChanged,
            MediaPlayer.Event.TimeChanged,
            -> synchronizeProgress()
            MediaPlayer.Event.ESAdded,
            MediaPlayer.Event.ESDeleted,
            MediaPlayer.Event.ESSelected,
            -> synchronizeTracks()
        }
    }

    private fun applyInitialStartIfNeeded() {
        if (initialStartApplied) return
        initialStartApplied = true
        if (pendingStartPositionMs > 0) mediaPlayer.time = pendingStartPositionMs
        mediaPlayer.rate = state.value.playbackSpeed
        if (!pendingAutoplay) mediaPlayer.pause()
    }

    private fun updateStatus(status: PlaybackStatus) {
        if (state.value.status == PlaybackStatus.ERROR) return
        mutableState.value = state.value.copy(status = status, error = null)
    }

    private fun synchronizeProgress() {
        val position = mediaPlayer.time.coerceAtLeast(0)
        val duration = mediaPlayer.length.coerceAtLeast(0)
        mutableState.value = state.value.copy(
            positionMs = position,
            durationMs = duration,
            bufferedPositionMs = if (duration > 0) {
                maxOf(position, (mediaPlayer.position * duration).toLong())
            } else {
                position
            },
            playbackSpeed = mediaPlayer.rate.takeIf { it > 0 } ?: state.value.playbackSpeed,
        )
    }

    private fun synchronizeTracks() {
        val audioDescriptions = mediaPlayer.audioTracks
            ?.filter { it.id >= 0 }
            .orEmpty()
        if (!defaultAudioSelectionApplied && mediaPlayer.audioTrack < 0 && audioDescriptions.isNotEmpty()) {
            defaultAudioSelectionApplied = mediaPlayer.setAudioTrack(audioDescriptions.first().id)
        }
        val audio = audioDescriptions.map { track ->
            MediaTrack(
                id = "$AUDIO_TRACK_PREFIX${track.id}",
                type = MediaTrackType.AUDIO,
                label = track.name?.takeIf(String::isNotBlank) ?: "Audio ${track.id}",
                details = "Embedded audio · software decoding available",
                language = null,
                isSelected = mediaPlayer.audioTrack == track.id,
                isSupported = true,
            )
        }
        val subtitles = mediaPlayer.spuTracks?.filter { it.id >= 0 }?.map { track ->
            MediaTrack(
                id = "$SUBTITLE_TRACK_PREFIX${track.id}",
                type = MediaTrackType.SUBTITLE,
                label = track.name?.takeIf(String::isNotBlank) ?: "Subtitle ${track.id}",
                details = "Embedded subtitle",
                language = null,
                isSelected = mediaPlayer.spuTrack == track.id,
                isSupported = true,
            )
        }.orEmpty()
        mutableState.value = state.value.copy(
            audioTracks = audio,
            subtitleTracks = subtitles,
            tracksReady = audio.isNotEmpty() || subtitles.isNotEmpty(),
        )
    }

    private companion object {
        const val TAG = "SnowPlayVLC"
        const val AUDIO_TRACK_PREFIX = "vlc-audio:"
        const val SUBTITLE_TRACK_PREFIX = "vlc-subtitle:"
        const val DEFAULT_SEEK_MS = 10_000L
        const val PROGRESS_INTERVAL_MS = 500L
        const val NETWORK_CACHE_MS = 2_000
        const val FILE_CACHE_MS = 500
    }
}
