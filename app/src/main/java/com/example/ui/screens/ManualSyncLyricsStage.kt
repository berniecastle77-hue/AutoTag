package com.example.ui.screens

import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TrackEntity
import com.example.data.player.LrcLine
import com.example.data.player.LrcParser
import com.example.ui.components.TagStatusBadge

@Composable
fun ManualSyncLyricsStage(
    track: TrackEntity,
    rawLyrics: String,
    positionMs: Long,
    isSaving: Boolean,
    onSeekTo: (Long) -> Unit,
    onSaveSyncedLyrics: (List<LrcLine>, Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var lines by remember(track.uriString, rawLyrics) {
        mutableStateOf(LrcParser.extractEditableLines(rawLyrics))
    }
    var cursorIndex by remember(track.uriString, rawLyrics) {
        mutableIntStateOf(0)
    }
    var saveLrcSidecar by remember { mutableStateOf(false) }
    var showEditTextDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    LaunchedEffect(cursorIndex, lines.size) {
        if (lines.isNotEmpty() && cursorIndex in lines.indices) {
            listState.animateScrollToItem((cursorIndex - 2).coerceAtLeast(0))
        }
    }

    val stampedCount = remember(lines) { lines.count { it.timeMs >= 0L } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Top Sync Studio Toolbar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sincronización manual",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "$stampedCount/${lines.size} versos marcados • Actual: ${LrcParser.formatTimestamp(positionMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedButton(
                        onClick = { showEditTextDialog = true },
                        modifier = Modifier.testTag("sync_edit_text_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Texto", style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    TextButton(onClick = onCancel) {
                        Text("Listo")
                    }
                }

                if (lines.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    // Global & active-line fine-tuning row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (cursorIndex > 0) cursorIndex--
                            },
                            enabled = cursorIndex > 0,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Verso anterior", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("Anterior", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = {
                                lines = lines.mapIndexed { idx, item ->
                                    if (idx == cursorIndex && item.timeMs >= 0L) {
                                        item.copy(timeMs = (item.timeMs - 250L).coerceAtLeast(0L))
                                    } else item
                                }
                            },
                            enabled = lines.getOrNull(cursorIndex)?.timeMs?.let { it >= 0L } == true,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.FastRewind, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text("-0.25s", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = {
                                lines = lines.mapIndexed { idx, item ->
                                    if (idx == cursorIndex && item.timeMs >= 0L) {
                                        item.copy(timeMs = item.timeMs + 250L)
                                    } else item
                                }
                            },
                            enabled = lines.getOrNull(cursorIndex)?.timeMs?.let { it >= 0L } == true,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("+0.25s", style = MaterialTheme.typography.labelSmall)
                            Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { lines = LrcParser.shiftTimestamps(lines, -500L) },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("Todo -0.5s", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (lines.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Pega o escribe la letra para comenzar a sincronizarla",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(onClick = { showEditTextDialog = true }, shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pegar letra")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("manual_sync_lines_list"),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(lines) { index, line ->
                    val isCursor = index == cursorIndex
                    val isStamped = line.timeMs >= 0L
                    val borderColor = if (isCursor) MaterialTheme.colorScheme.primary else Color.Transparent
                    val bgColor = when {
                        isCursor -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                        isStamped -> MaterialTheme.colorScheme.surfaceContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
                            .clickable {
                                cursorIndex = index
                                if (isStamped) {
                                    onSeekTo(line.timeMs)
                                }
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = bgColor
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TagStatusBadge(
                                label = if (isStamped) LrcParser.formatTimestamp(line.timeMs) else "[--:--.--]",
                                active = isStamped,
                                activeColor = if (isCursor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isCursor) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isStamped) {
                                IconButton(
                                    onClick = {
                                        lines = lines.mapIndexed { idx, item ->
                                            if (idx == index) item.copy(timeMs = LrcParser.UNSYNCED_TIME_MS) else item
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Backspace,
                                        contentDescription = "Borrar marca de tiempo",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Primary Stamp + Save Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (cursorIndex in lines.indices) {
                            lines = lines.mapIndexed { idx, item ->
                                if (idx == cursorIndex) item.copy(timeMs = positionMs) else item
                            }
                            if (cursorIndex + 1 < lines.size) {
                                cursorIndex++
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1.5f)
                        .height(52.dp)
                        .testTag("sync_stamp_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Filled.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (cursorIndex < lines.lastIndex) "Marcar y avanzar" else "Marcar verso",
                        maxLines = 1
                    )
                }

                FilledTonalButton(
                    onClick = { onSaveSyncedLyrics(lines, saveLrcSidecar) },
                    enabled = !isSaving && stampedCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("save_synced_lrc_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Guardar", maxLines = 1)
                }
            }

            if (track.folderUriString != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Guardar también archivo .lrc en la carpeta",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = saveLrcSidecar,
                        onCheckedChange = { saveLrcSidecar = it }
                    )
                }
            }
        }
    }

    if (showEditTextDialog) {
        var draftText by remember(lines) {
            mutableStateOf(LrcParser.toLrcString(lines))
        }
        AlertDialog(
            onDismissRequest = { showEditTextDialog = false },
            title = { Text("Editar texto de la letra") },
            text = {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    placeholder = { Text("Pega cada verso en una línea…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    shape = RoundedCornerShape(14.dp)
                )
            },
            confirmButton = {
                Button(onClick = {
                    lines = LrcParser.extractEditableLines(draftText)
                    cursorIndex = 0
                    showEditTextDialog = false
                }) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Aplicar líneas")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditTextDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}
