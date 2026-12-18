package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.player.PlaybackState
import com.example.data.tagger.FilenameParser
import com.example.model.AudioTags
import com.example.model.AutoTagApplyOptions
import com.example.model.TrackMatchResult
import com.example.ui.EditorUiState
import com.example.ui.components.CoverArtwork
import com.example.ui.components.TagStatusBadge
import com.example.ui.components.formatDuration

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagEditorScreen(
    state: EditorUiState,
    playbackState: PlaybackState,
    onBack: () -> Unit,
    onUpdateTags: ((AudioTags) -> AudioTags) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchMatches: (String?) -> Unit,
    onApplyMatch: (TrackMatchResult, AutoTagApplyOptions) -> Unit,
    onSearchCovers: (String?) -> Unit,
    onApplyCoverUrl: (String) -> Unit,
    onApplyCoverGallery: (Uri) -> Unit,
    onRemoveCover: () -> Unit,
    onSearchLyrics: (String?) -> Unit,
    onApplyLyrics: (String) -> Unit,
    onSetSaveLrcSidecar: (Boolean) -> Unit,
    onSave: () -> Unit,
    onRenameFile: () -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showAutoMatchSheet by remember { mutableStateOf(false) }
    var showCoverSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onApplyCoverGallery(uri)
    }

    val quickGenres = remember {
        listOf("Pop", "Rock", "Indie", "Electrónica", "Hip-Hop", "Reggaetón", "Jazz", "Lo-Fi")
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.tags.title.ifBlank { state.track?.displayTitle ?: "Editar" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        state.track?.let { t ->
                            val details = buildString {
                                append(state.tags.format.ifBlank { t.format })
                                if (state.tags.bitrateKbps > 0) append(" • ${state.tags.bitrateKbps} kbps")
                                if (state.tags.durationMs > 0) append(" • ${formatDuration(state.tags.durationMs)}")
                            }
                            Text(
                                text = details,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver"
                        )
                    }
                },
                actions = {
                    val isPlaying = state.track != null &&
                        playbackState.activeUriString == state.track.uriString &&
                        playbackState.isPlaying
                    IconButton(onClick = onTogglePlay) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Escuchar",
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Button(
                        onClick = onSave,
                        enabled = !state.isSaving && !state.isLoading,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .testTag("save_tags_button"),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_save))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Hero Cover + Auto-Match Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            MaterialTheme.colorScheme.surfaceContainer
                                        )
                                    )
                                )
                                .padding(18.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CoverArtwork(
                                    coverBytes = state.tags.coverBytes,
                                    coverPath = state.track?.coverCachePath,
                                    contentDescription = "Portada actual",
                                    size = 168.dp,
                                    cornerRadius = 22.dp
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                Button(
                                    onClick = {
                                        showAutoMatchSheet = true
                                        if (state.remoteMatches.isEmpty()) {
                                            onSearchMatches(null)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("auto_search_tag_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.editor_auto_search))
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            showCoverSheet = true
                                            if (state.coverOptions.isEmpty()) {
                                                onSearchCovers(null)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("search_cover_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Filled.ImageSearch, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Portada", maxLines = 1)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pick_cover_gallery_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Galería", maxLines = 1)
                                    }

                                    if (state.tags.hasCover) {
                                        IconButton(onClick = onRemoveCover) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = stringResource(R.string.editor_cover_remove),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Metadata Fields
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Información de la pista",
                                style = MaterialTheme.typography.titleMedium
                            )

                            OutlinedTextField(
                                value = state.tags.title,
                                onValueChange = { v -> onUpdateTags { it.copy(title = v) } },
                                label = { Text(stringResource(R.string.field_title)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("field_title_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            OutlinedTextField(
                                value = state.tags.artist,
                                onValueChange = { v -> onUpdateTags { it.copy(artist = v) } },
                                label = { Text(stringResource(R.string.field_artist)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("field_artist_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            OutlinedTextField(
                                value = state.tags.album,
                                onValueChange = { v -> onUpdateTags { it.copy(album = v) } },
                                label = { Text(stringResource(R.string.field_album)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("field_album_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            OutlinedTextField(
                                value = state.tags.albumArtist,
                                onValueChange = { v -> onUpdateTags { it.copy(albumArtist = v) } },
                                label = { Text(stringResource(R.string.field_album_artist)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = state.tags.year,
                                    onValueChange = { v -> onUpdateTags { it.copy(year = v) } },
                                    label = { Text(stringResource(R.string.field_year)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                OutlinedTextField(
                                    value = state.tags.trackNumber,
                                    onValueChange = { v -> onUpdateTags { it.copy(trackNumber = v) } },
                                    label = { Text(stringResource(R.string.field_track)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                OutlinedTextField(
                                    value = state.tags.discNumber,
                                    onValueChange = { v -> onUpdateTags { it.copy(discNumber = v) } },
                                    label = { Text(stringResource(R.string.field_disc)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                            }

                            OutlinedTextField(
                                value = state.tags.genre,
                                onValueChange = { v -> onUpdateTags { it.copy(genre = v) } },
                                label = { Text(stringResource(R.string.field_genre)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                quickGenres.forEach { genre ->
                                    AssistChip(
                                        onClick = { onUpdateTags { it.copy(genre = genre) } },
                                        label = { Text(genre, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = state.tags.comment,
                                onValueChange = { v -> onUpdateTags { it.copy(comment = v) } },
                                label = { Text(stringResource(R.string.field_comment)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            )
                        }
                    }

                    // Lyrics Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.field_lyrics),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (state.tags.hasLyrics) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        TagStatusBadge(
                                            label = if (state.tags.isSyncedLyrics) "LRC Sincronizada" else "Texto plano",
                                            active = true,
                                            activeColor = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = {
                                        showLyricsSheet = true
                                        if (state.lyricsOptions.isEmpty()) {
                                            onSearchLyrics(null)
                                        }
                                    },
                                    modifier = Modifier.testTag("search_lyrics_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Filled.Lyrics, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.editor_lyrics_search))
                                }
                            }

                            OutlinedTextField(
                                value = state.tags.lyrics,
                                onValueChange = { v -> onUpdateTags { it.copy(lyrics = v) } },
                                placeholder = { Text("[00:15.00] Pega o busca la letra de la canción…") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .testTag("field_lyrics_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            if (state.track?.folderUriString != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_save_lrc_sidecar),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = state.saveLrcSidecar,
                                        onCheckedChange = onSetSaveLrcSidecar
                                    )
                                }
                            }
                        }
                    }

                    // File Rename Organizer Card
                    state.track?.let { track ->
                        val suggestedName = FilenameParser.buildCleanFilename(
                            title = state.tags.title,
                            artist = state.tags.artist,
                            trackNumber = state.tags.trackNumber,
                            originalFileName = track.fileName
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Organizar nombre de archivo",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Actual: ${track.fileName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Sugerido: $suggestedName",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                OutlinedButton(
                                    onClick = onRenameFile,
                                    enabled = suggestedName != track.fileName && !state.isSaving,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.editor_rename_file))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showAutoMatchSheet) {
        AutoMatchSearchSheet(
            query = state.searchQuery,
            isSearching = state.isSearchingMatches,
            matches = state.remoteMatches,
            onQueryChange = onSearchQueryChange,
            onSearch = { onSearchMatches(null) },
            onApplyMatch = onApplyMatch,
            onDismiss = { showAutoMatchSheet = false }
        )
    }

    if (showCoverSheet) {
        val defaultCoverQuery = "${state.tags.artist} ${state.tags.album.ifBlank { state.tags.title }}".trim()
            .ifBlank { state.searchQuery }
        CoverSearchSheet(
            initialQuery = defaultCoverQuery,
            isSearching = state.isSearchingCovers,
            covers = state.coverOptions,
            onSearch = { q -> onSearchCovers(q) },
            onSelectCover = { option -> onApplyCoverUrl(option.imageUrl) },
            onDismiss = { showCoverSheet = false }
        )
    }

    if (showLyricsSheet) {
        val defaultLyricsQuery = "${state.tags.artist} ${state.tags.title}".trim()
            .ifBlank { state.searchQuery }
        LyricsSearchSheet(
            initialQuery = defaultLyricsQuery,
            isSearching = state.isSearchingLyrics,
            lyricsResults = state.lyricsOptions,
            onSearch = { q -> onSearchLyrics(q) },
            onSelectLyrics = onApplyLyrics,
            onDismiss = { showLyricsSheet = false }
        )
    }
}
