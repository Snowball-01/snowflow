package com.snowflow.app.playback

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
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
import java.util.Locale

@OptIn(UnstableApi::class)
class AndroidExoPlayerEngine(context: Context) : PlayerController {
    private val appContext = context.applicationContext
    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(NETWORK_CONNECT_TIMEOUT_MS)
        .setReadTimeoutMs(NETWORK_READ_TIMEOUT_MS)
        .setUserAgent(USER_AGENT)
        .setDefaultRequestProperties(
            mapOf(
                "Accept" to "video/*,audio/*,application/vnd.apple.mpegurl,application/dash+xml,*/*;q=0.8",
                "Accept-Encoding" to "identity",
            ),
        )
    private val dataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
    private val extractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
    private val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
    private val isEmulator = Build.FINGERPRINT.startsWith("generic") ||
        Build.FINGERPRINT.contains("emulator") ||
        Build.MODEL.contains("Emulator") ||
        Build.MODEL.contains("sdk_gphone")
    private val renderersFactory = DefaultRenderersFactory(appContext)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        .apply {
            if (isEmulator) {
                // Goldfish's hardware AVC decoder can stop producing frames
                // after a mid-stream flush. Prefer the platform software codec
                // only on emulators; real devices retain hardware acceleration.
                forceDisableMediaCodecAsynchronousQueueing()
                setMediaCodecSelector { mimeType, secure, tunneling ->
                    MediaCodecSelector.DEFAULT
                        .getDecoderInfos(mimeType, secure, tunneling)
                        .sortedByDescending { it.softwareOnly }
                }
            }
        }
    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            MIN_BUFFER_MS,
            MAX_BUFFER_MS,
            BUFFER_FOR_PLAYBACK_MS,
            BUFFER_AFTER_REBUFFER_MS,
        )
        .build()

    internal val outputPlayer: ExoPlayer = ExoPlayer.Builder(appContext, renderersFactory)
        .setMediaSourceFactory(mediaSourceFactory)
        .setLoadControl(loadControl)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PlayerState())
    private var seekDurationMs = DEFAULT_SEEK_MS
    private var pendingStartPositionMs = 0L
    private var pendingAutoplay = true
    private var awaitingInitialReady = false
    private var bufferingStartedAtMs = 0L
    private var bufferingWarningLogged = false
    private var lastLoad: Triple<PlayableMedia, Long, Boolean>? = null

    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()

    init {
        outputPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && awaitingInitialReady) {
                    applyPendingStart()
                }
                if (playbackState == Player.STATE_BUFFERING) {
                    if (bufferingStartedAtMs == 0L) bufferingStartedAtMs = SystemClock.elapsedRealtime()
                } else {
                    bufferingStartedAtMs = 0L
                    bufferingWarningLogged = false
                }
                syncState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) = syncState()

            override fun onTracksChanged(tracks: Tracks) = syncTracks(tracks)

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Media3 playback failed (${error.errorCodeName})", error)
                mutableState.value = mutableState.value.copy(
                    status = PlaybackStatus.ERROR,
                    error = mapError(error),
                )
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                mutableState.value = mutableState.value.copy(
                    videoWidth = videoSize.width,
                    videoHeight = videoSize.height,
                )
            }
        })

        scope.launch {
            while (isActive) {
                syncProgress()
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    override fun load(media: PlayableMedia, startPositionMs: Long, autoplay: Boolean) {
        val previousState = state.value
        outputPlayer.trackSelectionParameters = outputPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !previousState.isVideoEnabled)
            .build()
        mutableState.value = PlayerState(
            media = media,
            status = PlaybackStatus.LOADING,
            positionMs = startPositionMs,
            playbackSpeed = previousState.playbackSpeed,
            repeatMode = previousState.repeatMode,
            isVideoEnabled = previousState.isVideoEnabled,
        )
        pendingStartPositionMs = startPositionMs.coerceAtLeast(0)
        pendingAutoplay = autoplay
        awaitingInitialReady = true
        bufferingStartedAtMs = 0L
        bufferingWarningLogged = false
        lastLoad = Triple(media, pendingStartPositionMs, autoplay)
        val mediaItem = MediaItem.Builder()
            .setUri(media.uri)
            .apply { inferredStreamingMimeType(media.uri)?.let(::setMimeType) }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(media.title).build())
            .build()
        // Preparing at a persisted mid-file offset can leave some platform
        // extractors waiting indefinitely. Open the source first, then resume
        // after Media3 has parsed the timeline and initialized its decoders.
        outputPlayer.playWhenReady = false
        outputPlayer.setMediaItem(mediaItem, true)
        outputPlayer.prepare()
    }

    override fun play() {
        if (outputPlayer.playbackState == Player.STATE_ENDED) {
            outputPlayer.seekTo(0)
        }
        outputPlayer.play()
        syncState()
    }

    override fun pause() {
        outputPlayer.pause()
        syncState()
    }

    override fun togglePlayPause() {
        if (outputPlayer.isPlaying) pause() else play()
    }

    override fun seekTo(positionMs: Long) {
        val duration = outputPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        outputPlayer.seekTo(positionMs.coerceIn(0, duration))
        syncProgress()
    }

    override fun seekForward() = seekTo(outputPlayer.currentPosition + seekDurationMs)

    override fun seekBackward() = seekTo(outputPlayer.currentPosition - seekDurationMs)

    override fun setSeekDurationMs(durationMs: Long) {
        seekDurationMs = durationMs.coerceAtLeast(1_000)
    }

    override fun setPlaybackSpeed(speed: Float) {
        outputPlayer.setPlaybackSpeed(speed)
        mutableState.value = mutableState.value.copy(playbackSpeed = speed)
    }

    override fun setRepeatMode(mode: PlayerRepeatMode) {
        outputPlayer.repeatMode = when (mode) {
            PlayerRepeatMode.OFF -> Player.REPEAT_MODE_OFF
            PlayerRepeatMode.ONE -> Player.REPEAT_MODE_ONE
            PlayerRepeatMode.ALL -> Player.REPEAT_MODE_ALL
        }
        mutableState.value = mutableState.value.copy(repeatMode = mode)
    }

    override fun setVideoEnabled(enabled: Boolean) {
        outputPlayer.trackSelectionParameters = outputPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
        mutableState.value = mutableState.value.copy(isVideoEnabled = enabled)
    }

    override fun selectAudioTrack(trackId: String) {
        selectTrack(C.TRACK_TYPE_AUDIO, trackId)
    }

    override fun selectSubtitleTrack(trackId: String?) {
        if (trackId == null) {
            outputPlayer.trackSelectionParameters = outputPlayer.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            syncTracks(outputPlayer.currentTracks)
        } else {
            selectTrack(C.TRACK_TYPE_TEXT, trackId)
        }
    }

    override fun setControlsVisible(visible: Boolean) {
        mutableState.value = mutableState.value.copy(isControlsVisible = visible)
    }

    override fun retry() {
        lastLoad?.let { (media, position, autoplay) ->
            val retryPosition = outputPlayer.currentPosition.takeIf { it > 0 } ?: position
            load(media, retryPosition, autoplay = autoplay || outputPlayer.playWhenReady)
        }
    }

    override fun release() {
        scope.cancel()
        outputPlayer.release()
    }

    private fun syncState() {
        if (mutableState.value.status == PlaybackStatus.ERROR) return
        val status = when (outputPlayer.playbackState) {
            Player.STATE_IDLE -> PlaybackStatus.IDLE
            Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
            Player.STATE_READY -> if (outputPlayer.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
        }
        mutableState.value = mutableState.value.copy(status = status, error = null)
        syncProgress()
    }

    private fun syncProgress() {
        if (outputPlayer.isReleased) return
        mutableState.value = mutableState.value.copy(
            positionMs = outputPlayer.currentPosition.coerceAtLeast(0),
            durationMs = outputPlayer.duration.takeIf { it > 0 } ?: 0,
            bufferedPositionMs = outputPlayer.bufferedPosition.coerceAtLeast(0),
            playbackSpeed = outputPlayer.playbackParameters.speed,
        )
        val bufferingForMs = bufferingStartedAtMs
            .takeIf { it > 0 }
            ?.let { SystemClock.elapsedRealtime() - it }
            ?: 0L
        if (!bufferingWarningLogged && bufferingForMs >= BUFFERING_WARNING_MS) {
            bufferingWarningLogged = true
            Log.w(
                TAG,
                "Playback has buffered for ${bufferingForMs}ms at ${outputPlayer.currentPosition}ms " +
                    "(${outputPlayer.currentMediaItem?.localConfiguration?.uri})",
            )
        }
    }

    private fun applyPendingStart() {
        awaitingInitialReady = false
        val duration = outputPlayer.duration.takeIf { it > 0 }
        val start = duration?.let { pendingStartPositionMs.coerceIn(0, it) }
            ?: pendingStartPositionMs
        Log.d(
            TAG,
            "Source ready: duration=${outputPlayer.duration}ms, resume=${start}ms, autoplay=$pendingAutoplay",
        )
        if (start > 0) outputPlayer.seekTo(start)
        outputPlayer.playWhenReady = pendingAutoplay
    }

    private fun selectTrack(trackType: Int, trackId: String) {
        val (groupIndex, trackIndex) = trackId.split(':', limit = 2)
            .takeIf { it.size == 2 }
            ?.mapNotNull(String::toIntOrNull)
            ?.takeIf { it.size == 2 }
            ?: return
        val group = outputPlayer.currentTracks.groups.getOrNull(groupIndex) ?: return
        if (group.type != trackType || trackIndex !in 0 until group.length || !group.isTrackSupported(trackIndex)) return

        outputPlayer.trackSelectionParameters = outputPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(trackType)
            .setTrackTypeDisabled(trackType, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
        syncTracks(outputPlayer.currentTracks)
    }

    private fun syncTracks(tracks: Tracks) {
        var audioNumber = 0
        var subtitleNumber = 0
        val audioTracks = mutableListOf<MediaTrack>()
        val subtitleTracks = mutableListOf<MediaTrack>()
        var selectedVideoFormat: Format? = null
        var selectedAudioFormat: Format? = null

        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (trackIndex in 0 until group.length) {
                    if (group.isTrackSelected(trackIndex)) selectedVideoFormat = group.getTrackFormat(trackIndex)
                }
                return@forEachIndexed
            }
            val type = when (group.type) {
                C.TRACK_TYPE_AUDIO -> MediaTrackType.AUDIO
                C.TRACK_TYPE_TEXT -> MediaTrackType.SUBTITLE
                else -> return@forEachIndexed
            }
            for (trackIndex in 0 until group.length) {
                val number = when (type) {
                    MediaTrackType.AUDIO -> ++audioNumber
                    MediaTrackType.SUBTITLE -> ++subtitleNumber
                }
                val format = group.getTrackFormat(trackIndex)
                if (type == MediaTrackType.AUDIO && group.isTrackSelected(trackIndex)) selectedAudioFormat = format
                val track = MediaTrack(
                    id = "$groupIndex:$trackIndex",
                    type = type,
                    label = format.trackLabel(type, number),
                    details = format.trackDetails(type),
                    language = format.language?.takeUnless { it.equals("und", ignoreCase = true) },
                    isSelected = group.isTrackSelected(trackIndex),
                    isSupported = group.isTrackSupported(trackIndex),
                )
                when (type) {
                    MediaTrackType.AUDIO -> audioTracks += track
                    MediaTrackType.SUBTITLE -> subtitleTracks += track
                }
            }
        }

        mutableState.value = mutableState.value.copy(
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            tracksReady = tracks.groups.isNotEmpty(),
            detectedVideoCodec = selectedVideoFormat?.displayCodec(),
            detectedAudioCodec = selectedAudioFormat?.displayCodec(),
            detectedFrameRate = selectedVideoFormat?.frameRate?.takeIf { it > 0f },
        )
    }

    private fun mapError(error: PlaybackException): SnowFlowError = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> SnowFlowError.MediaNotFound
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> SnowFlowError.PermissionError
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        -> SnowFlowError.UnsupportedMedia
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> SnowFlowError.NetworkError
        else -> SnowFlowError.PlaybackError
    }

    private companion object {
        const val TAG = "SnowPlayEngine"
        const val DEFAULT_SEEK_MS = 10_000L
        const val PROGRESS_INTERVAL_MS = 500L
        const val NETWORK_CONNECT_TIMEOUT_MS = 15_000
        const val NETWORK_READ_TIMEOUT_MS = 30_000
        const val MIN_BUFFER_MS = 15_000
        const val MAX_BUFFER_MS = 60_000
        const val BUFFER_FOR_PLAYBACK_MS = 1_000
        const val BUFFER_AFTER_REBUFFER_MS = 2_000
        const val BUFFERING_WARNING_MS = 10_000L
        const val USER_AGENT = "SnowFlow/0.1 Android (Media3)"
    }
}

private fun inferredStreamingMimeType(uri: String): String? {
    val path = Uri.parse(uri).path?.lowercase(Locale.ROOT) ?: return null
    return when {
        path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
        path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
        path.endsWith(".ism") || path.endsWith(".isml") -> MimeTypes.APPLICATION_SS
        else -> null
    }
}

private fun Format.displayCodec(): String? = codecs
    ?.substringBefore(',')
    ?.trim()
    ?.takeIf(String::isNotBlank)
    ?: sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT)

private fun Format.trackLabel(type: MediaTrackType, number: Int): String {
    val title = label?.trim()?.takeIf(String::isNotBlank)
    val languageName = language?.displayLanguage()
    if (languageName != null && title != null && !title.contains(languageName, ignoreCase = true)) {
        return "$languageName · $title"
    }
    languageName?.let { return it }
    title?.let { return it }
    return when (type) {
        MediaTrackType.AUDIO -> "Audio $number"
        MediaTrackType.SUBTITLE -> "Subtitle $number"
    }
}

private fun Format.trackDetails(type: MediaTrackType): String {
    val parts = mutableListOf<String>()
    when (type) {
        MediaTrackType.AUDIO -> when (channelCount) {
            1 -> parts += "Mono"
            2 -> parts += "Stereo"
            6 -> parts += "5.1"
            8 -> parts += "7.1"
            in 3..Int.MAX_VALUE -> parts += "$channelCount channels"
        }
        MediaTrackType.SUBTITLE -> Unit
    }
    val codec = codecs?.substringBefore(',')?.trim()?.takeIf(String::isNotBlank)
        ?: sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT)
    codec?.let(parts::add)
    if (selectionFlags and C.SELECTION_FLAG_DEFAULT != 0) parts += "Default"
    if (selectionFlags and C.SELECTION_FLAG_FORCED != 0) parts += "Forced"
    return parts.distinct().joinToString(" · ").ifBlank {
        when (type) {
            MediaTrackType.AUDIO -> "Embedded audio"
            MediaTrackType.SUBTITLE -> "Embedded subtitle"
        }
    }
}

private fun String.displayLanguage(): String? {
    if (isBlank() || equals("und", ignoreCase = true)) return null
    val locale = Locale.forLanguageTag(replace('_', '-'))
    return locale.getDisplayLanguage(Locale.getDefault()).takeIf(String::isNotBlank)
}
