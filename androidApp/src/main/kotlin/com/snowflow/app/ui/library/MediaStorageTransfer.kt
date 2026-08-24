package com.snowflow.app.ui.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.snowflow.shared.domain.model.PlayableMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class MediaTransferMode {
    COPY,
    MOVE,
}

data class MediaTransferResult(
    val copiedMedia: List<PlayableMedia>,
    val failedCount: Int,
)

suspend fun copyMediaToDirectory(
    context: Context,
    media: List<PlayableMedia>,
    destinationTreeUri: Uri,
): MediaTransferResult = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val destinationDirectory = runCatching {
        DocumentsContract.buildDocumentUriUsingTree(
            destinationTreeUri,
            DocumentsContract.getTreeDocumentId(destinationTreeUri),
        )
    }.getOrNull() ?: return@withContext MediaTransferResult(emptyList(), media.size)

    val copied = mutableListOf<PlayableMedia>()
    var failed = 0
    media.distinctBy(PlayableMedia::id).forEach { item ->
        val sourceUri = Uri.parse(item.uri)
        val mimeType = resolver.getType(sourceUri) ?: "video/*"
        val destinationUri = runCatching {
            DocumentsContract.createDocument(resolver, destinationDirectory, mimeType, item.title)
        }.getOrNull()
        if (destinationUri == null) {
            failed += 1
            return@forEach
        }

        val succeeded = runCatching {
            resolver.openInputStream(sourceUri).use { input ->
                requireNotNull(input) { "Unable to read source media" }
                resolver.openOutputStream(destinationUri, "w").use { output ->
                    requireNotNull(output) { "Unable to write destination media" }
                    input.copyTo(output)
                }
            }
        }.isSuccess
        if (succeeded) {
            copied += item
        } else {
            failed += 1
            runCatching { DocumentsContract.deleteDocument(resolver, destinationUri) }
        }
    }
    MediaTransferResult(copiedMedia = copied, failedCount = failed)
}
