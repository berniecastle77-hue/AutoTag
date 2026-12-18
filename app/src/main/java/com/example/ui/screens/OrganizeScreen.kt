package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TrackEntity
import com.example.ui.LibraryUiState
import com.example.ui.components.CoverArtwork
import com.example.ui.components.TagStatusBadge

@Composable
fun OrganizeScreen(
    state: LibraryUiState,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onBatchAutoTagTracks: (Set<String>) -> Unit,
    onOpenTrack: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var groupTab by remember { mutableIntStateOf(0) } // 0 = Álbumes, 1 = Artistas

    val albums = remember(state.allTracks) {
        state.allTracks.groupBy { it.displayAlbum }
            .entries
            .sortedBy { it.key.lowercase() }
    }
    val artists = remember(state.allTracks) {
        state.allTracks.groupBy { it.displayArtist }
            .entries
            .sortedBy { it.key.lowercase() }
    }
    val incompleteUris = remember(state.allTracks) {
        state.allTracks.filter { !it.isComplete || !it.hasLyrics }.map { it.uriString }.toSet()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.organize_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Library Health Card
            item {
                val total = state.totalCount.coerceAtLeast(1)
                val completionRatio = if (state.totalCount == 0) 0f else state.completeCount.toFloat() / total
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.organize_health_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "${(completionRatio * 100).toInt()}% organizada",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (incompleteUris.isNotEmpty()) {
                                Button(
                                    onClick = { onBatchAutoTagTracks(incompleteUris) },
                                    modifier = Modifier.testTag("auto_tag_incomplete_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Completar (${incompleteUris.size})")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { completionRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.tertiary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StatPill("Canciones", state.totalCount.toString())
                            StatPill("Con portada", state.withCoverCount.toString())
                            StatPill("Con letra", state.withLyricsCount.toString())
                            StatPill("Completas", state.completeCount.toString())
                        }
                    }
                }
            }

            // Connected Folders Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.organize_folders_header),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = onAddFolder,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Conectar")
                    }
                }
            }

            if (state.folders.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Text(
                            text = "No has conectado carpetas todavía. Conecta una carpeta para escanear subcarpetas, guardar archivos .lrc y renombrar pistas.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(state.folders, key = { it.treeUriString }) { folder ->
                    val folderCount = state.allTracks.count { it.folderUriString == folder.treeUriString }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$folderCount canciones",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRemoveFolder(folder.treeUriString) }) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.organize_remove_folder),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Albums / Artists Toggle
            if (state.allTracks.isNotEmpty()) {
                item {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = groupTab == 0,
                            onClick = { groupTab = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = { Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        ) {
                            Text("Álbumes (${albums.size})")
                        }
                        SegmentedButton(
                            selected = groupTab == 1,
                            onClick = { groupTab = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = { Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        ) {
                            Text("Artistas (${artists.size})")
                        }
                    }
                }

                if (groupTab == 0) {
                    items(albums, key = { "album_${it.key}" }) { (albumName, tracks) ->
                        val coverPath = tracks.firstOrNull { !it.coverCachePath.isNullOrBlank() }?.coverCachePath
                        val missingCount = tracks.count { !it.isComplete || !it.hasLyrics }
                        GroupSummaryCard(
                            title = albumName,
                            subtitle = "${tracks.firstOrNull()?.displayArtist ?: ""} • ${tracks.size} pistas",
                            coverPath = coverPath,
                            missingCount = missingCount,
                            onAutoTagGroup = { onBatchAutoTagTracks(tracks.map { it.uriString }.toSet()) },
                            onClick = { tracks.firstOrNull()?.let(onOpenTrack) }
                        )
                    }
                } else {
                    items(artists, key = { "artist_${it.key}" }) { (artistName, tracks) ->
                        val coverPath = tracks.firstOrNull { !it.coverCachePath.isNullOrBlank() }?.coverCachePath
                        val missingCount = tracks.count { !it.isComplete || !it.hasLyrics }
                        GroupSummaryCard(
                            title = artistName,
                            subtitle = "${tracks.size} canciones en biblioteca",
                            coverPath = coverPath,
                            missingCount = missingCount,
                            onAutoTagGroup = { onBatchAutoTagTracks(tracks.map { it.uriString }.toSet()) },
                            onClick = { tracks.firstOrNull()?.let(onOpenTrack) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GroupSummaryCard(
    title: String,
    subtitle: String,
    coverPath: String?,
    missingCount: Int,
    onAutoTagGroup: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverArtwork(
                coverPath = coverPath,
                contentDescription = title,
                size = 56.dp,
                cornerRadius = 14.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                TagStatusBadge(
                    label = if (missingCount == 0) "Completo" else "$missingCount por completar",
                    active = missingCount == 0,
                    activeColor = MaterialTheme.colorScheme.tertiary
                )
            }
            if (missingCount > 0) {
                IconButton(onClick = onAutoTagGroup) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "Auto-etiquetar grupo",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
