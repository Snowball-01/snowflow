package com.snowflow.app.ui.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class GestureFeedbackKind {
    BRIGHTNESS,
    VOLUME,
    REWIND,
    FORWARD,
    MESSAGE,
}

internal data class GestureFeedback(
    val kind: GestureFeedbackKind,
    val label: String,
    val progress: Float? = null,
)

@Composable
internal fun PlayerGestureLayer(
    locked: Boolean,
    onSingleTap: () -> Unit,
    onDoubleTapLeft: () -> Unit,
    onDoubleTapRight: () -> Unit,
    onFeedback: (GestureFeedback) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findPlayerActivity() }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val haptics = LocalHapticFeedback.current

    var dragSide = GestureSide.NONE
    var dragTotal = 0f
    var initialValue = 0f
    var lastPercent = -1

    Box(
        modifier
            .fillMaxSize()
            // Keep gesture starts away from back/home system gesture regions.
            .padding(horizontal = 24.dp, vertical = 18.dp)
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { offset ->
                        if (locked) return@detectTapGestures
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (offset.x < size.width / 2f) {
                            onDoubleTapLeft()
                            onFeedback(GestureFeedback(GestureFeedbackKind.REWIND, "−10 seconds"))
                        } else {
                            onDoubleTapRight()
                            onFeedback(GestureFeedback(GestureFeedbackKind.FORWARD, "+10 seconds"))
                        }
                    },
                )
            }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                detectVerticalDragGestures(
                    onDragStart = { start: Offset ->
                        dragSide = if (start.x < size.width / 2f) GestureSide.BRIGHTNESS else GestureSide.VOLUME
                        dragTotal = 0f
                        lastPercent = -1
                        initialValue = when (dragSide) {
                            GestureSide.BRIGHTNESS -> activity.currentBrightness(context)
                            GestureSide.VOLUME -> audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            GestureSide.NONE -> 0f
                        }
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dragTotal += dragAmount
                        val value = (initialValue - dragTotal / size.height * 1.35f).coerceIn(0f, 1f)
                        val percent = (value * 100).roundToInt()
                        when (dragSide) {
                            GestureSide.BRIGHTNESS -> {
                                activity.setPlayerBrightness(value)
                                if (percent != lastPercent) onFeedback(
                                    GestureFeedback(GestureFeedbackKind.BRIGHTNESS, "$percent%", value),
                                )
                            }
                            GestureSide.VOLUME -> {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                audioManager.setStreamVolume(
                                    AudioManager.STREAM_MUSIC,
                                    (value * max).roundToInt().coerceIn(0, max),
                                    0,
                                )
                                if (percent != lastPercent) onFeedback(
                                    GestureFeedback(GestureFeedbackKind.VOLUME, "$percent%", value),
                                )
                            }
                            GestureSide.NONE -> Unit
                        }
                        lastPercent = percent
                    },
                    onDragEnd = { dragSide = GestureSide.NONE },
                    onDragCancel = { dragSide = GestureSide.NONE },
                )
            },
    )
}

private enum class GestureSide { NONE, BRIGHTNESS, VOLUME }

private fun Activity.currentBrightness(context: Context): Float {
    val windowValue = window.attributes.screenBrightness
    if (windowValue >= 0f) return windowValue.coerceIn(0f, 1f)
    return runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f).coerceIn(0f, 1f)
}

private fun Activity.setPlayerBrightness(value: Float) {
    window.attributes = window.attributes.apply { screenBrightness = value.coerceIn(0.01f, 1f) }
}

private tailrec fun Context.findPlayerActivity(): Activity = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findPlayerActivity()
    else -> error("Player must be hosted by an Activity")
}
