package com.snowflow.app.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Small, bounded frame cache used only while the user scrubs. Frame extraction is serialized so a
 * fast finger cannot create a queue of expensive decoder requests.
 */
internal class SeekPreviewProvider(
    context: Context,
    private val source: String,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val cache = LruCache<Long, Bitmap>(MAX_CACHED_FRAMES)
    private val mutex = Mutex()
    private var retriever: MediaMetadataRetriever? = null
    private var failed = false

    suspend fun frameAt(positionMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val bucket = (positionMs.coerceAtLeast(0) / CACHE_BUCKET_MS) * CACHE_BUCKET_MS
        cache.get(bucket)?.let { return@withContext it }
        mutex.withLock {
            cache.get(bucket)?.let { return@withLock it }
            if (failed) return@withLock null
            runCatching {
                val activeRetriever = retriever ?: MediaMetadataRetriever().also { created ->
                    val uri = Uri.parse(source)
                    if (uri.scheme == "content" || uri.scheme == "file") {
                        created.setDataSource(appContext, uri)
                    } else {
                        created.setDataSource(source, emptyMap())
                    }
                    retriever = created
                }
                val frame = activeRetriever.getFrameAtTime(
                    bucket * 1_000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: return@runCatching null
                val scale = minOf(
                    1f,
                    MAX_PREVIEW_WIDTH_PX / frame.width.toFloat(),
                    MAX_PREVIEW_HEIGHT_PX / frame.height.toFloat(),
                )
                val preview = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        frame,
                        (frame.width * scale).toInt().coerceAtLeast(1),
                        (frame.height * scale).toInt().coerceAtLeast(1),
                        true,
                    ).also { if (it !== frame) frame.recycle() }
                } else {
                    frame
                }
                cache.put(bucket, preview)
                preview
            }.getOrElse {
                failed = true
                null
            }
        }
    }

    override fun close() {
        runCatching { retriever?.release() }
        retriever = null
        cache.evictAll()
    }

    private companion object {
        const val CACHE_BUCKET_MS = 1_000L
        const val MAX_CACHED_FRAMES = 18
        const val MAX_PREVIEW_WIDTH_PX = 480f
        const val MAX_PREVIEW_HEIGHT_PX = 270f
    }
}
