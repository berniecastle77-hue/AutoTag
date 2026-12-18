package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.AutoTagViewModel
import com.example.ui.components.MiniAudioPlayerBar
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.OrganizeScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.TagEditorScreen
import com.example.ui.theme.AutoTagTheme
import kotlinx.coroutines.launch

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_ORGANIZE = "organize"
private const val ROUTE_DISCOVER = "discover"
private const val ROUTE_PLAYER = "player"
private const val ROUTE_EDITOR = "editor"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AutoTagTheme {
                AutoTagApp()
            }
        }
    }
}

@Composable
fun AutoTagApp(
    viewModel: AutoTagViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_LIBRARY

    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val discoverState by viewModel.discoverState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.addFolder(uri)
        }
    }

    val filesPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris)
        }
    }

    val destinations = remember {
        listOf(
            TopLevelDestination(
                route = ROUTE_LIBRARY,
                labelRes = R.string.nav_library,
                selectedIcon = Icons.Filled.LibraryMusic,
                unselectedIcon = Icons.Outlined.LibraryMusic,
                testTag = "nav_library_tab"
            ),
            TopLevelDestination(
                route = ROUTE_ORGANIZE,
                labelRes = R.string.nav_organize,
                selectedIcon = Icons.Filled.FolderCopy,
                unselectedIcon = Icons.Outlined.FolderCopy,
                testTag = "nav_organize_tab"
            ),
            TopLevelDestination(
                route = ROUTE_DISCOVER,
                labelRes = R.string.nav_discover,
                selectedIcon = Icons.Filled.TravelExplore,
                unselectedIcon = Icons.Outlined.TravelExplore,
                testTag = "nav_discover_tab"
            ),
            TopLevelDestination(
                route = ROUTE_PLAYER,
                labelRes = R.string.nav_player,
                selectedIcon = Icons.Filled.PlayCircle,
                unselectedIcon = Icons.Outlined.PlayCircle,
                testTag = "nav_player_tab"
            )
        )
    }

    val showTopLevelChrome = currentRoute != ROUTE_EDITOR
    val showMiniPlayer = showTopLevelChrome && currentRoute != ROUTE_PLAYER

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (showTopLevelChrome && !useRail) {
                    Column {
                        if (showMiniPlayer) {
                            MiniAudioPlayerBar(
                                playbackState = playbackState,
                                onTogglePlayPause = viewModel::pauseOrResumePlayer,
                                onClose = viewModel::stopPlayer,
                                onOpenPlayer = { navigateToTopLevel(ROUTE_PLAYER) }
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            destinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelChrome && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(0.2f))
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_LIBRARY,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        composable(ROUTE_LIBRARY) {
                            LibraryScreen(
                                state = libraryState,
                                playbackState = playbackState,
                                onPickFolder = { folderPickerLauncher.launch(null) },
                                onPickFiles = { filesPickerLauncher.launch(arrayOf("audio/*")) },
                                onRescan = viewModel::rescanLibrary,
                                onSearchChange = viewModel::setLibrarySearch,
                                onFilterChange = viewModel::setLibraryFilter,
                                onSortChange = viewModel::setLibrarySort,
                                onOpenTrack = { track ->
                                    viewModel.openTrackEditor(track.uriString)
                                    navController.navigate(ROUTE_EDITOR)
                                },
                                onToggleSelect = viewModel::toggleTrackSelection,
                                onSelectAll = viewModel::selectAllFiltered,
                                onClearSelection = viewModel::clearSelection,
                                onTogglePlay = viewModel::togglePlay,
                                onBatchAutoTag = { viewModel.runBatchAutoTag() },
                                onBatchApplyAlbum = viewModel::batchApplyAlbumInfo
                            )
                        }

                        composable(ROUTE_ORGANIZE) {
                            OrganizeScreen(
                                state = libraryState,
                                onAddFolder = { folderPickerLauncher.launch(null) },
                                onRemoveFolder = viewModel::removeFolder,
                                onBatchAutoTagTracks = { uris ->
                                    viewModel.runBatchAutoTag(uris)
                                },
                                onOpenTrack = { track ->
                                    viewModel.openTrackEditor(track.uriString)
                                    navController.navigate(ROUTE_EDITOR)
                                }
                            )
                        }

                        composable(ROUTE_DISCOVER) {
                            DiscoverScreen(
                                state = discoverState,
                                localTracks = libraryState.allTracks,
                                onQueryChange = viewModel::setDiscoverQuery,
                                onSearch = viewModel::searchDiscover,
                                onSelectLyrics = viewModel::openLyricsDetail,
                                onApplyMatchToTrack = viewModel::applyDiscoverMatchToLocalTrack,
                                onNotify = { msg ->
                                    coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }

                        composable(ROUTE_PLAYER) {
                            val queue = libraryState.filteredTracks.ifEmpty { libraryState.allTracks }
                            PlayerScreen(
                                playerState = playerState,
                                playbackState = playbackState,
                                queue = queue,
                                onPlayTrack = viewModel::playTrackInPlayer,
                                onTogglePlayPause = viewModel::pauseOrResumePlayer,
                                onPlayNext = viewModel::playNext,
                                onPlayPrevious = viewModel::playPrevious,
                                onSeekTo = viewModel::seekPlayer,
                                onToggleShuffle = viewModel::toggleShuffle,
                                onCycleRepeat = viewModel::cycleRepeatMode,
                                onChangeSpeed = viewModel::setPlaybackSpeed,
                                onSaveManualLyrics = viewModel::saveManualSyncedLyrics,
                                onEditTrack = { track ->
                                    viewModel.openTrackEditor(track.uriString)
                                    navController.navigate(ROUTE_EDITOR)
                                },
                                onGoToLibrary = { navigateToTopLevel(ROUTE_LIBRARY) }
                            )
                        }

                        composable(ROUTE_EDITOR) {
                            TagEditorScreen(
                                state = editorState,
                                playbackState = playbackState,
                                onBack = { navController.popBackStack() },
                                onUpdateTags = viewModel::updateEditorTags,
                                onSearchQueryChange = viewModel::setEditorSearchQuery,
                                onSearchMatches = viewModel::searchMatchesForEditor,
                                onApplyMatch = viewModel::applyRemoteMatchToEditor,
                                onSearchCovers = viewModel::searchCoversForEditor,
                                onApplyCoverUrl = viewModel::applyCoverFromUrl,
                                onApplyCoverGallery = viewModel::applyCoverFromGalleryUri,
                                onRemoveCover = viewModel::removeCoverInEditor,
                                onSearchLyrics = viewModel::searchLyricsForEditor,
                                onApplyLyrics = viewModel::applyLyricsToEditor,
                                onSetSaveLrcSidecar = viewModel::setSaveLrcSidecar,
                                onSave = { viewModel.saveEditorChanges() },
                                onRenameFile = viewModel::renameCurrentTrackFromTags,
                                onTogglePlay = {
                                    editorState.track?.let(viewModel::togglePlay)
                                }
                            )
                        }
                    }

                    if (showMiniPlayer && useRail) {
                        MiniAudioPlayerBar(
                            playbackState = playbackState,
                            onTogglePlayPause = viewModel::pauseOrResumePlayer,
                            onClose = viewModel::stopPlayer,
                            onOpenPlayer = { navigateToTopLevel(ROUTE_PLAYER) },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }
    }
}
