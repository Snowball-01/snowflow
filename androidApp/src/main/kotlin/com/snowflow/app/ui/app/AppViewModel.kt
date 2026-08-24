package com.snowflow.app.ui.app

import android.app.Application
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.snowflow.shared.domain.error.SnowFlowError
import com.snowflow.shared.domain.model.MediaDetails
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import com.snowflow.shared.util.UrlValidationResult
import com.snowflow.shared.util.UrlValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableCurrentMedia = MutableStateFlow<PlayableMedia?>(null)
    private val mutableUserError = MutableStateFlow<SnowFlowError?>(null)

    val currentMedia: StateFlow<PlayableMedia?> = mutableCurrentMedia.asStateFlow()
    val userError: StateFlow<SnowFlowError?> = mutableUserError.asStateFlow()

    fun play(media: PlayableMedia) {
        mutableCurrentMedia.value = media
        mutableUserError.value = null
    }

    fun openNetworkUrl(input: String): SnowFlowError? {
        val validated = UrlValidator.validate(input)
        if (validated !is UrlValidationResult.Valid) return SnowFlowError.InvalidUrl

        val now = System.currentTimeMillis()
        val uri = Uri.parse(validated.normalizedUrl)
        val title = uri.lastPathSegment
            ?.substringBefore('?')
            ?.takeIf(String::isNotBlank)
            ?: uri.host
            ?: "Network media"
        play(
            PlayableMedia(
                id = validated.normalizedUrl,
                title = title,
                uri = validated.normalizedUrl,
                sourceType = SourceType.NETWORK,
                createdAtEpochMs = now,
                lastPlayedAtEpochMs = now,
            ),
        )
        return null
    }

    fun openLocalUri(uri: Uri): SnowFlowError? {
        val resolver = getApplication<Application>().contentResolver
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val metadata = runCatching {
            resolver.query(uri, DISPLAY_COLUMNS, null, null, null)?.use { cursor -> cursor.readMetadata() }
        }.getOrNull()
        val title = metadata?.first?.takeIf(String::isNotBlank)
            ?: uri.lastPathSegment
            ?: "Local media"
        val now = System.currentTimeMillis()
        play(
            PlayableMedia(
                id = uri.toString(),
                title = title,
                uri = uri.toString(),
                sourceType = SourceType.LOCAL,
                createdAtEpochMs = now,
                lastPlayedAtEpochMs = now,
                details = MediaDetails(fileSizeBytes = metadata?.second),
            ),
        )
        return null
    }

    fun showError(error: SnowFlowError) {
        mutableUserError.value = error
    }

    fun consumeError() {
        mutableUserError.value = null
    }

    private fun Cursor.readMetadata(): Pair<String?, Long?> {
        if (!moveToFirst()) return null to null
        val name = getColumnIndex(OpenableColumns.DISPLAY_NAME)
            .takeIf { it >= 0 }
            ?.let(::getString)
        val size = getColumnIndex(OpenableColumns.SIZE)
            .takeIf { it >= 0 && !isNull(it) }
            ?.let(::getLong)
        return name to size
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AppViewModel(application) as T
    }

    private companion object {
        val DISPLAY_COLUMNS = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    }
}
