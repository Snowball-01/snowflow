package com.snowflow.app.ui.player

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import com.snowflow.app.MainActivity
import com.snowflow.app.playback.BackgroundPlaybackService
import com.snowflow.app.playback.PlaybackStatus
import com.snowflow.app.playback.MediaTrack
import com.snowflow.app.playback.MediaTrackType
import com.snowflow.app.playback.PlayerState
import com.snowflow.app.playback.PlayerRepeatMode
import com.snowflow.app.playback.SnowPlayVideoSurface
import com.snowflow.app.ui.components.formatDuration
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.PlaybackSettings

@Composable
fun PlayerScreen(
    media: PlayableMedia,
    viewModel: PlayerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activity = context.findActivity()
    val appBackgroundColor = MaterialTheme.colorScheme.background
    val appSurfaceColor = MaterialTheme.colorScheme.surface
    val appUsesDarkSystemBarIcons = appBackgroundColor.luminance() > 0.5f
    val sleepRemainingMs by viewModel.sleepTimerRemainingMs.collectAsStateWithLifecycle()
    val abRepeat by viewModel.abRepeat.collectAsStateWithLifecycle()
    val pipSupported = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    var activePanel by remember { mutableStateOf<PlayerPanel?>(null) }
    var controlsLocked by remember { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(false) }
    var gestureFeedback by remember { mutableStateOf<GestureFeedback?>(null) }

    androidx.compose.runtime.LaunchedEffect(media.id) { viewModel.load(media) }
    androidx.compose.runtime.LaunchedEffect(settings.backgroundPlayback) {
        if (
            settings.backgroundPlayback &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    DisposableEffect(activity, appUsesDarkSystemBarIcons) {
        val window = activity.window
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.Black.toArgb()
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.Black.toArgb()
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
        onDispose {
            @Suppress("DEPRECATION")
            window.statusBarColor = appBackgroundColor.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = appSurfaceColor.toArgb()
            insetsController.isAppearanceLightStatusBars = appUsesDarkSystemBarIcons
            insetsController.isAppearanceLightNavigationBars = appUsesDarkSystemBarIcons
        }
    }
    DisposableEffect(lifecycleOwner, settings.backgroundPlayback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !activity.isInPictureInPictureMode) {
                if (settings.backgroundPlayback && viewModel.state.value.isPlaying) {
                    viewModel.saveProgress()
                    BackgroundPlaybackService.startOrUpdate(context)
                } else {
                    viewModel.pauseAndSave()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.saveProgress()
        }
    }
    DisposableEffect(context, viewModel) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiveContext: Context?, intent: Intent?) {
                when (intent?.action) {
                    PIP_ACTION_PLAY_PAUSE -> viewModel.togglePlayPause()
                    PIP_ACTION_SEEK_BACK -> viewModel.seekBackward()
                    PIP_ACTION_SEEK_FORWARD -> viewModel.seekForward()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(PIP_ACTION_PLAY_PAUSE)
            addAction(PIP_ACTION_SEEK_BACK)
            addAction(PIP_ACTION_SEEK_FORWARD)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    DisposableEffect(activity, pipSupported, settings.backgroundPlayback, viewModel) {
        val host = activity as? MainActivity
        host?.onUserLeaveHintListener = {
            val latest = viewModel.state.value
            if (pipSupported && latest.isPlaying && latest.isVideoEnabled && !activity.isInPictureInPictureMode) {
                viewModel.setControlsVisible(false)
                enterPictureInPicture(activity, latest, autoEnter = true)
            } else if (settings.backgroundPlayback && latest.isPlaying) {
                BackgroundPlaybackService.startOrUpdate(context)
            }
        }
        onDispose { host?.onUserLeaveHintListener = null }
    }
    androidx.compose.runtime.LaunchedEffect(
        settings.backgroundPlayback,
        state.media?.id,
        state.status,
        state.isPlaying,
    ) {
        if (settings.backgroundPlayback && state.media != null && state.status != PlaybackStatus.ERROR) {
            BackgroundPlaybackService.startOrUpdate(context)
        } else {
            BackgroundPlaybackService.stop(context)
        }
    }
    androidx.compose.runtime.LaunchedEffect(
        pipSupported,
        state.isPlaying,
        state.status,
        state.videoWidth,
        state.videoHeight,
    ) {
        if (pipSupported) {
            runCatching {
                activity.setPictureInPictureParams(
                    pictureInPictureParams(activity, state, autoEnter = state.isPlaying),
                )
            }
        }
    }
    BackHandler {
        if (controlsLocked) {
            controlsLocked = false
            unlockVisible = false
            viewModel.setControlsVisible(true)
        } else {
            viewModel.stopAndSave()
            BackgroundPlaybackService.stop(context)
            onBack()
        }
    }

    androidx.compose.runtime.LaunchedEffect(gestureFeedback) {
        if (gestureFeedback != null) {
            kotlinx.coroutines.delay(900)
            gestureFeedback = null
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (state.isVideoEnabled) {
            SnowPlayVideoSurface(engine = viewModel.engine, modifier = Modifier.fillMaxSize())
        } else {
            AudioOnlyBackdrop(
                title = state.media?.title.orEmpty(),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        PlayerGestureLayer(
            locked = controlsLocked,
            onSingleTap = {
                if (controlsLocked) unlockVisible = !unlockVisible else viewModel.toggleControls()
            },
            onDoubleTapLeft = viewModel::seekBackward,
            onDoubleTapRight = viewModel::seekForward,
            onFeedback = { gestureFeedback = it },
        )

        if (state.isBuffering || state.isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White,
            )
        }

        AnimatedVisibility(
            visible = state.isControlsVisible && !controlsLocked && state.status != PlaybackStatus.ERROR,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            ModernPlayerControls(
                state = state,
                onBack = {
                    viewModel.stopAndSave()
                    BackgroundPlaybackService.stop(context)
                    onBack()
                },
                onTogglePlay = viewModel::togglePlayPause,
                onSeekBackward = viewModel::seekBackward,
                onSeekForward = viewModel::seekForward,
                onSeek = viewModel::seekTo,
                onOpenPanel = { activePanel = it },
                onInteractionStart = viewModel::beginUserInteraction,
                onInteractionEnd = viewModel::endUserInteraction,
                onFullscreen = {
                    val activity = context.findActivity()
                    activity.requestedOrientation = if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                },
                isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            )
        }

        if (state.status == PlaybackStatus.ERROR) {
            PlayerErrorOverlay(
                state = state,
                onRetry = viewModel::retry,
                onBack = {
                    viewModel.stopAndSave()
                    BackgroundPlaybackService.stop(context)
                    onBack()
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }

        GestureFeedbackOverlay(
            feedback = gestureFeedback,
            modifier = Modifier.align(Alignment.Center),
        )

        AnimatedVisibility(
            visible = controlsLocked && unlockVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 18.dp),
        ) {
            UnlockControlsButton(
                onUnlock = {
                    controlsLocked = false
                    unlockVisible = false
                    viewModel.setControlsVisible(true)
                },
            )
        }

    }

    when (activePanel) {
        PlayerPanel.OPTIONS -> PlayerOptionsSheet(
            state = state,
            sleepRemainingMs = sleepRemainingMs,
            abRepeat = abRepeat,
            pipSupported = pipSupported,
            backgroundPlaybackEnabled = settings.backgroundPlayback,
            onDismiss = { activePanel = null },
            onPanel = { activePanel = it },
            onLock = {
                activePanel = null
                controlsLocked = true
                unlockVisible = true
                viewModel.setControlsVisible(false)
                gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "Controls locked")
            },
            onToggleAudioOnly = {
                viewModel.setVideoEnabled(!state.isVideoEnabled)
                activePanel = null
                gestureFeedback = GestureFeedback(
                    GestureFeedbackKind.MESSAGE,
                    if (state.isVideoEnabled) "Playing as audio" else "Video restored",
                )
            },
            onToggleBackgroundPlayback = {
                viewModel.setBackgroundPlayback(!settings.backgroundPlayback)
                activePanel = null
                gestureFeedback = GestureFeedback(
                    GestureFeedbackKind.MESSAGE,
                    if (settings.backgroundPlayback) "Background playback disabled" else "Background playback enabled",
                )
            },
            onPictureInPicture = {
                activePanel = null
                viewModel.setControlsVisible(false)
                if (!enterPictureInPicture(activity, state, autoEnter = state.isPlaying)) {
                    viewModel.setControlsVisible(true)
                    gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "Picture-in-picture unavailable")
                }
            },
            onAbRepeat = {
                activePanel = null
                when {
                    abRepeat.pointAMs == null -> {
                        viewModel.setAbPointA()
                        gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "A set at ${formatDuration(state.positionMs)}")
                    }
                    abRepeat.pointBMs == null -> {
                        if (viewModel.setAbPointB()) {
                            gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "A–B repeat active")
                        } else {
                            gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "Move at least 1 second past A")
                        }
                    }
                    else -> {
                        viewModel.clearAbRepeat()
                        gestureFeedback = GestureFeedback(GestureFeedbackKind.MESSAGE, "A–B repeat off")
                    }
                }
            },
        )
        PlayerPanel.SPEED -> PlayerChoiceSheet(
            title = "Playback speed",
            subtitle = "Choose a comfortable playback rate.",
            choices = PlaybackSettings.SUPPORTED_SPEEDS.toList().sorted().map { it.toString() to "${it.cleanSpeed()}x" },
            selected = state.playbackSpeed.toString(),
            onSelect = { key ->
                key.toFloatOrNull()?.let(viewModel::setSpeed)
                activePanel = null
            },
            onDismiss = { activePanel = null },
        )
        PlayerPanel.SLEEP -> PlayerChoiceSheet(
            title = "Sleep timer",
            subtitle = "Playback pauses automatically when the timer ends.",
            choices = listOf("off" to "Off", "15" to "15 minutes", "30" to "30 minutes", "45" to "45 minutes", "60" to "1 hour"),
            selected = if (sleepRemainingMs == null) "off" else null,
            onSelect = { key ->
                viewModel.setSleepTimer(key.toIntOrNull())
                activePanel = null
            },
            onDismiss = { activePanel = null },
        )
        PlayerPanel.REPEAT -> PlayerChoiceSheet(
            title = "Repeat mode",
            subtitle = "Control what happens when playback reaches the end.",
            choices = listOf("OFF" to "Off", "ONE" to "Repeat one", "ALL" to "Repeat all"),
            selected = state.repeatMode.name,
            onSelect = { key ->
                runCatching { PlayerRepeatMode.valueOf(key) }.getOrNull()?.let(viewModel::setRepeatMode)
                activePanel = null
            },
            onDismiss = { activePanel = null },
        )
        PlayerPanel.JUMP -> JumpToTimeDialog(
            durationMs = state.durationMs,
            onJump = {
                viewModel.seekTo(it)
                activePanel = null
            },
            onDismiss = { activePanel = null },
        )
        PlayerPanel.INFO -> MediaInfoSheet(state = state, onDismiss = { activePanel = null })
        PlayerPanel.AUDIO_TRACKS,
        PlayerPanel.SUBTITLE_TRACKS,
        -> MediaTrackSheet(
            state = state,
            initialType = if (activePanel == PlayerPanel.AUDIO_TRACKS) MediaTrackType.AUDIO else MediaTrackType.SUBTITLE,
            onDismiss = { activePanel = null },
            onSelectAudio = viewModel::selectAudioTrack,
            onSelectSubtitle = viewModel::selectSubtitleTrack,
        )
        null -> Unit
    }
}

@Composable
private fun PlayerControls(
    state: PlayerState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onInfo: () -> Unit,
    onSubtitles: () -> Unit,
    onAudioTracks: () -> Unit,
    onFullscreen: () -> Unit,
    isLandscape: Boolean,
) {
    var speedMenu by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val sliderValue = dragPosition ?: state.positionMs.toFloat().coerceIn(0f, duration)

    Box(Modifier.fillMaxSize().background(Color(0x66000000)).safeDrawingPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = state.media?.title.orEmpty(),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onInfo) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = Color.White)
            }
        }

        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 42.dp else 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onSeekBackward, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Outlined.FastRewind, contentDescription = "Seek backward", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(72.dp)) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(58.dp),
                )
            }
            IconButton(onClick = onSeekForward, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Outlined.FastForward, contentDescription = "Seek forward", tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDuration(sliderValue.toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = sliderValue,
                    onValueChange = { dragPosition = it },
                    onValueChangeFinished = {
                        dragPosition?.let { onSeek(it.toLong()) }
                        dragPosition = null
                    },
                    valueRange = 0f..duration,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                Text(formatDuration(state.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box {
                    TextButton(onClick = { speedMenu = true }) {
                        Text("${state.playbackSpeed}x", color = Color.White)
                    }
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        PlaybackSettings.SUPPORTED_SPEEDS.toList().sorted().forEach { speed ->
                            DropdownMenuItem(
                                text = { Text("${speed}x") },
                                onClick = {
                                    onSpeed(speed)
                                    speedMenu = false
                                },
                            )
                        }
                    }
                }
                IconButton(onClick = onSubtitles) {
                    Icon(
                        Icons.Outlined.ClosedCaption,
                        contentDescription = "Subtitles",
                        tint = if (state.subtitleTracks.any(MediaTrack::isSelected)) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }
                IconButton(onClick = onAudioTracks) {
                    Icon(
                        Icons.Outlined.Audiotrack,
                        contentDescription = "Audio tracks",
                        tint = if (state.audioTracks.size > 1) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }
                IconButton(onClick = onInfo) {
                    Icon(Icons.Outlined.Info, contentDescription = "Media info", tint = Color.White)
                }
                IconButton(onClick = onFullscreen) {
                    Icon(
                        if (isLandscape) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        contentDescription = "Fullscreen",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaTrackSheet(
    state: PlayerState,
    initialType: MediaTrackType,
    onDismiss: () -> Unit,
    onSelectAudio: (String) -> Unit,
    onSelectSubtitle: (String?) -> Unit,
) {
    var selectedType by remember(initialType) { mutableStateOf(initialType) }
    val tracks = when (selectedType) {
        MediaTrackType.AUDIO -> state.audioTracks
        MediaTrackType.SUBTITLE -> state.subtitleTracks
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                "Audio & subtitles",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Text(
                "Choose an embedded track without interrupting playback.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrackTypeTab(
                    label = "Audio",
                    count = state.audioTracks.size,
                    selected = selectedType == MediaTrackType.AUDIO,
                    onClick = { selectedType = MediaTrackType.AUDIO },
                    modifier = Modifier.weight(1f),
                )
                TrackTypeTab(
                    label = "Subtitles",
                    count = state.subtitleTracks.size,
                    selected = selectedType == MediaTrackType.SUBTITLE,
                    onClick = { selectedType = MediaTrackType.SUBTITLE },
                    modifier = Modifier.weight(1f),
                )
            }

            when {
                !state.tracksReady -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(30.dp))
                        Text(
                            "Reading embedded tracks…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                        if (selectedType == MediaTrackType.SUBTITLE) {
                            item(key = "subtitle-off") {
                                TrackOptionRow(
                                    label = "Off",
                                    details = "Hide embedded subtitles",
                                    selected = state.subtitleTracks.none(MediaTrack::isSelected),
                                    supported = true,
                                    onClick = { onSelectSubtitle(null) },
                                )
                            }
                        }
                        if (tracks.isEmpty()) {
                            item(key = "empty-${selectedType.name}") {
                                Text(
                                    if (selectedType == MediaTrackType.AUDIO) {
                                        "No selectable audio tracks were found."
                                    } else {
                                        "No embedded subtitle tracks were found."
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
                                )
                            }
                        }
                        items(tracks, key = MediaTrack::id) { track ->
                            TrackOptionRow(
                                label = track.label,
                                details = if (track.isSupported) track.details else "${track.details} · Unsupported on this device",
                                selected = track.isSelected,
                                supported = track.isSupported,
                                onClick = {
                                    when (track.type) {
                                        MediaTrackType.AUDIO -> onSelectAudio(track.id)
                                        MediaTrackType.SUBTITLE -> onSelectSubtitle(track.id)
                                    }
                                },
                            )
                        }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackTypeTab(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            "$label  $count",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
        )
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    details: String,
    selected: Boolean,
    supported: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = supported,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = when {
                    !supported -> MaterialTheme.colorScheme.outline
                    selected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(28.dp),
            )
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayerErrorOverlay(
    state: PlayerState,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val error = state.error
    Column(
        modifier = modifier.padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            error?.userTitle ?: "Unable to play this media",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            error?.userMessage ?: "SnowFlow couldn't open this file or stream.",
            color = Color.LightGray,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) { Text("Retry") }
            TextButton(onClick = onBack) { Text("Go back", color = Color.White) }
        }
    }
}

@Composable
private fun AudioOnlyBackdrop(title: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = Color.White.copy(alpha = 0.1f),
            contentColor = Color.White,
            modifier = Modifier.size(116.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(58.dp))
            }
        }
        Text(
            "Playing as audio",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 22.dp),
        )
        Text(
            title,
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaInfoSheet(state: PlayerState, onDismiss: () -> Unit) {
    val media = state.media ?: return
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text("Media information", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            InfoRow("Title", media.title)
            if (state.durationMs > 0) InfoRow("Duration", formatDuration(state.durationMs))
            if (state.videoWidth > 0 && state.videoHeight > 0) {
                InfoRow("Resolution", "${state.videoWidth} × ${state.videoHeight}")
            }
            (state.detectedVideoCodec ?: media.details.videoCodec)?.let { InfoRow("Video codec", it) }
            (state.detectedAudioCodec ?: media.details.audioCodec)?.let { InfoRow("Audio codec", it) }
            (state.detectedFrameRate?.toDouble() ?: media.details.frameRate)?.let { InfoRow("Frame rate", "%.2f fps".format(it)) }
            media.details.fileSizeBytes?.let { InfoRow("File size", formatFileSize(it)) }
            InfoRow("Source", media.sourceType.name.lowercase().replaceFirstChar(Char::uppercase))
            InfoRow("URI", shortenUri(media.uri))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.35f))
        Text(value, modifier = Modifier.weight(0.65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun shortenUri(uri: String): String = if (uri.length <= 72) uri else "${uri.take(34)}…${uri.takeLast(34)}"

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.2f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024 -> "%.1f KB".format(bytes / 1_024.0)
    else -> "$bytes bytes"
}

private fun enterPictureInPicture(
    activity: Activity,
    state: PlayerState,
    autoEnter: Boolean,
): Boolean = runCatching {
    activity.enterPictureInPictureMode(pictureInPictureParams(activity, state, autoEnter))
}.getOrDefault(false)

private fun pictureInPictureParams(
    activity: Activity,
    state: PlayerState,
    autoEnter: Boolean,
): PictureInPictureParams {
    val rawWidth = state.videoWidth.takeIf { it > 0 } ?: 16
    val rawHeight = state.videoHeight.takeIf { it > 0 } ?: 9
    val ratio = rawWidth.toFloat() / rawHeight
    val (width, height) = when {
        ratio > 2.38f -> 238 to 100
        ratio < 0.42f -> 42 to 100
        else -> rawWidth to rawHeight
    }
    return PictureInPictureParams.Builder()
        .setAspectRatio(Rational(width, height))
        .setActions(pictureInPictureActions(activity, state.isPlaying))
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(autoEnter)
        }
        .build()
}

private fun pictureInPictureActions(activity: Activity, isPlaying: Boolean): List<RemoteAction> = listOf(
    pipRemoteAction(
        activity = activity,
        action = PIP_ACTION_SEEK_BACK,
        requestCode = 10,
        iconResource = android.R.drawable.ic_media_rew,
        title = "Rewind 10 seconds",
    ),
    pipRemoteAction(
        activity = activity,
        action = PIP_ACTION_PLAY_PAUSE,
        requestCode = 11,
        iconResource = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        title = if (isPlaying) "Pause" else "Play",
    ),
    pipRemoteAction(
        activity = activity,
        action = PIP_ACTION_SEEK_FORWARD,
        requestCode = 12,
        iconResource = android.R.drawable.ic_media_ff,
        title = "Forward 10 seconds",
    ),
)

private fun pipRemoteAction(
    activity: Activity,
    action: String,
    requestCode: Int,
    iconResource: Int,
    title: String,
): RemoteAction {
    val intent = Intent(action).setPackage(activity.packageName)
    val pendingIntent = PendingIntent.getBroadcast(
        activity,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return RemoteAction(
        android.graphics.drawable.Icon.createWithResource(activity, iconResource),
        title,
        title,
        pendingIntent,
    )
}

private const val PIP_ACTION_PLAY_PAUSE = "com.snowflow.app.player.PIP_PLAY_PAUSE"
private const val PIP_ACTION_SEEK_BACK = "com.snowflow.app.player.PIP_SEEK_BACK"
private const val PIP_ACTION_SEEK_FORWARD = "com.snowflow.app.player.PIP_SEEK_FORWARD"

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("Player must be hosted by an Activity")
}
