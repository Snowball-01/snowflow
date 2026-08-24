package com.snowflow.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.snowflow.app.ui.components.MediaArtwork
import com.snowflow.app.ui.components.formatDuration
import com.snowflow.app.ui.theme.SnowFlowDimens
import com.snowflow.shared.domain.model.PlayableMedia
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    state: DeviceMediaUiState,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onLayoutModeChange: (LibraryLayoutMode) -> Unit,
    onSortModeChange: (LibrarySortMode) -> Unit,
    onPlay: (PlayableMedia) -> Unit,
    onShare: (PlayableMedia) -> Unit,
    onShareSelection: (List<PlayableMedia>) -> Unit,
    onRenameMedia: (PlayableMedia, String) -> Unit,
    onDeleteMedia: (PlayableMedia) -> Unit,
    onDeleteSelection: (List<PlayableMedia>) -> Unit,
    onCopySelection: (List<PlayableMedia>) -> Unit,
    onMoveSelection: (List<PlayableMedia>) -> Unit,
    onCreatePlaylist: (String, List<PlayableMedia>) -> Unit,
    onAddToPlaylist: (String, PlayableMedia) -> Unit,
    onRemoveFromPlaylist: (String, PlayableMedia) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSortSheet by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedMediaIds by remember { mutableStateOf(emptySet<String>()) }
    var detailsMedia by remember { mutableStateOf<PlayableMedia?>(null) }
    var actionMedia by remember { mutableStateOf<PlayableMedia?>(null) }
    var playlistSelection by remember { mutableStateOf<List<PlayableMedia>?>(null) }
    var renameMedia by remember { mutableStateOf<PlayableMedia?>(null) }
    var deleteMedia by remember { mutableStateOf<PlayableMedia?>(null) }
    var deleteSelection by remember { mutableStateOf<List<PlayableMedia>?>(null) }
    var createPlaylistForMedia by remember { mutableStateOf(emptyList<PlayableMedia>()) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistActions by remember { mutableStateOf<MediaPlaylist?>(null) }
    var renamePlaylist by remember { mutableStateOf<MediaPlaylist?>(null) }
    var deletePlaylist by remember { mutableStateOf<MediaPlaylist?>(null) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    val selectedFolder = remember(selectedFolderId, state.folders) {
        state.folders.firstOrNull { folderCollectionId(it.id) == selectedFolderId }
    }
    val selectedPlaylist = remember(selectedFolderId, state.playlists) {
        state.playlists.firstOrNull { playlistCollectionId(it.id) == selectedFolderId }
    }
    val folderNames = remember(state.folders) {
        buildMap {
            state.folders.forEach { folder ->
                folder.videos.forEach { media -> put(media.id, folder.name) }
            }
        }
    }
    val baseVideos = when {
        selectedFolderId == null || selectedFolderId == ALL_VIDEOS_ID -> state.videos
        selectedPlaylist != null -> {
            val videosById = state.videos.associateBy(PlayableMedia::id)
            selectedPlaylist.videoIds.mapNotNull(videosById::get)
        }
        else -> selectedFolder?.videos.orEmpty()
    }
    val visibleVideos = remember(baseVideos, searchQuery, state.sortMode) {
        baseVideos
            .filter { media ->
                searchQuery.isBlank() || media.title.contains(searchQuery.trim(), ignoreCase = true)
            }
            .sortedFor(state.sortMode)
    }
    val showingVideos = selectedFolderId != null || searchQuery.isNotBlank()
    val gridMode = showingVideos && state.layoutMode == LibraryLayoutMode.GRID
    val selectedMedia = remember(visibleVideos, selectedMediaIds) {
        visibleVideos.filter { it.id in selectedMediaIds }
    }
    val toggleSelection: (PlayableMedia) -> Unit = { media ->
        selectedMediaIds = if (media.id in selectedMediaIds) {
            selectedMediaIds - media.id
        } else {
            selectedMediaIds + media.id
        }
    }
    val closeSelection = {
        selectionMode = false
        selectedMediaIds = emptySet()
    }

    BackHandler(enabled = selectionMode || selectedFolderId != null || searchQuery.isNotBlank() || searchVisible) {
        when {
            selectionMode -> closeSelection()
            searchQuery.isNotBlank() -> searchQuery = ""
            searchVisible -> searchVisible = false
            else -> selectedFolderId = null
        }
    }
    LaunchedEffect(selectedFolderId, state.folders, state.playlists) {
        if (
            selectedFolderId != null &&
            selectedFolderId != ALL_VIDEOS_ID &&
            selectedFolder == null &&
            selectedPlaylist == null
        ) {
            selectedFolderId = null
        }
    }
    LaunchedEffect(selectedFolderId) {
        closeSelection()
    }
    LaunchedEffect(visibleVideos.map(PlayableMedia::id)) {
        selectedMediaIds = selectedMediaIds.intersect(visibleVideos.map(PlayableMedia::id).toSet())
    }
    LaunchedEffect(searchVisible) {
        if (searchVisible) searchFocusRequester.requestFocus()
    }

    Box(modifier = modifier) {
        LazyVerticalGrid(
        columns = if (gridMode) GridCells.Fixed(2) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = SnowFlowDimens.screenPadding,
            top = 18.dp,
            end = SnowFlowDimens.screenPadding,
            bottom = if (selectionMode) 126.dp else 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (gridMode) 14.dp else 2.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            LibraryHeader(
                title = when (selectedFolderId) {
                    ALL_VIDEOS_ID -> "All videos"
                    null -> "Library"
                    else -> selectedPlaylist?.name ?: selectedFolder?.name.orEmpty()
                },
                subtitle = when {
                    selectedFolderId != null -> videoCountLabel(baseVideos.size)
                    searchQuery.isNotBlank() -> videoCountLabel(visibleVideos.size)
                    else -> "Videos on this device"
                },
                canNavigateBack = selectedFolderId != null,
                controlsEnabled = state.access != MediaAccessState.DENIED,
                layoutMode = state.layoutMode,
                searchVisible = searchVisible,
                searchQuery = searchQuery,
                searchFocusRequester = searchFocusRequester,
                onBack = {
                    selectedFolderId = null
                    searchQuery = ""
                },
                onSearchToggle = {
                    searchVisible = !searchVisible
                    if (!searchVisible) {
                        searchQuery = ""
                        keyboardController?.hide()
                    }
                },
                onSearchChange = { searchQuery = it },
                onSort = { showSortSheet = true },
                onLayoutToggle = {
                    onLayoutModeChange(
                        if (state.layoutMode == LibraryLayoutMode.LIST) {
                            LibraryLayoutMode.GRID
                        } else {
                            LibraryLayoutMode.LIST
                        },
                    )
                },
                selectionMode = selectionMode,
                selectedCount = selectedMedia.size,
                totalCount = visibleVideos.size,
                canSelect = showingVideos && visibleVideos.isNotEmpty(),
                onEnterSelection = { selectionMode = true },
                onCloseSelection = closeSelection,
                onSelectAll = {
                    val visibleIds = visibleVideos.map(PlayableMedia::id).toSet()
                    selectedMediaIds = if (visibleIds.isNotEmpty() && visibleIds.all(selectedMediaIds::contains)) {
                        emptySet()
                    } else {
                        visibleIds
                    }
                },
            )
        }

        if (state.access == MediaAccessState.DENIED) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                MediaPermissionCard(
                    onRequestPermission = onRequestPermission,
                    onOpenSettings = onOpenSettings,
                )
            }
        } else if (showingVideos) {
            if (visibleVideos.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LibraryEmptyState(
                        title = if (searchQuery.isBlank()) "No videos here" else "No matches",
                        message = if (searchQuery.isBlank()) {
                            "New videos in this folder will appear automatically."
                        } else {
                            "Try a different video name."
                        },
                    )
                }
            } else {
                items(visibleVideos, key = PlayableMedia::id) { media ->
                    if (gridMode) {
                        LibraryMediaGridCard(
                            media = media,
                            folderName = folderNames[media.id].orEmpty(),
                            selectionMode = selectionMode,
                            selected = media.id in selectedMediaIds,
                            onPlay = { if (selectionMode) toggleSelection(media) else onPlay(media) },
                            onLongClick = {
                                selectionMode = true
                                selectedMediaIds = selectedMediaIds + media.id
                            },
                            onMore = { actionMedia = media },
                        )
                    } else {
                        LibraryMediaRow(
                            media = media,
                            folderName = folderNames[media.id].orEmpty(),
                            selectionMode = selectionMode,
                            selected = media.id in selectedMediaIds,
                            onPlay = { if (selectionMode) toggleSelection(media) else onPlay(media) },
                            onLongClick = {
                                selectionMode = true
                                selectedMediaIds = selectedMediaIds + media.id
                            },
                            onMore = { actionMedia = media },
                        )
                    }
                }
            }
        } else {
            if (state.access == MediaAccessState.LIMITED) {
                item {
                    Column {
                        LimitedAccessBanner(
                            onRequestPermission = onRequestPermission,
                            onOpenSettings = onOpenSettings,
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Playlists",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            createPlaylistForMedia = emptyList()
                            showCreatePlaylistDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New")
                    }
                }
            }
            if (state.playlists.isEmpty()) {
                item {
                    EmptyPlaylistsCard(
                        onCreate = {
                            createPlaylistForMedia = emptyList()
                            showCreatePlaylistDialog = true
                        },
                    )
                }
            } else {
                items(state.playlists, key = MediaPlaylist::id) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        videoCount = playlist.videoIds.count { videoId -> state.videos.any { it.id == videoId } },
                        onClick = { selectedFolderId = playlistCollectionId(playlist.id) },
                        onMore = { playlistActions = playlist },
                    )
                }
            }
            item {
                Text(
                    "Folders",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 22.dp, bottom = 8.dp),
                )
            }
            if (state.isLoading && state.videos.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.videos.isEmpty()) {
                item {
                    LibraryEmptyState(
                        title = "No videos yet",
                        message = "Downloaded videos will appear here automatically.",
                    )
                }
            } else {
                item {
                    FolderRow(
                        name = "All videos",
                        videoCount = state.videos.size,
                        isAllVideos = true,
                        onClick = { selectedFolderId = ALL_VIDEOS_ID },
                    )
                }
                items(state.folders, key = DeviceMediaFolder::id) { folder ->
                    FolderRow(
                        name = folder.name,
                        videoCount = folder.videos.size,
                        onClick = { selectedFolderId = folderCollectionId(folder.id) },
                    )
                }
            }
        }
        }

        AnimatedVisibility(
            visible = selectionMode && showingVideos,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            SelectionActionBar(
                selectedCount = selectedMedia.size,
                onPlaylist = { if (selectedMedia.isNotEmpty()) playlistSelection = selectedMedia },
                onShare = {
                    if (selectedMedia.isNotEmpty()) onShareSelection(selectedMedia)
                    closeSelection()
                },
                onCopy = {
                    if (selectedMedia.isNotEmpty()) onCopySelection(selectedMedia)
                    closeSelection()
                },
                onMove = {
                    if (selectedMedia.isNotEmpty()) onMoveSelection(selectedMedia)
                    closeSelection()
                },
                onDelete = { if (selectedMedia.isNotEmpty()) deleteSelection = selectedMedia },
            )
        }
    }

    if (showSortSheet) {
        SortVideosSheet(
            selected = state.sortMode,
            onSelect = {
                onSortModeChange(it)
                showSortSheet = false
            },
            onDismiss = { showSortSheet = false },
        )
    }

    detailsMedia?.let { media ->
        MediaDetailsDialog(
            media = media,
            folderName = folderNames[media.id].orEmpty(),
            onDismiss = { detailsMedia = null },
        )
    }

    actionMedia?.let { media ->
        MediaActionSheet(
            media = media,
            isInPlaylist = selectedPlaylist != null,
            onDismiss = { actionMedia = null },
            onPlay = {
                actionMedia = null
                onPlay(media)
            },
            onAddToPlaylist = {
                actionMedia = null
                playlistSelection = listOf(media)
            },
            onShare = {
                actionMedia = null
                onShare(media)
            },
            onRename = {
                actionMedia = null
                renameMedia = media
            },
            onDetails = {
                actionMedia = null
                detailsMedia = media
            },
            onDelete = {
                actionMedia = null
                deleteMedia = media
            },
            onRemoveFromPlaylist = selectedPlaylist?.let { playlist ->
                {
                    actionMedia = null
                    onRemoveFromPlaylist(playlist.id, media)
                }
            },
        )
    }

    playlistSelection?.let { media ->
        AddToPlaylistSheet(
            media = media,
            playlists = state.playlists,
            onDismiss = { playlistSelection = null },
            onCreatePlaylist = {
                playlistSelection = null
                createPlaylistForMedia = media
                showCreatePlaylistDialog = true
            },
            onAdd = { playlist ->
                media.forEach { selected -> onAddToPlaylist(playlist.id, selected) }
                playlistSelection = null
                closeSelection()
            },
        )
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = "New playlist",
            initialName = "",
            existingNames = state.playlists.map(MediaPlaylist::name),
            confirmLabel = "Create",
            onDismiss = {
                showCreatePlaylistDialog = false
                createPlaylistForMedia = emptyList()
            },
            onConfirm = { name ->
                onCreatePlaylist(name, createPlaylistForMedia)
                showCreatePlaylistDialog = false
                createPlaylistForMedia = emptyList()
                closeSelection()
            },
        )
    }

    renameMedia?.let { media ->
        RenameMediaDialog(
            media = media,
            onDismiss = { renameMedia = null },
            onConfirm = { newName ->
                onRenameMedia(media, newName)
                renameMedia = null
            },
        )
    }

    deleteMedia?.let { media ->
        ConfirmDeleteDialog(
            title = "Delete video?",
            message = "${media.title} will be permanently removed from this device.",
            onDismiss = { deleteMedia = null },
            onConfirm = {
                onDeleteMedia(media)
                deleteMedia = null
            },
        )
    }

    deleteSelection?.let { media ->
        ConfirmDeleteDialog(
            title = "Delete ${videoCountLabel(media.size)}?",
            message = "The selected videos will be permanently removed from this device.",
            onDismiss = { deleteSelection = null },
            onConfirm = {
                onDeleteSelection(media)
                deleteSelection = null
                closeSelection()
            },
        )
    }

    playlistActions?.let { playlist ->
        PlaylistActionSheet(
            playlist = playlist,
            onDismiss = { playlistActions = null },
            onRename = {
                playlistActions = null
                renamePlaylist = playlist
            },
            onDelete = {
                playlistActions = null
                deletePlaylist = playlist
            },
        )
    }

    renamePlaylist?.let { playlist ->
        PlaylistNameDialog(
            title = "Rename playlist",
            initialName = playlist.name,
            existingNames = state.playlists.filterNot { it.id == playlist.id }.map(MediaPlaylist::name),
            confirmLabel = "Save",
            onDismiss = { renamePlaylist = null },
            onConfirm = { name ->
                onRenamePlaylist(playlist.id, name)
                renamePlaylist = null
            },
        )
    }

    deletePlaylist?.let { playlist ->
        ConfirmDeleteDialog(
            title = "Delete playlist?",
            message = "${playlist.name} will be removed. Its videos will stay on your device.",
            onDismiss = { deletePlaylist = null },
            onConfirm = {
                onDeletePlaylist(playlist.id)
                deletePlaylist = null
            },
        )
    }
}

@Composable
private fun LibraryHeader(
    title: String,
    subtitle: String,
    canNavigateBack: Boolean,
    controlsEnabled: Boolean,
    layoutMode: LibraryLayoutMode,
    searchVisible: Boolean,
    searchQuery: String,
    searchFocusRequester: FocusRequester,
    onBack: () -> Unit,
    onSearchToggle: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSort: () -> Unit,
    onLayoutToggle: () -> Unit,
    selectionMode: Boolean,
    selectedCount: Int,
    totalCount: Int,
    canSelect: Boolean,
    onEnterSelection: () -> Unit,
    onCloseSelection: () -> Unit,
    onSelectAll: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                IconButton(onClick = onCloseSelection) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close selection")
                }
            } else if (canNavigateBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to folders")
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (selectionMode) "$selectedCount selected" else title,
                    style = if (canNavigateBack || selectionMode) {
                        MaterialTheme.typography.headlineMedium
                    } else {
                        MaterialTheme.typography.headlineLarge
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (selectionMode) videoCountLabel(totalCount) else subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selectionMode) {
                IconButton(onClick = onSelectAll, enabled = totalCount > 0) {
                    Icon(Icons.Rounded.SelectAll, contentDescription = "Select all videos")
                }
            } else if (controlsEnabled) {
                if (canSelect) {
                    IconButton(onClick = onEnterSelection) {
                        Icon(Icons.Rounded.Checklist, contentDescription = "Select videos")
                    }
                }
                IconButton(onClick = onSearchToggle) {
                    Icon(
                        if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (searchVisible) "Close search" else "Search videos",
                    )
                }
                IconButton(onClick = onSort) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort videos")
                }
                IconButton(onClick = onLayoutToggle) {
                    Icon(
                        if (layoutMode == LibraryLayoutMode.LIST) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                        contentDescription = if (layoutMode == LibraryLayoutMode.LIST) "Use grid view" else "Use list view",
                    )
                }
            }
        }
        AnimatedVisibility(visible = searchVisible && controlsEnabled && !selectionMode) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .focusRequester(searchFocusRequester),
                placeholder = { Text("Search videos") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
            )
        }
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
fun InitialMediaPermissionDialog(
    onAllow: () -> Unit,
    onNotNow: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onNotNow,
        icon = {
            Icon(
                Icons.Rounded.VideoLibrary,
                contentDescription = null,
                modifier = Modifier.size(42.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("See all your videos") },
        text = {
            Text(
                "Allow SnowFlow to find and play videos saved on this device. " +
                    "New downloads will appear in your Library automatically.",
            )
        },
        confirmButton = { Button(onClick = onAllow) { Text("Allow videos") } },
        dismissButton = { TextButton(onClick = onNotNow) { Text("Not now") } },
    )
}

@Composable
private fun FolderRow(
    name: String,
    videoCount: Int,
    onClick: () -> Unit,
    isAllVideos: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(66.dp).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isAllVideos) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    videoCount.toString(),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Column(Modifier.padding(start = 16.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                videoCountLabel(videoCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: MediaPlaylist,
    videoCount: Int,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(66.dp).clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                modifier = Modifier.size(39.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                videoCountLabel(videoCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MediaMoreButton(onClick = onMore)
    }
}

@Composable
private fun EmptyPlaylistsCard(onCreate: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onCreate),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.PlaylistAdd,
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text("Create your first playlist", fontWeight = FontWeight.SemiBold)
                Text(
                    "Group videos for quick playback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryMediaRow(
    media: PlayableMedia,
    folderName: String,
    selectionMode: Boolean,
    selected: Boolean,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f) else Color.Transparent,
            )
            .combinedClickable(onClick = onPlay, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(124.dp).aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(13.dp)),
        ) {
            MediaArtwork(media = media, modifier = Modifier.fillMaxSize(), showPlayBadge = false)
            DurationBadge(media.durationMs, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            WatchedProgressBar(media = media, modifier = Modifier.align(Alignment.BottomCenter))
            if (selected) SelectionCheck(Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                media.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                mediaMetadata(media, folderName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WatchedProgressLabel(media)
        }
        if (!selectionMode) MediaMoreButton(onClick = onMore)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryMediaGridCard(
    media: PlayableMedia,
    folderName: String,
    selectionMode: Boolean,
    selected: Boolean,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onPlay, onLongClick = onLongClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 6.dp else 2.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            MediaArtwork(media = media, modifier = Modifier.fillMaxSize(), showPlayBadge = false)
            DurationBadge(media.durationMs, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            WatchedProgressBar(media = media, modifier = Modifier.align(Alignment.BottomCenter))
            if (selected) SelectionCheck(Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    media.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    mediaMetadata(media, folderName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WatchedProgressLabel(media, compact = true)
            }
            if (!selectionMode) MediaMoreButton(onClick = onMore)
        }
    }
}

@Composable
private fun WatchedProgressBar(media: PlayableMedia, modifier: Modifier = Modifier) {
    val progress = media.completionPercentage.toFloat().coerceIn(0f, 1f)
    if (progress <= 0f) return
    Box(
        modifier = modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.42f)),
    ) {
        Box(
            Modifier.fillMaxWidth(progress).height(4.dp).background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun WatchedProgressLabel(media: PlayableMedia, compact: Boolean = false) {
    val progress = media.completionPercentage.coerceIn(0.0, 1.0)
    if (progress <= 0.0) return
    Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
    Text(
        text = if (progress >= 0.95) {
            "Watched"
        } else if (compact) {
            "${(progress * 100).roundToInt()}% watched"
        } else {
            "${formatDuration(media.lastPlaybackPositionMs)} watched · ${(progress * 100).roundToInt()}%"
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

@Composable
private fun SelectionCheck(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 3.dp,
    ) {
        Icon(
            Icons.Rounded.CheckCircle,
            contentDescription = "Selected",
            modifier = Modifier.padding(3.dp).size(24.dp),
        )
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onPlaylist: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp,
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionAction(
                label = "Playlist",
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                enabled = selectedCount > 0,
                onClick = onPlaylist,
                modifier = Modifier.weight(1f),
            )
            SelectionAction(
                label = "Share",
                icon = Icons.Outlined.Share,
                enabled = selectedCount > 0,
                onClick = onShare,
                modifier = Modifier.weight(1f),
            )
            SelectionAction(
                label = "Copy",
                icon = Icons.Rounded.ContentCopy,
                enabled = selectedCount > 0,
                onClick = onCopy,
                modifier = Modifier.weight(1f),
            )
            SelectionAction(
                label = "Move",
                icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                enabled = selectedCount > 0,
                onClick = onMove,
                modifier = Modifier.weight(1f),
            )
            SelectionAction(
                label = "Delete",
                icon = Icons.Rounded.DeleteOutline,
                enabled = selectedCount > 0,
                onClick = onDelete,
                isDestructive = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SelectionAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(25.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun DurationBadge(durationMs: Long, modifier: Modifier = Modifier) {
    if (durationMs <= 0L) return
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = Color.Black.copy(alpha = 0.76f)) {
        Text(
            formatDuration(durationMs),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}

@Composable
private fun MediaMoreButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Rounded.MoreVert, contentDescription = "More actions")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaActionSheet(
    media: PlayableMedia,
    isInPlaylist: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)?,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaArtwork(
                media = media,
                modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)),
                showPlayBadge = false,
            )
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    media.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (media.durationMs > 0L) {
                    Text(
                        formatDuration(media.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionTile("Play", Icons.Rounded.PlayArrow, onPlay, Modifier.weight(1f))
            ActionTile("Playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, onAddToPlaylist, Modifier.weight(1f))
            ActionTile("Share", Icons.Outlined.Share, onShare, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionTile("Rename", Icons.Rounded.DriveFileRenameOutline, onRename, Modifier.weight(1f))
            ActionTile("Details", Icons.Outlined.Info, onDetails, Modifier.weight(1f))
            ActionTile(
                label = "Delete",
                icon = Icons.Rounded.DeleteOutline,
                onClick = onDelete,
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        if (isInPlaylist && onRemoveFromPlaylist != null) {
            Surface(
                onClick = onRemoveFromPlaylist,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = null)
                    Text("Remove from this playlist", modifier = Modifier.padding(start = 12.dp), fontWeight = FontWeight.Medium)
                }
            }
        } else {
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(27.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToPlaylistSheet(
    media: List<PlayableMedia>,
    playlists: List<MediaPlaylist>,
    onDismiss: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onAdd: (MediaPlaylist) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            if (media.size == 1) "Add to playlist" else "Add ${videoCountLabel(media.size)} to playlist",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Surface(
            onClick = onCreatePlaylist,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("Create new playlist", modifier = Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
            }
        }
        playlists.forEach { playlist ->
            val addedCount = media.count { it.id in playlist.videoIds }
            val alreadyAdded = addedCount == media.size
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(enabled = !alreadyAdded) { onAdd(playlist) }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(playlist.name, fontWeight = FontWeight.Medium)
                    Text(videoCountLabel(playlist.videoIds.size), style = MaterialTheme.typography.bodySmall)
                }
                if (alreadyAdded) {
                    Text("Added", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                } else if (addedCount > 0) {
                    Text("$addedCount added", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (playlists.isEmpty()) {
            Text(
                "Create a playlist to start organizing your videos.",
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistActionSheet(
    playlist: MediaPlaylist,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text(playlist.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(videoCountLabel(playlist.videoIds.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionTile("Rename", Icons.Rounded.DriveFileRenameOutline, onRename, Modifier.weight(1f))
            ActionTile(
                "Delete",
                Icons.Rounded.DeleteOutline,
                onDelete,
                Modifier.weight(1f),
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    existingNames: List<String>,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val trimmedName = name.trim()
    val duplicate = existingNames.any { it.equals(trimmedName, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Playlist name") },
                singleLine = true,
                isError = duplicate,
                supportingText = if (duplicate) ({ Text("A playlist with this name already exists.") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmedName) },
                enabled = trimmedName.isNotBlank() && !duplicate,
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RenameMediaDialog(
    media: PlayableMedia,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(media.id) { mutableStateOf(media.title) }
    val invalid = name.trim().isBlank() || '/' in name || '\\' in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename video") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("File name") },
                singleLine = true,
                isError = invalid,
                supportingText = if (invalid) ({ Text("Enter a valid file name.") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(normalizedMediaName(media.title, name)) },
                enabled = !invalid && name.trim() != media.title,
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortVideosSheet(
    selected: LibrarySortMode,
    onSelect: (LibrarySortMode) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Sort videos",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LibrarySortMode.entries.forEach { mode ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(mode) }
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = mode == selected, onClick = { onSelect(mode) })
                Text(mode.displayName, modifier = Modifier.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MediaDetailsDialog(
    media: PlayableMedia,
    folderName: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(media.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MediaArtwork(
                    media = media,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)),
                )
                HorizontalDivider()
                DetailLine("Folder", folderName.ifBlank { "Videos" })
                DetailLine("Duration", if (media.durationMs > 0) formatDuration(media.durationMs) else "Unknown")
                DetailLine("Size", formatFileSize(media.details.fileSizeBytes))
                DetailLine("Added", formatAddedDate(media.createdAtEpochMs))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun MediaPermissionCard(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(58.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text("Allow video access", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "SnowFlow uses Android's media library to show every saved video and automatically discover new downloads.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) { Text("Allow videos") }
            TextButton(onClick = onOpenSettings) { Text("Open app settings") }
        }
    }
}

@Composable
private fun LimitedAccessBanner(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Limited video access", fontWeight = FontWeight.SemiBold)
            Text(
                "Only selected videos are visible. Choose full access to keep new downloads in sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRequestPermission) { Text("Allow all") }
                TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
        }
    }
}

@Composable
private fun LibraryEmptyState(title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 42.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.VideoLibrary,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun List<PlayableMedia>.sortedFor(mode: LibrarySortMode): List<PlayableMedia> = when (mode) {
    LibrarySortMode.NEWEST -> sortedWith(compareByDescending<PlayableMedia> { it.createdAtEpochMs }.thenBy { it.title })
    LibrarySortMode.OLDEST -> sortedWith(compareBy<PlayableMedia> { it.createdAtEpochMs }.thenBy { it.title })
    LibrarySortMode.NAME -> sortedBy { it.title.lowercase(Locale.getDefault()) }
    LibrarySortMode.DURATION -> sortedWith(compareByDescending<PlayableMedia> { it.durationMs }.thenBy { it.title })
}

private val LibrarySortMode.displayName: String
    get() = when (this) {
        LibrarySortMode.NEWEST -> "Newest first"
        LibrarySortMode.OLDEST -> "Oldest first"
        LibrarySortMode.NAME -> "Name A–Z"
        LibrarySortMode.DURATION -> "Longest first"
    }

private fun mediaMetadata(media: PlayableMedia, folderName: String): String = buildList {
    if (folderName.isNotBlank()) add(folderName)
    if (media.durationMs > 0L) add(formatDuration(media.durationMs))
    media.details.fileSizeBytes?.let { add(formatFileSize(it)) }
}.joinToString(" · ")

private fun formatFileSize(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "Unknown"
    if (bytes < 1_024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = -1
    while (value >= 1_024.0 && unitIndex < units.lastIndex) {
        value /= 1_024.0
        unitIndex++
    }
    return if (value >= 10.0) "%.0f %s".format(Locale.getDefault(), value, units[unitIndex])
    else "%.1f %s".format(Locale.getDefault(), value, units[unitIndex])
}

private fun formatAddedDate(epochMs: Long): String = if (epochMs > 0L) {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))
} else {
    "Unknown"
}

private fun normalizedMediaName(originalName: String, requestedName: String): String {
    val trimmed = requestedName.trim()
    val originalExtension = originalName.substringAfterLast('.', missingDelimiterValue = "")
    return if (originalExtension.isNotBlank() && '.' !in trimmed) "$trimmed.$originalExtension" else trimmed
}

private fun folderCollectionId(folderId: String): String = "$FOLDER_PREFIX$folderId"
private fun playlistCollectionId(playlistId: String): String = "$PLAYLIST_PREFIX$playlistId"

private fun videoCountLabel(count: Int): String = if (count == 1) "1 video" else "$count videos"
private const val ALL_VIDEOS_ID = "__all_videos__"
private const val FOLDER_PREFIX = "__folder__:"
private const val PLAYLIST_PREFIX = "__playlist__:"
