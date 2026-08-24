package com.snowflow.app.ui.app

import android.app.Application
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.snowflow.app.SnowFlowApplication
import com.snowflow.app.ui.home.HomeScreen
import com.snowflow.app.ui.home.HomeViewModel
import com.snowflow.app.ui.library.LibraryScreen
import com.snowflow.app.ui.library.DeviceMediaViewModel
import com.snowflow.app.ui.library.InitialMediaPermissionDialog
import com.snowflow.app.ui.library.mediaPermissionsToRequest
import com.snowflow.app.ui.library.MediaMutationResult
import com.snowflow.app.ui.library.MediaTransferMode
import com.snowflow.app.ui.library.PendingMediaMutation
import com.snowflow.app.ui.library.withPlaybackHistory
import com.snowflow.app.ui.library.completeMediaMutation
import com.snowflow.app.ui.library.copyMediaToDirectory
import com.snowflow.app.ui.library.deleteMediaFile
import com.snowflow.app.ui.library.deleteMediaFiles
import com.snowflow.app.ui.library.renameMediaFile
import com.snowflow.app.ui.player.PlayerScreen
import com.snowflow.app.ui.player.PlayerViewModel
import com.snowflow.app.ui.settings.SettingsScreen
import com.snowflow.app.ui.settings.SettingsViewModel
import com.snowflow.app.ui.theme.SnowFlowTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class Destination(val route: String, val label: String) {
    HOME("home", "Home"),
    LIBRARY("library", "Library"),
    SETTINGS("settings", "Settings"),
    PLAYER("player", "Player"),
}

private data class PendingMediaTransfer(
    val mode: MediaTransferMode,
    val media: List<com.snowflow.shared.domain.model.PlayableMedia>,
)

@Composable
fun SnowFlowApp() {
    val context = LocalContext.current
    val application = context.applicationContext as SnowFlowApplication
    val component = application.component
    val navController = rememberNavController()
    val appViewModel: AppViewModel = viewModel(factory = AppViewModel.Factory(application))
    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory(component.historyRepository))
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(component.settingsRepository))
    val deviceMediaViewModel: DeviceMediaViewModel = viewModel(factory = DeviceMediaViewModel.Factory(application))
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val deviceMediaState by deviceMediaViewModel.state.collectAsStateWithLifecycle()
    val playbackHistory by component.historyRepository.history.collectAsStateWithLifecycle()
    val libraryState = remember(deviceMediaState, playbackHistory) {
        deviceMediaState.withPlaybackHistory(playbackHistory)
    }
    val currentMedia by appViewModel.currentMedia.collectAsStateWithLifecycle()
    val userError by appViewModel.userError.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var pendingMediaMutation by remember { mutableStateOf<PendingMediaMutation?>(null) }
    var pendingMediaTransfer by remember { mutableStateOf<PendingMediaTransfer?>(null) }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val error = appViewModel.openLocalUri(uri)
            if (error == null) navController.navigate(Destination.PLAYER.route) else appViewModel.showError(error)
        }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        deviceMediaViewModel.refreshPermissionAndLibrary()
    }

    val mediaMutationConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingMediaMutation
        pendingMediaMutation = null
        if (result.resultCode == Activity.RESULT_OK && pending != null) {
            if (completeMediaMutation(context, pending)) {
                when (pending) {
                    is PendingMediaMutation.Delete -> deviceMediaViewModel.removeMediaFromPlaylists(pending.media.id)
                    is PendingMediaMutation.DeleteBatch -> {
                        deviceMediaViewModel.removeMediaFromPlaylists(pending.media.map { it.id })
                    }
                    is PendingMediaMutation.Rename -> Unit
                }
                deviceMediaViewModel.refreshPermissionAndLibrary()
            } else {
                appViewModel.showError(com.snowflow.shared.domain.error.SnowFlowError.FileAccessError)
            }
        }
    }

    val handleMediaMutation: (MediaMutationResult) -> Unit = { mutation ->
        when (mutation) {
            MediaMutationResult.Completed -> deviceMediaViewModel.refreshPermissionAndLibrary()
            MediaMutationResult.Failed -> {
                appViewModel.showError(com.snowflow.shared.domain.error.SnowFlowError.FileAccessError)
            }
            is MediaMutationResult.NeedsConsent -> {
                pendingMediaMutation = mutation.pending
                mediaMutationConsentLauncher.launch(
                    IntentSenderRequest.Builder(mutation.intentSender).build(),
                )
            }
        }
    }

    val destinationFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { destinationUri ->
        val transfer = pendingMediaTransfer
        pendingMediaTransfer = null
        if (destinationUri != null && transfer != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    destinationUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            appScope.launch {
                val progressJob = launch {
                    snackbarHostState.showSnackbar(
                        message = if (transfer.mode == MediaTransferMode.COPY) "Copying videos…" else "Preparing videos to move…",
                        duration = SnackbarDuration.Indefinite,
                    )
                }
                val result = try {
                    copyMediaToDirectory(context, transfer.media, destinationUri)
                } finally {
                    progressJob.cancel()
                }
                if (transfer.mode == MediaTransferMode.MOVE && result.copiedMedia.isNotEmpty()) {
                    val mutation = deleteMediaFiles(context, result.copiedMedia)
                    if (mutation == MediaMutationResult.Completed) {
                        deviceMediaViewModel.removeMediaFromPlaylists(result.copiedMedia.map { it.id })
                    }
                    handleMediaMutation(mutation)
                }
                val action = if (transfer.mode == MediaTransferMode.COPY) "Copied" else "Prepared to move"
                val message = when {
                    result.copiedMedia.isEmpty() -> "No videos could be copied to that folder."
                    result.failedCount > 0 -> "$action ${result.copiedMedia.size}; ${result.failedCount} failed."
                    transfer.mode == MediaTransferMode.MOVE -> {
                        "Copied ${result.copiedMedia.size}. Confirm deletion to finish moving."
                    }
                    else -> "Copied ${result.copiedMedia.size} to the selected folder."
                }
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        deviceMediaViewModel.refreshPermissionAndLibrary()
    }

    LaunchedEffect(userError) {
        val error = userError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error.userMessage)
        appViewModel.consumeError()
    }

    SnowFlowTheme(theme = settings.theme) {
        if (deviceMediaState.showPermissionIntroduction) {
            InitialMediaPermissionDialog(
                onAllow = {
                    deviceMediaViewModel.acknowledgePermissionIntroduction()
                    mediaPermissionLauncher.launch(mediaPermissionsToRequest())
                },
                onNotNow = deviceMediaViewModel::acknowledgePermissionIntroduction,
            )
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (currentRoute != Destination.PLAYER.route) {
                    SnowFlowNavigationBar(
                        currentRoute = currentRoute,
                        onNavigate = { destination ->
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = Destination.HOME.route,
                modifier = if (currentRoute == Destination.PLAYER.route) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().padding(padding)
                },
            ) {
                composable(Destination.HOME.route) {
                    HomeScreen(
                        state = homeState,
                        onOpenFile = { openFileLauncher.launch(arrayOf("video/*", "audio/*")) },
                        onOpenUrl = { value ->
                            appViewModel.openNetworkUrl(value).also { error ->
                                if (error == null) navController.navigate(Destination.PLAYER.route)
                            }
                        },
                        onPlay = { media ->
                            appViewModel.play(media)
                            navController.navigate(Destination.PLAYER.route)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                composable(Destination.LIBRARY.route) {
                    LibraryScreen(
                        state = libraryState,
                        onRequestPermission = {
                            mediaPermissionLauncher.launch(mediaPermissionsToRequest())
                        },
                        onOpenSettings = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        },
                        onLayoutModeChange = deviceMediaViewModel::setLayoutMode,
                        onSortModeChange = deviceMediaViewModel::setSortMode,
                        onPlay = { media ->
                            appViewModel.play(media)
                            navController.navigate(Destination.PLAYER.route)
                        },
                        onShare = { media ->
                            val mediaUri = Uri.parse(media.uri)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "video/*"
                                putExtra(Intent.EXTRA_STREAM, mediaUri)
                                clipData = ClipData.newRawUri(media.title, mediaUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share video"))
                        },
                        onShareSelection = { media ->
                            val uris = ArrayList(media.map { Uri.parse(it.uri) })
                            val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "video/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                clipData = uris.drop(1).fold(
                                    ClipData.newRawUri(media.first().title, uris.first()),
                                ) { clip, uri -> clip.apply { addItem(ClipData.Item(uri)) } }
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share videos"))
                        },
                        onRenameMedia = { media, newName ->
                            handleMediaMutation(renameMediaFile(context, media, newName))
                        },
                        onDeleteMedia = { media ->
                            val mutation = deleteMediaFile(context, media)
                            if (mutation == MediaMutationResult.Completed) {
                                deviceMediaViewModel.removeMediaFromPlaylists(media.id)
                            }
                            handleMediaMutation(mutation)
                        },
                        onDeleteSelection = { media ->
                            val mutation = deleteMediaFiles(context, media)
                            if (mutation == MediaMutationResult.Completed) {
                                deviceMediaViewModel.removeMediaFromPlaylists(media.map { it.id })
                            }
                            handleMediaMutation(mutation)
                        },
                        onCopySelection = { media ->
                            pendingMediaTransfer = PendingMediaTransfer(MediaTransferMode.COPY, media)
                            destinationFolderLauncher.launch(null)
                        },
                        onMoveSelection = { media ->
                            pendingMediaTransfer = PendingMediaTransfer(MediaTransferMode.MOVE, media)
                            destinationFolderLauncher.launch(null)
                        },
                        onCreatePlaylist = { name, initialMedia ->
                            deviceMediaViewModel.createPlaylist(name, initialMedia.map { it.id })
                        },
                        onAddToPlaylist = { playlistId, media ->
                            deviceMediaViewModel.addToPlaylist(playlistId, media.id)
                        },
                        onRemoveFromPlaylist = { playlistId, media ->
                            deviceMediaViewModel.removeFromPlaylist(playlistId, media.id)
                        },
                        onRenamePlaylist = deviceMediaViewModel::renamePlaylist,
                        onDeletePlaylist = deviceMediaViewModel::deletePlaylist,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                composable(Destination.SETTINGS.route) {
                    SettingsScreen(
                        settings = settings,
                        onSpeedChanged = settingsViewModel::setSpeed,
                        onResumeChanged = settingsViewModel::setResume,
                        onSeekDurationChanged = settingsViewModel::setSeekDuration,
                        onAutoHideChanged = settingsViewModel::setAutoHide,
                        onBackgroundPlaybackChanged = settingsViewModel::setBackgroundPlayback,
                        onThemeChanged = settingsViewModel::setTheme,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                composable(Destination.PLAYER.route) {
                    val media = currentMedia
                    if (media == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val playerViewModel: PlayerViewModel = viewModel(
                            factory = PlayerViewModel.Factory(
                                application = application as Application,
                                historyRepository = component.historyRepository,
                                settingsRepository = component.settingsRepository,
                            ),
                        )
                        PlayerScreen(
                            media = media,
                            viewModel = playerViewModel,
                            onBack = { navController.popBackStack() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SnowFlowNavigationBar(
    currentRoute: String?,
    onNavigate: (Destination) -> Unit,
) {
    val destinations = remember { listOf(Destination.HOME, Destination.LIBRARY, Destination.SETTINGS) }
    val selectedIndex = destinations.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val indicatorPosition = remember { Animatable(selectedIndex.toFloat()) }
    val deformation = remember { Animatable(0f) }
    var travelDirection by remember { mutableIntStateOf(1) }

    LaunchedEffect(selectedIndex) {
        val distance = selectedIndex - indicatorPosition.value
        if (abs(distance) < 0.001f) return@LaunchedEffect
        travelDirection = if (distance > 0f) 1 else -1
        coroutineScope {
            launch {
                deformation.snapTo(0f)
                deformation.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 135, easing = FastOutSlowInEasing),
                )
                deformation.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.52f, stiffness = 420f),
                )
            }
            launch {
                indicatorPosition.animateTo(
                    targetValue = selectedIndex.toFloat(),
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 290f),
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 390.dp)
                .height(72.dp),
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            ),
            tonalElevation = 2.dp,
            shadowElevation = 14.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            ) {
                val indicatorColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val gap = 4.dp.toPx()
                    val itemWidth = (size.width - gap * (destinations.size - 1)) / destinations.size
                    val step = itemWidth + gap
                    val position = indicatorPosition.value.coerceIn(0f, (destinations.size - 1).toFloat())
                    val centerX = itemWidth / 2f + position * step
                    val stretch = 25.dp.toPx() * deformation.value
                    val indicatorWidth = itemWidth + stretch
                    val indicatorHeight = size.height - 5.dp.toPx() * deformation.value
                    val directionalShift = travelDirection * stretch * 0.18f
                    val left = centerX - indicatorWidth / 2f + directionalShift
                    val top = (size.height - indicatorHeight) / 2f
                    val tailRadius = 7.dp.toPx() * deformation.value
                    val tailEdge = if (travelDirection > 0) left else left + indicatorWidth

                    if (tailRadius > 0.5f) {
                        drawCircle(
                            color = indicatorColor.copy(alpha = 0.32f),
                            radius = tailRadius * 0.48f,
                            center = Offset(
                                x = tailEdge - travelDirection * tailRadius * 1.5f,
                                y = size.height / 2f,
                            ),
                        )
                        drawCircle(
                            color = indicatorColor.copy(alpha = 0.72f),
                            radius = tailRadius,
                            center = Offset(
                                x = tailEdge - travelDirection * tailRadius * 0.18f,
                                y = size.height / 2f,
                            ),
                        )
                    }

                    drawRoundRect(
                        color = indicatorColor,
                        topLeft = Offset(left, top),
                        size = Size(indicatorWidth, indicatorHeight),
                        cornerRadius = CornerRadius(indicatorHeight / 2f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    destinations.forEach { destination ->
                        val selected = currentRoute == destination.route
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            animationSpec = tween(durationMillis = 180),
                            label = "tabColor",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.14f else 1f,
                            animationSpec = spring(dampingRatio = 0.48f, stiffness = 520f),
                            label = "tabIconScale",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .selectable(
                                    selected = selected,
                                    onClick = { onNavigate(destination) },
                                    role = Role.Tab,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            SnowFlowTabIcon(
                                destination = destination,
                                modifier = Modifier
                                    .size(30.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                        translationY = if (selected) -1.5.dp.toPx() else 0f
                                    },
                                tint = contentColor,
                            )
                            Text(
                                text = destination.label,
                                color = contentColor,
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnowFlowTabIcon(
    destination: Destination,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val imageVector = when (destination) {
        Destination.HOME -> Icons.Rounded.Home
        Destination.LIBRARY -> Icons.Rounded.VideoLibrary
        Destination.SETTINGS -> Icons.Rounded.Settings
        Destination.PLAYER -> error("Player is not a navigation item")
    }
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        modifier = modifier,
        tint = tint,
    )
}
