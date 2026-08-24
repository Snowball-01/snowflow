package com.snowflow.app.ui.library

import android.Manifest
import android.app.Application
import android.content.ContentResolver
import android.content.ContentUris
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snowflow.shared.domain.model.MediaDetails
import com.snowflow.shared.domain.model.PlayableMedia
import com.snowflow.shared.domain.model.SourceType
import com.snowflow.shared.domain.usecase.HistoryPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class MediaAccessState {
    FULL,
    LIMITED,
    DENIED,
}

enum class LibraryLayoutMode {
    LIST,
    GRID,
}

enum class LibrarySortMode {
    NEWEST,
    OLDEST,
    NAME,
    DURATION,
}

data class DeviceMediaFolder(
    val id: String,
    val name: String,
    val videos: List<PlayableMedia>,
)

data class MediaPlaylist(
    val id: String,
    val name: String,
    val videoIds: List<String>,
)

data class DeviceMediaUiState(
    val access: MediaAccessState = MediaAccessState.DENIED,
    val videos: List<PlayableMedia> = emptyList(),
    val folders: List<DeviceMediaFolder> = emptyList(),
    val isLoading: Boolean = false,
    val showPermissionIntroduction: Boolean = false,
    val layoutMode: LibraryLayoutMode = LibraryLayoutMode.LIST,
    val sortMode: LibrarySortMode = LibrarySortMode.NEWEST,
    val playlists: List<MediaPlaylist> = emptyList(),
)

internal fun DeviceMediaUiState.withPlaybackHistory(history: List<PlayableMedia>): DeviceMediaUiState {
    if (history.isEmpty() || videos.isEmpty()) return this
    val historyById = history.associateBy(PlayableMedia::id)
    val historyByUri = history.associateBy(PlayableMedia::uri)

    fun merge(media: PlayableMedia): PlayableMedia {
        val stored = historyById[media.id] ?: historyByUri[media.uri] ?: return media
        val duration = media.durationMs.takeIf { it > 0 } ?: stored.durationMs
        val position = stored.lastPlaybackPositionMs
            .coerceAtLeast(0)
            .let { if (duration > 0) it.coerceAtMost(duration) else it }
        return media.copy(
            durationMs = duration,
            lastPlaybackPositionMs = position,
            lastPlayedAtEpochMs = stored.lastPlayedAtEpochMs,
            completionPercentage = HistoryPolicy.completionPercentage(position, duration),
        )
    }

    return copy(
        videos = videos.map(::merge),
        folders = folders.map { folder -> folder.copy(videos = folder.videos.map(::merge)) },
    )
}

class DeviceMediaViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val preferences = application.getSharedPreferences(PREFERENCES_NAME, Application.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(
        DeviceMediaUiState(
            access = application.mediaAccessState(),
            showPermissionIntroduction = application.mediaAccessState() == MediaAccessState.DENIED &&
                !preferences.getBoolean(KEY_PERMISSION_INTRO_SHOWN, false),
            layoutMode = preferences.enumValue(KEY_LAYOUT_MODE, LibraryLayoutMode.LIST),
            sortMode = preferences.enumValue(KEY_SORT_MODE, LibrarySortMode.NEWEST),
            playlists = preferences.readPlaylists(),
        ),
    )
    private var scanJob: Job? = null

    val state: StateFlow<DeviceMediaUiState> = mutableState.asStateFlow()

    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleScan(MEDIA_CHANGE_DEBOUNCE_MS)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleScan(MEDIA_CHANGE_DEBOUNCE_MS)
        }
    }

    init {
        resolver.registerContentObserver(videoCollection(), true, mediaObserver)
        refreshPermissionAndLibrary()
    }

    fun acknowledgePermissionIntroduction() {
        preferences.edit().putBoolean(KEY_PERMISSION_INTRO_SHOWN, true).apply()
        mutableState.update { it.copy(showPermissionIntroduction = false) }
    }

    fun refreshPermissionAndLibrary() {
        val access = getApplication<Application>().mediaAccessState()
        mutableState.update { current ->
            current.copy(
                access = access,
                videos = if (access == MediaAccessState.DENIED) emptyList() else current.videos,
                folders = if (access == MediaAccessState.DENIED) emptyList() else current.folders,
                isLoading = access != MediaAccessState.DENIED,
                showPermissionIntroduction = current.showPermissionIntroduction && access == MediaAccessState.DENIED,
            )
        }
        if (access == MediaAccessState.DENIED) {
            scanJob?.cancel()
        } else {
            scheduleScan()
        }
    }

    fun setLayoutMode(mode: LibraryLayoutMode) {
        preferences.edit().putString(KEY_LAYOUT_MODE, mode.name).apply()
        mutableState.update { it.copy(layoutMode = mode) }
    }

    fun setSortMode(mode: LibrarySortMode) {
        preferences.edit().putString(KEY_SORT_MODE, mode.name).apply()
        mutableState.update { it.copy(sortMode = mode) }
    }

    fun createPlaylist(name: String, initialVideoIds: Collection<String> = emptyList()) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) return
        val playlist = MediaPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmedName,
            videoIds = initialVideoIds.filter(String::isNotBlank).distinct(),
        )
        updatePlaylists { current -> current + playlist }
    }

    fun addToPlaylist(playlistId: String, videoId: String) {
        updatePlaylists { playlists ->
            playlists.map { playlist ->
                if (playlist.id == playlistId && videoId !in playlist.videoIds) {
                    playlist.copy(videoIds = playlist.videoIds + videoId)
                } else {
                    playlist
                }
            }
        }
    }

    fun addManyToPlaylist(playlistId: String, videoIds: Collection<String>) {
        val idsToAdd = videoIds.filter(String::isNotBlank).toSet()
        if (idsToAdd.isEmpty()) return
        updatePlaylists { playlists ->
            playlists.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(videoIds = (playlist.videoIds + idsToAdd).distinct())
                } else {
                    playlist
                }
            }
        }
    }

    fun removeFromPlaylist(playlistId: String, videoId: String) {
        updatePlaylists { playlists ->
            playlists.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(videoIds = playlist.videoIds - videoId)
                } else {
                    playlist
                }
            }
        }
    }

    fun renamePlaylist(playlistId: String, name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) return
        updatePlaylists { playlists ->
            playlists.map { playlist ->
                if (playlist.id == playlistId) playlist.copy(name = trimmedName) else playlist
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        updatePlaylists { playlists -> playlists.filterNot { it.id == playlistId } }
    }

    fun removeMediaFromPlaylists(videoId: String) {
        updatePlaylists { playlists ->
            playlists.map { playlist -> playlist.copy(videoIds = playlist.videoIds - videoId) }
        }
    }

    fun removeMediaFromPlaylists(videoIds: Collection<String>) {
        val idsToRemove = videoIds.toSet()
        if (idsToRemove.isEmpty()) return
        updatePlaylists { playlists ->
            playlists.map { playlist -> playlist.copy(videoIds = playlist.videoIds - idsToRemove) }
        }
    }

    override fun onCleared() {
        resolver.unregisterContentObserver(mediaObserver)
        super.onCleared()
    }

    private fun scheduleScan(delayMs: Long = 0L) {
        if (getApplication<Application>().mediaAccessState() == MediaAccessState.DENIED) return
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            mutableState.update { it.copy(isLoading = it.videos.isEmpty()) }
            val videos = runCatching {
                withContext(Dispatchers.IO) { resolver.queryDeviceVideos() }
            }.getOrElse {
                refreshPermissionAfterQueryFailure()
                return@launch
            }
            val folders = videos
                .groupBy { it.folderId }
                .map { (folderId, folderVideos) ->
                    DeviceMediaFolder(
                        id = folderId,
                        name = folderVideos.first().folderName,
                        videos = folderVideos.map(IndexedVideo::media),
                    )
                }
                .sortedWith(
                    compareByDescending<DeviceMediaFolder> { it.name.equals("Download", ignoreCase = true) }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
            mutableState.update {
                it.copy(
                    access = getApplication<Application>().mediaAccessState(),
                    videos = videos.map(IndexedVideo::media),
                    folders = folders,
                    isLoading = false,
                )
            }
        }
    }

    private fun refreshPermissionAfterQueryFailure() {
        val access = getApplication<Application>().mediaAccessState()
        mutableState.update {
            it.copy(
                access = access,
                videos = if (access == MediaAccessState.DENIED) emptyList() else it.videos,
                folders = if (access == MediaAccessState.DENIED) emptyList() else it.folders,
                isLoading = false,
            )
        }
    }

    private fun updatePlaylists(transform: (List<MediaPlaylist>) -> List<MediaPlaylist>) {
        val updated = transform(mutableState.value.playlists)
        preferences.writePlaylists(updated)
        mutableState.update { it.copy(playlists = updated) }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DeviceMediaViewModel(application) as T
    }

    private data class IndexedVideo(
        val media: PlayableMedia,
        val folderId: String,
        val folderName: String,
    )

    private fun ContentResolver.queryDeviceVideos(): List<IndexedVideo> {
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.BUCKET_ID)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            }
        }.toTypedArray()
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Video.Media.IS_PENDING} = 0"
        } else {
            null
        }
        val result = mutableListOf<IndexedVideo>()

        query(
            videoCollection(),
            projection,
            selection,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val addedColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val bucketIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
            val bucketNameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val contentUri = ContentUris.withAppendedId(videoCollection(), id)
                val relativePath = pathColumn.takeIf { it >= 0 && !cursor.isNull(it) }
                    ?.let(cursor::getString)
                    ?.trimEnd('/')
                val bucketName = bucketNameColumn.takeIf { !cursor.isNull(it) }
                    ?.let(cursor::getString)
                val folderName = relativePath
                    ?.substringAfterLast('/')
                    ?.takeIf(String::isNotBlank)
                    ?: bucketName?.takeIf(String::isNotBlank)
                    ?: DEFAULT_FOLDER_NAME
                val bucketId = bucketIdColumn.takeIf { !cursor.isNull(it) }
                    ?.let(cursor::getString)
                val folderId = relativePath?.takeIf(String::isNotBlank)
                    ?: bucketId?.takeIf(String::isNotBlank)
                    ?: folderName
                val createdAt = cursor.getLong(addedColumn).coerceAtLeast(0L) * 1_000L
                val fileSize = sizeColumn.takeIf { !cursor.isNull(it) }?.let(cursor::getLong)
                val duration = durationColumn.takeIf { !cursor.isNull(it) }
                    ?.let(cursor::getLong)
                    ?.coerceAtLeast(0L)
                    ?: 0L
                val title = cursor.getString(nameColumn)?.takeIf(String::isNotBlank) ?: "Video"

                result += IndexedVideo(
                    media = PlayableMedia(
                        id = contentUri.toString(),
                        title = title,
                        uri = contentUri.toString(),
                        sourceType = SourceType.LOCAL,
                        durationMs = duration,
                        createdAtEpochMs = createdAt,
                        lastPlayedAtEpochMs = createdAt,
                        details = MediaDetails(fileSizeBytes = fileSize),
                    ),
                    folderId = folderId,
                    folderName = folderName,
                )
            }
        }
        return result
    }

    private companion object {
        const val PREFERENCES_NAME = "device_media_library"
        const val KEY_PERMISSION_INTRO_SHOWN = "permission_intro_shown"
        const val KEY_LAYOUT_MODE = "layout_mode"
        const val KEY_SORT_MODE = "sort_mode"
        const val MEDIA_CHANGE_DEBOUNCE_MS = 350L
        const val DEFAULT_FOLDER_NAME = "Videos"
    }
}

private fun android.content.SharedPreferences.readPlaylists(): List<MediaPlaylist> = runCatching {
    val array = JSONArray(getString("playlists", "[]"))
    buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val videoArray = item.optJSONArray("videoIds") ?: JSONArray()
            val videoIds = buildList {
                for (videoIndex in 0 until videoArray.length()) {
                    videoArray.optString(videoIndex).takeIf(String::isNotBlank)?.let(::add)
                }
            }
            val id = item.optString("id")
            val name = item.optString("name")
            if (id.isNotBlank() && name.isNotBlank()) {
                add(MediaPlaylist(id = id, name = name, videoIds = videoIds.distinct()))
            }
        }
    }
}.getOrDefault(emptyList())

private fun android.content.SharedPreferences.writePlaylists(playlists: List<MediaPlaylist>) {
    val array = JSONArray()
    playlists.forEach { playlist ->
        array.put(
            JSONObject()
                .put("id", playlist.id)
                .put("name", playlist.name)
                .put("videoIds", JSONArray(playlist.videoIds)),
        )
    }
    edit().putString("playlists", array.toString()).apply()
}

private inline fun <reified T : Enum<T>> android.content.SharedPreferences.enumValue(
    key: String,
    defaultValue: T,
): T = getString(key, null)
    ?.let { stored -> enumValues<T>().firstOrNull { it.name == stored } }
    ?: defaultValue

fun mediaPermissionsToRequest(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_VIDEO,
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun Application.mediaAccessState(): MediaAccessState = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        hasPermission(Manifest.permission.READ_MEDIA_VIDEO) -> MediaAccessState.FULL
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        hasPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccessState.LIMITED
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
        hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccessState.FULL
    else -> MediaAccessState.DENIED
}

private fun Application.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun videoCollection(): Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
} else {
    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
}
