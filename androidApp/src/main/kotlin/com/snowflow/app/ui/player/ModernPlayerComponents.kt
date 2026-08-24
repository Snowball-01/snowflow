package com.snowflow.app.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.snowflow.app.playback.MediaTrack
import com.snowflow.app.playback.PlayerRepeatMode
import com.snowflow.app.playback.PlayerState
import com.snowflow.app.ui.components.formatDuration
import com.snowflow.shared.domain.model.PlaybackSettings
import kotlinx.coroutines.delay

internal enum class PlayerPanel {
    OPTIONS,
    SPEED,
    SLEEP,
    REPEAT,
    JUMP,
    INFO,
    AUDIO_TRACKS,
    SUBTITLE_TRACKS,
}

@Composable
internal fun ModernPlayerControls(
    state: PlayerState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPanel: (PlayerPanel) -> Unit,
    onInteractionStart: () -> Unit,
    onInteractionEnd: () -> Unit,
    onFullscreen: () -> Unit,
    isLandscape: Boolean,
) {
    var scrubPosition by remember(state.media?.id) { mutableStateOf<Long?>(null) }
    var preview by remember(state.media?.id) { mutableStateOf<Bitmap?>(null) }
    var previewAttempted by remember(state.media?.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val previewProvider = remember(state.media?.uri) {
        state.media?.uri?.let { SeekPreviewProvider(context, it) }
    }
    DisposableEffect(previewProvider) { onDispose { previewProvider?.close() } }

    LaunchedEffect(scrubPosition, previewProvider) {
        val position = scrubPosition ?: run {
            preview = null
            previewAttempted = false
            return@LaunchedEffect
        }
        delay(PREVIEW_THROTTLE_MS)
        preview = previewProvider?.frameAt(position)
        previewAttempted = true
    }

    val shownPosition = scrubPosition ?: state.positionMs
    Box(Modifier.fillMaxSize().background(Color(0x70000000)).safeDrawingPadding()) {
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
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onOpenPanel(PlayerPanel.OPTIONS) }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "Player options", tint = Color.White)
            }
        }

        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 46.dp else 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerRoundButton(Icons.Outlined.FastRewind, "Rewind 10 seconds", 54.dp, onSeekBackward)
            Surface(
                onClick = onTogglePlay,
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.18f),
                modifier = Modifier.size(74.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        when {
                            state.isPlaying -> Icons.Filled.Pause
                            state.status == com.snowflow.app.playback.PlaybackStatus.ENDED -> Icons.Rounded.Replay
                            else -> Icons.Filled.PlayArrow
                        },
                        contentDescription = when {
                            state.isPlaying -> "Pause"
                            state.status == com.snowflow.app.playback.PlaybackStatus.ENDED -> "Replay from beginning"
                            else -> "Play"
                        },
                        tint = Color.White,
                        modifier = Modifier.size(46.dp),
                    )
                }
            }
            PlayerRoundButton(Icons.Outlined.FastForward, "Forward 10 seconds", 54.dp, onSeekForward)
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            AnimatedVisibility(
                visible = scrubPosition != null,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                SeekPreviewBubble(
                    bitmap = preview?.asImageBitmap(),
                    fallbackVisible = previewAttempted,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatDuration(shownPosition),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    formatDuration(state.durationMs),
                    color = Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            ModernSeekBar(
                positionMs = shownPosition,
                bufferedPositionMs = state.bufferedPositionMs,
                durationMs = state.durationMs,
                onScrubStart = {
                    onInteractionStart()
                    scrubPosition = it
                },
                onScrub = { scrubPosition = it },
                onScrubFinished = {
                    scrubPosition?.let(onSeek)
                    scrubPosition = null
                    onInteractionEnd()
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    onClick = { onOpenPanel(PlayerPanel.SPEED) },
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White,
                ) {
                    Text(
                        "${state.playbackSpeed.cleanSpeed()}x",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PlayerToolbarButton(
                    icon = Icons.Outlined.ClosedCaption,
                    description = "Subtitles",
                    selected = state.subtitleTracks.any(MediaTrack::isSelected),
                    onClick = { onOpenPanel(PlayerPanel.SUBTITLE_TRACKS) },
                )
                PlayerToolbarButton(
                    icon = Icons.Outlined.Audiotrack,
                    description = "Audio tracks",
                    selected = state.audioTracks.size > 1,
                    onClick = { onOpenPanel(PlayerPanel.AUDIO_TRACKS) },
                )
                PlayerToolbarButton(
                    icon = if (isLandscape) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    description = "Fullscreen",
                    onClick = onFullscreen,
                )
            }
        }
    }
}

@Composable
private fun PlayerRoundButton(icon: ImageVector, description: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(size)) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(36.dp))
    }
}

@Composable
private fun PlayerToolbarButton(
    icon: ImageVector,
    description: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
            modifier = Modifier.size(27.dp),
        )
    }
}

@Composable
private fun SeekPreviewBubble(bitmap: ImageBitmap?, fallbackVisible: Boolean) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xEE17171C),
        shadowElevation = 12.dp,
        modifier = Modifier.width(184.dp).padding(bottom = 6.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF24242B)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                bitmap != null -> Image(
                    bitmap = bitmap,
                    contentDescription = "Seek preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                !fallbackVisible -> CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
                else -> Icon(Icons.Outlined.Subtitles, contentDescription = null, tint = Color.White.copy(alpha = 0.65f))
            }
        }
    }
}

@Composable
private fun ModernSeekBar(
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    onScrubStart: (Long) -> Unit,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1)
    val playedFraction = positionMs.toFloat().div(safeDuration).coerceIn(0f, 1f)
    val bufferedFraction = bufferedPositionMs.toFloat().div(safeDuration).coerceIn(0f, 1f)
    val primary = MaterialTheme.colorScheme.primary

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .pointerInput(safeDuration) {
                fun positionFor(x: Float): Long = ((x / size.width).coerceIn(0f, 1f) * safeDuration).toLong()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onScrubStart(positionFor(down.position.x))
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        pressed = change.pressed
                        if (pressed) {
                            change.consume()
                            onScrub(positionFor(change.position.x))
                        }
                    }
                    onScrubFinished()
                }
            },
    ) {
        val centerY = size.height / 2f
        val trackStart = Offset(0f, centerY)
        val trackEnd = Offset(size.width, centerY)
        drawLine(Color.White.copy(alpha = 0.22f), trackStart, trackEnd, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(
            Color.White.copy(alpha = 0.5f),
            trackStart,
            Offset(size.width * bufferedFraction, centerY),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            primary,
            trackStart,
            Offset(size.width * playedFraction, centerY),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(size.width * playedFraction, centerY))
        drawCircle(primary, radius = 5.dp.toPx(), center = Offset(size.width * playedFraction, centerY))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerOptionsSheet(
    state: PlayerState,
    sleepRemainingMs: Long?,
    abRepeat: AbRepeatState,
    pipSupported: Boolean,
    backgroundPlaybackEnabled: Boolean,
    onDismiss: () -> Unit,
    onPanel: (PlayerPanel) -> Unit,
    onLock: () -> Unit,
    onToggleAudioOnly: () -> Unit,
    onToggleBackgroundPlayback: () -> Unit,
    onPictureInPicture: () -> Unit,
    onAbRepeat: () -> Unit,
) {
    val options = listOf(
        PlayerOption(Icons.Outlined.Speed, "Playback speed", "${state.playbackSpeed.cleanSpeed()}x", action = { onPanel(PlayerPanel.SPEED) }),
        PlayerOption(Icons.Outlined.Bedtime, "Sleep timer", sleepRemainingMs.sleepLabel(), action = { onPanel(PlayerPanel.SLEEP) }),
        PlayerOption(Icons.Outlined.Lock, "Lock controls", "Block accidental touches", onLock),
        PlayerOption(Icons.Outlined.Repeat, "Repeat", state.repeatMode.displayLabel(), action = { onPanel(PlayerPanel.REPEAT) }),
        PlayerOption(Icons.Outlined.Headphones, "Play as audio", if (state.isVideoEnabled) "Video on" else "Audio only", onToggleAudioOnly, selected = !state.isVideoEnabled),
        PlayerOption(Icons.Outlined.Headphones, "Background playback", if (backgroundPlaybackEnabled) "Enabled" else "Disabled", onToggleBackgroundPlayback, selected = backgroundPlaybackEnabled),
        PlayerOption(Icons.Outlined.PictureInPicture, "Picture-in-picture", if (pipSupported) "Keep watching outside SnowFlow" else "Not supported", onPictureInPicture, enabled = pipSupported),
        PlayerOption(Icons.Outlined.AccessTime, "Jump to time", "Go to an exact timestamp", action = { onPanel(PlayerPanel.JUMP) }),
        PlayerOption(Icons.Outlined.Repeat, "A–B repeat", abRepeat.displayLabel(), onAbRepeat, selected = abRepeat.pointAMs != null),
        PlayerOption(Icons.Outlined.Info, "Video information", "Codec, resolution and file details", action = { onPanel(PlayerPanel.INFO) }),
        PlayerOption(Icons.Outlined.Audiotrack, "Audio & subtitles", "${state.audioTracks.size} audio · ${state.subtitleTracks.size} subtitle", action = { onPanel(PlayerPanel.AUDIO_TRACKS) }),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Text("Player options", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Useful controls stay here so playback remains uncluttered.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(options, key = PlayerOption::title) { option ->
                    PlayerOptionCard(option)
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

private data class PlayerOption(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val action: () -> Unit,
    val enabled: Boolean = true,
    val selected: Boolean = false,
)

@Composable
private fun PlayerOptionCard(option: PlayerOption) {
    Surface(
        onClick = option.action,
        enabled = option.enabled,
        shape = RoundedCornerShape(20.dp),
        color = if (option.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (option.selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().height(122.dp).padding(16.dp)) {
            Icon(
                option.icon,
                contentDescription = null,
                modifier = Modifier.size(29.dp),
                tint = if (option.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
            Spacer(Modifier.weight(1f))
            Text(option.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                option.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerChoiceSheet(
    title: String,
    subtitle: String,
    choices: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            choices.forEach { (key, label) ->
                Surface(
                    onClick = { onSelect(key) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected == key) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, modifier = Modifier.weight(1f), fontWeight = if (selected == key) FontWeight.Bold else FontWeight.Normal)
                        if (selected == key) Text("Selected", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
internal fun JumpToTimeDialog(
    durationMs: Long,
    onJump: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val parsed = remember(input) { parseTimestamp(input) }
    val valid = parsed != null && parsed in 0..durationMs.coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to time", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Enter seconds, MM:SS, or HH:MM:SS.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { char -> char.isDigit() || char == ':' }.take(8) },
                    placeholder = { Text("00:00") },
                    singleLine = true,
                    isError = input.isNotBlank() && !valid,
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
                Text(
                    "Video length ${formatDuration(durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = { parsed?.let(onJump) }, enabled = valid) { Text("Jump") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun GestureFeedbackOverlay(feedback: GestureFeedback?, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = feedback != null,
        enter = fadeIn() + scaleIn(initialScale = 0.86f),
        exit = fadeOut() + scaleOut(targetScale = 0.9f),
        modifier = modifier,
    ) {
        val current = feedback ?: return@AnimatedVisibility
        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xD916161B), shadowElevation = 12.dp) {
            Column(
                modifier = Modifier.width(150.dp).padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    when (current.kind) {
                        GestureFeedbackKind.BRIGHTNESS -> Icons.Outlined.BrightnessMedium
                        GestureFeedbackKind.VOLUME -> Icons.Outlined.VolumeUp
                        GestureFeedbackKind.REWIND -> Icons.Outlined.FastRewind
                        GestureFeedbackKind.FORWARD -> Icons.Outlined.FastForward
                        GestureFeedbackKind.MESSAGE -> Icons.Outlined.Info
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    current.label,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 7.dp),
                )
                current.progress?.let {
                    LinearProgressIndicator(
                        progress = { it },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(4.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun UnlockControlsButton(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onUnlock,
        shape = RoundedCornerShape(50),
        color = Color(0xD916161B),
        contentColor = Color.White,
        shadowElevation = 10.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.LockOpen, contentDescription = null)
            Text("Unlock controls", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

private fun parseTimestamp(value: String): Long? {
    if (value.isBlank()) return null
    val parts = value.split(':').map { it.toLongOrNull() ?: return null }
    if (parts.size !in 1..3 || parts.drop(1).any { it !in 0..59 }) return null
    val seconds = when (parts.size) {
        1 -> parts[0]
        2 -> parts[0] * 60 + parts[1]
        else -> parts[0] * 3_600 + parts[1] * 60 + parts[2]
    }
    return seconds * 1_000
}

internal fun Float.cleanSpeed(): String = if (this % 1f == 0f) toInt().toString() else toString()

private fun PlayerRepeatMode.displayLabel(): String = when (this) {
    PlayerRepeatMode.OFF -> "Off"
    PlayerRepeatMode.ONE -> "Repeat one"
    PlayerRepeatMode.ALL -> "Repeat all"
}

private fun Long?.sleepLabel(): String = when {
    this == null -> "Off"
    this < 60_000 -> "Less than a minute"
    else -> "${(this + 59_999) / 60_000} min remaining"
}

private fun AbRepeatState.displayLabel(): String = when {
    pointAMs == null -> "Set point A"
    pointBMs == null -> "A ${formatDuration(pointAMs)} · set point B"
    else -> "${formatDuration(pointAMs)} – ${formatDuration(pointBMs)}"
}

private const val PREVIEW_THROTTLE_MS = 90L
