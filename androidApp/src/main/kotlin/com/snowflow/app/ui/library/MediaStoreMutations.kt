package com.snowflow.app.ui.library

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.snowflow.shared.domain.model.PlayableMedia

sealed interface PendingMediaMutation {
    data class Rename(
        val media: PlayableMedia,
        val newDisplayName: String,
    ) : PendingMediaMutation

    data class Delete(
        val media: PlayableMedia,
        val systemPerformsDelete: Boolean,
    ) : PendingMediaMutation

    data class DeleteBatch(
        val media: List<PlayableMedia>,
        val systemPerformsDelete: Boolean,
    ) : PendingMediaMutation
}

sealed interface MediaMutationResult {
    data object Completed : MediaMutationResult

    data class NeedsConsent(
        val intentSender: IntentSender,
        val pending: PendingMediaMutation,
    ) : MediaMutationResult

    data object Failed : MediaMutationResult
}

fun renameMediaFile(
    context: Context,
    media: PlayableMedia,
    newDisplayName: String,
    allowConsentRequest: Boolean = true,
): MediaMutationResult {
    val uri = Uri.parse(media.uri)
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, newDisplayName)
    }
    return try {
        if (context.contentResolver.update(uri, values, null, null) > 0) {
            MediaMutationResult.Completed
        } else {
            MediaMutationResult.Failed
        }
    } catch (error: SecurityException) {
        if (!allowConsentRequest) return MediaMutationResult.Failed
        val sender = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri)).intentSender
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                (error as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
            }
            else -> null
        }
        sender?.let {
            MediaMutationResult.NeedsConsent(
                intentSender = it,
                pending = PendingMediaMutation.Rename(media, newDisplayName),
            )
        } ?: MediaMutationResult.Failed
    }
}

fun deleteMediaFile(
    context: Context,
    media: PlayableMedia,
    allowConsentRequest: Boolean = true,
): MediaMutationResult {
    val uri = Uri.parse(media.uri)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && allowConsentRequest) {
        return MediaMutationResult.NeedsConsent(
            intentSender = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender,
            pending = PendingMediaMutation.Delete(media, systemPerformsDelete = true),
        )
    }
    return try {
        if (context.contentResolver.delete(uri, null, null) > 0) {
            MediaMutationResult.Completed
        } else {
            MediaMutationResult.Failed
        }
    } catch (error: SecurityException) {
        if (!allowConsentRequest || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return MediaMutationResult.Failed
        }
        val sender = (error as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender
        sender?.let {
            MediaMutationResult.NeedsConsent(
                intentSender = it,
                pending = PendingMediaMutation.Delete(media, systemPerformsDelete = false),
            )
        } ?: MediaMutationResult.Failed
    }
}

fun deleteMediaFiles(
    context: Context,
    media: List<PlayableMedia>,
): MediaMutationResult {
    val uniqueMedia = media.distinctBy(PlayableMedia::id)
    if (uniqueMedia.isEmpty()) return MediaMutationResult.Completed
    if (uniqueMedia.size == 1) return deleteMediaFile(context, uniqueMedia.first())
    val uris = uniqueMedia.map { Uri.parse(it.uri) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return MediaMutationResult.NeedsConsent(
            intentSender = MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender,
            pending = PendingMediaMutation.DeleteBatch(uniqueMedia, systemPerformsDelete = true),
        )
    }
    return try {
        val deleted = uris.count { uri -> context.contentResolver.delete(uri, null, null) > 0 }
        if (deleted == uris.size) MediaMutationResult.Completed else MediaMutationResult.Failed
    } catch (_: SecurityException) {
        MediaMutationResult.Failed
    }
}

fun completeMediaMutation(context: Context, pending: PendingMediaMutation): Boolean = when (pending) {
    is PendingMediaMutation.Rename -> {
        renameMediaFile(
            context = context,
            media = pending.media,
            newDisplayName = pending.newDisplayName,
            allowConsentRequest = false,
        ) == MediaMutationResult.Completed
    }
    is PendingMediaMutation.Delete -> {
        pending.systemPerformsDelete ||
            deleteMediaFile(context, pending.media, allowConsentRequest = false) == MediaMutationResult.Completed
    }
    is PendingMediaMutation.DeleteBatch -> pending.systemPerformsDelete
}
