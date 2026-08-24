package com.snowflow.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.snowflow.app.ui.theme.SnowFlowDimens
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ContinueWatchingCard(
    media: PlayableMedia,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = media.completionPercentage.toFloat().coerceIn(0f, 1f)
    Card(
        modifier = modifier.width(250.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(SnowFlowDimens.cardRadius),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        MediaArtwork(media = media, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Column(Modifier.padding(14.dp)) {
            Text(
                text = media.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(4.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${(progress * 100).roundToInt()}% watched",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun RecentMediaRow(
    media: PlayableMedia,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaArtwork(
            media = media,
            modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = media.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (media.sourceType == SourceType.LOCAL) Icons.Outlined.Storage else Icons.Outlined.CloudQueue,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = buildString {
                        append(if (media.sourceType == SourceType.LOCAL) "Local" else "Network")
                        if (media.durationMs > 0) append(" · ${formatDuration(media.durationMs)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun EmptyLibraryState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.Movie,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        Text("Nothing here yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(5.dp))
        Text(
            "Open a video to start your SnowFlow library.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun MediaArtwork(
    media: PlayableMedia,
    modifier: Modifier = Modifier,
    showPlayBadge: Boolean = true,
) {
    val context = LocalContext.current
    val thumbnail by produceState<Bitmap?>(
        initialValue = MediaThumbnailCache[media.uri],
        key1 = media.uri,
        key2 = media.durationMs,
    ) {
        if (value == null && !media.looksLikeAudio()) {
            value = loadMediaThumbnail(context.applicationContext, media)
        }
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail!!.asImageBitmap(),
                contentDescription = "Preview frame for ${media.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (showPlayBadge) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp).size(30.dp),
                    shape = CircleShape,
                    color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.68f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.padding(5.dp),
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
            }
        } else {
            Icon(
                imageVector = if (media.looksLikeAudio()) Icons.Outlined.AudioFile else Icons.Outlined.Movie,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun PlayableMedia.looksLikeAudio(): Boolean {
    val normalizedTitle = title.substringBefore('?').lowercase()
    val normalizedUri = uri.substringBefore('?').lowercase()
    return AUDIO_EXTENSIONS.any { extension ->
        normalizedTitle.endsWith(extension) || normalizedUri.endsWith(extension)
    }
}

private suspend fun loadMediaThumbnail(context: Context, media: PlayableMedia): Bitmap? =
    withContext(Dispatchers.IO) {
        val cached = MediaThumbnailCache[media.uri]
        if (cached != null) return@withContext cached

        val thumbnail = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                val uri = Uri.parse(media.uri)
                when (uri.scheme?.lowercase()) {
                    "http", "https" -> retriever.setDataSource(media.uri, emptyMap())
                    "file" -> retriever.setDataSource(uri.path ?: media.uri)
                    else -> retriever.setDataSource(context, uri)
                }
                val previewMs = when {
                    media.durationMs > 1_500L -> (media.durationMs / 3L).coerceAtLeast(500L)
                    media.lastPlaybackPositionMs > 0L -> media.lastPlaybackPositionMs
                    else -> 500L
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        previewMs * 1_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        THUMBNAIL_WIDTH,
                        THUMBNAIL_HEIGHT,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    retriever.getFrameAtTime(
                        previewMs * 1_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    )
                }
            } finally {
                retriever.release()
            }
        }.getOrNull()

        thumbnail?.also { MediaThumbnailCache.put(media.uri, it) }
    }

private object MediaThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(THUMBNAIL_CACHE_SIZE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1_024).coerceAtLeast(1)
    }

    operator fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, value: Bitmap) {
        cache.put(key, value)
    }
}

private const val THUMBNAIL_WIDTH = 640
private const val THUMBNAIL_HEIGHT = 360
private const val THUMBNAIL_CACHE_SIZE_KB = 24 * 1_024
private val AUDIO_EXTENSIONS = listOf(".mp3", ".m4a", ".aac", ".wav", ".flac", ".ogg", ".opus")

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1_000).coerceAtLeast(0)
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}
