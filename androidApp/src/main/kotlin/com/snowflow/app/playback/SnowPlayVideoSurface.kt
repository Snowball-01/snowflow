package com.snowflow.app.playback

import android.graphics.Color
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.videolan.libvlc.util.VLCVideoLayout

@OptIn(UnstableApi::class)
@Composable
fun SnowPlayVideoSurface(
    engine: AndroidHybridPlayerEngine,
    modifier: Modifier = Modifier,
) {
    val useCompatibilityEngine by engine.usingCompatibilityEngine.collectAsStateWithLifecycle()
    if (useCompatibilityEngine) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                VLCVideoLayout(context).also(engine::attachCompatibilityVideo)
            },
            update = engine::attachCompatibilityVideo,
            onRelease = engine::detachCompatibilityVideo,
        )
        return
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(Color.BLACK)
                player = engine.nativeEngine.outputPlayer
            }
        },
        update = { view ->
            if (view.player !== engine.nativeEngine.outputPlayer) view.player = engine.nativeEngine.outputPlayer
        },
        onRelease = { view -> view.player = null },
    )
}
