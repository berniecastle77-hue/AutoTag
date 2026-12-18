package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AudioLibraryRepository
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.TrackEntity
import com.example.data.player.AudioPreviewPlayer
import com.example.data.player.LrcLine
import com.example.data.player.LrcParser
import com.example.data.player.PlaybackState
import com.example.data.player.RepeatMode
import com.example.data.remote.MetadataRepository
import com.example.data.tagger.AudioTagEngine
import com.example.data.tagger.FilenameParser
import com.example.model.AudioTags
import com.example.model.AutoTagApplyOptions
import com.example.model.CoverArtOption
import com.example.model.LyricsResult
import com.example.model.TrackMatchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryFilter(val label: String) {
    ALL("Todas"),
    NO_COVER("Sin portada"),
    NO_LYRICS("Sin letra"),
    INCOMPLETE("Incompletas"),
    COMPLETE("Completas")
}

enum class LibrarySort(val label: String) {
    TITLE("Título"),
    ARTIST("Artista"),
    ALBUM("Álbum"),
    MISSING_FIRST("Incompletas primero")
}

data class BatchProgress(
    val currentIndex: Int,
    val total: Int,
    val currentTrackTitle: String,
    val successes: Int,
    val failures: Int
)

data class LibraryUiState(
    val allTracks: List<TrackEntity> = emptyList(),
    val filteredTracks: List<TrackEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val searchQuery: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val sort: LibrarySort = LibrarySort.TITLE,
    val selectedUris: Set<String> = emptySet(),
    val isScanning: Boolean = false,
    val batchProgress: BatchProgress? = null
) {
    val isSelectionMode: Boolean get() = selectedUris.isNotEmpty()
    val totalCount: Int get() = allTracks.size
    val withCoverCount: Int get() = allTracks.count { it.hasCover }
    val withLyricsCount: Int get() = allTracks.count { it.hasLyrics }
    val completeCount: Int get() = allTracks.count { it.isComplete }
}

data class EditorUiState(
    val isLoading: Boolean = false,
    val track: TrackEntity? = null,
    val tags: AudioTags = AudioTags(),
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
    val saveLrcSidecar: Boolean = false,
    val searchQuery: String = "",
    val remoteMatches: List<TrackMatchResult> = emptyList(),
    val isSearchingMatches: Boolean = false,
    val coverOptions: List<CoverArtOption> = emptyList(),
    val isSearchingCovers: Boolean = false,
    val lyricsOptions: List<LyricsResult> = emptyList(),
    val isSearchingLyrics: Boolean = false,
    val previewLyrics: LyricsResult? = null
)

data class DiscoverUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val trackResults: List<TrackMatchResult> = emptyList(),
    val lyricsResults: List<LyricsResult> = emptyList(),
    val hasSearched: Boolean = false,
    val selectedLyrics: LyricsResult? = null
)

data class PlayerUiState(
    val activeTrack: TrackEntity? = null,
    val activeTags: AudioTags? = null,
    val syncedLines: List<LrcLine> = emptyList(),
    val plainLines: List<String> = emptyList(),
    val isLoadingTags: Boolean = false,
    val isSavingSyncLyrics: Boolean = false
) {
    val hasSyncedLyrics: Boolean get() = syncedLines.isNotEmpty()
    val hasPlainLyrics: Boolean get() = syncedLines.isEmpty() && plainLines.isNotEmpty()
}

class AutoTagViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val tagEngine = AudioTagEngine(application)
    private val metadataRepository = MetadataRepository()
    private val repository = AudioLibraryRepository(
        context = application,
        trackDao = database.trackDao(),
        tagEngine = tagEngine,
        metadataRepository = metadataRepository
    )
    private val previewPlayer = AudioPreviewPlayer(application, viewModelScope)

    private val _searchQuery = MutableStateFlow("")
    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _sort = MutableStateFlow(LibrarySort.TITLE)
    private val _selectedUris = MutableStateFlow<Set<String>>(emptySet())
    private val _isScanning = MutableStateFlow(false)
    private val _batchProgress = MutableStateFlow<BatchProgress?>(null)

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    private val _playerState = MutableStateFlow(PlayerUiState())
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

    val playbackState: StateFlow<PlaybackState> = previewPlayer.state

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        previewPlayer.setOnTrackEnded {
            handleTrackEnded()
        }
    }

    private val filterSortState = combine(
        _searchQuery,
        _filter,
        _sort,
        _selectedUris
    ) { query, filter, sort, selected ->
        FilterSortSnapshot(query, filter, sort, selected)
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        repository.tracks,
        repository.folders,
        filterSortState,
        _isScanning,
        _batchProgress
    ) { tracks, folders, fs, scanning, batch ->
        val query = fs.query.trim().lowercase()
        val filtered = tracks.asSequence()
            .filter { track ->
                when (fs.filter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.NO_COVER -> !track.hasCover
                    LibraryFilter.NO_LYRICS -> !track.hasLyrics
                    LibraryFilter.INCOMPLETE -> !track.isComplete
                    LibraryFilter.COMPLETE -> track.isComplete
                }
            }
            .filter { track ->
                if (query.isBlank()) true
                else {
                    track.displayTitle.lowercase().contains(query) ||
                        track.displayArtist.lowercase().contains(query) ||
                        track.displayAlbum.lowercase().contains(query) ||
                        track.fileName.lowercase().contains(query)
                }
            }
            .let { seq ->
                when (fs.sort) {
                    LibrarySort.TITLE -> seq.sortedBy { it.displayTitle.lowercase() }
                    LibrarySort.ARTIST -> seq.sortedBy { it.displayArtist.lowercase() }
                    LibrarySort.ALBUM -> seq.sortedBy { it.displayAlbum.lowercase() }
                    LibrarySort.MISSING_FIRST -> seq.sortedBy { it.isComplete }
                }
            }
            .toList()

        LibraryUiState(
            allTracks = tracks,
            filteredTracks = filtered,
            folders = folders,
            searchQuery = fs.query,
            filter = fs.filter,
            sort = fs.sort,
            selectedUris = fs.selected,
            isScanning = scanning,
            batchProgress = batch
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    fun setLibrarySearch(query: String) {
        _searchQuery.value = query
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun setLibrarySort(sort: LibrarySort) {
        _sort.value = sort
    }

    fun toggleTrackSelection(uriString: String) {
        _selectedUris.update { current ->
            if (uriString in current) current - uriString else current + uriString
        }
    }

    fun selectAllFiltered() {
        _selectedUris.value = libraryState.value.filteredTracks.map { it.uriString }.toSet()
    }

    fun clearSelection() {
        _selectedUris.value = emptySet()
    }

    fun addFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            val count = runCatching { repository.addAndScanFolder(treeUri) }.getOrElse {
                _messages.tryEmit("No se pudo escanear la carpeta: ${it.localizedMessage}")
                0
            }
            _isScanning.value = false
            _messages.tryEmit("Carpeta escaneada: $count canciones encontradas")
        }
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            val count = runCatching { repository.importIndividualFiles(uris) }.getOrElse {
                _messages.tryEmit("No se pudieron importar los archivos")
                0
            }
            _isScanning.value = false
            if (count > 0) {
                _messages.tryEmit("$count canciones agregadas a tu biblioteca")
            }
        }
    }

    fun rescanLibrary() {
        viewModelScope.launch {
            _isScanning.value = true
            val count = runCatching { repository.rescanAllFolders() }.getOrElse { 0 }
            _isScanning.value = false
            _messages.tryEmit("Biblioteca actualizada ($count canciones)")
        }
    }

    fun removeFolder(treeUriString: String) {
        viewModelScope.launch {
            repository.removeFolder(treeUriString)
            _messages.tryEmit("Carpeta desconectada")
        }
    }

    fun togglePlay(track: TrackEntity) {
        val wasSame = playbackState.value.activeUriString == track.uriString
        previewPlayer.toggleTrack(track.uriString, track.displayTitle, track.displayArtist)
        if (!wasSame || _playerState.value.activeTrack?.uriString != track.uriString) {
            loadPlayerTrackDetails(track)
        }
    }

    fun playTrackInPlayer(track: TrackEntity) {
        previewPlayer.playTrack(track.uriString, track.displayTitle, track.displayArtist)
        loadPlayerTrackDetails(track)
    }

    fun pauseOrResumePlayer() {
        val s = playbackState.value
        if (s.activeUriString == null) {
            val first = libraryState.value.filteredTracks.firstOrNull()
                ?: libraryState.value.allTracks.firstOrNull()
                ?: return
            playTrackInPlayer(first)
            return
        }
        if (s.isPlaying) previewPlayer.pause() else previewPlayer.resume()
    }

    fun playNext() {
        val queue = currentQueue()
        if (queue.isEmpty()) return
        val activeUri = playbackState.value.activeUriString ?: _playerState.value.activeTrack?.uriString
        val nextTrack = if (playbackState.value.shuffleEnabled && queue.size > 1) {
            queue.filter { it.uriString != activeUri }.random()
        } else {
            val idx = queue.indexOfFirst { it.uriString == activeUri }
            if (idx < 0 || idx + 1 >= queue.size) queue.first() else queue[idx + 1]
        }
        playTrackInPlayer(nextTrack)
    }

    fun playPrevious() {
        val queue = currentQueue()
        if (queue.isEmpty()) return
        if (playbackState.value.positionMs > 3500L) {
            previewPlayer.seekTo(0L)
            return
        }
        val activeUri = playbackState.value.activeUriString ?: _playerState.value.activeTrack?.uriString
        val idx = queue.indexOfFirst { it.uriString == activeUri }
        val prevTrack = if (idx <= 0) queue.last() else queue[idx - 1]
        playTrackInPlayer(prevTrack)
    }

    fun toggleShuffle() {
        previewPlayer.toggleShuffle()
    }

    fun cycleRepeatMode() {
        previewPlayer.cycleRepeatMode()
    }

    fun setPlaybackSpeed(speed: Float) {
        previewPlayer.setSpeed(speed)
    }

    fun seekPlayer(posMs: Long) {
        previewPlayer.seekTo(posMs)
    }

    fun stopPlayer() {
        previewPlayer.stop()
        _playerState.value = PlayerUiState()
    }

    fun saveManualSyncedLyrics(
        lines: List<LrcLine>,
        alsoSaveLrcSidecar: Boolean,
        onComplete: () -> Unit = {}
    ) {
        val track = _playerState.value.activeTrack ?: return
        val lrcText = LrcParser.toLrcString(lines)
        viewModelScope.launch {
            _playerState.update { it.copy(isSavingSyncLyrics = true) }
            val currentTags = _playerState.value.activeTags ?: repository.loadTagsForTrack(track)
            val updatedTags = currentTags.copy(lyrics = lrcText)
            val res = repository.saveTagsForTrack(track, updatedTags, alsoSaveLrcSidecar)
            res.onSuccess { updatedTrack ->
                val synced = LrcParser.parse(lrcText)
                val plain = if (synced.isEmpty() && lrcText.isNotBlank()) {
                    lrcText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                } else emptyList()

                _playerState.value = PlayerUiState(
                    activeTrack = updatedTrack,
                    activeTags = updatedTags,
                    syncedLines = synced,
                    plainLines = plain,
                    isLoadingTags = false,
                    isSavingSyncLyrics = false
                )
                if (_editorState.value.track?.uriString == updatedTrack.uriString) {
                    _editorState.update { it.copy(track = updatedTrack, tags = updatedTags, hasUnsavedChanges = false) }
                }
                _messages.tryEmit("Letra sincronizada guardada en ${updatedTrack.fileName}")
                onComplete()
            }.onFailure { err ->
                _playerState.update { it.copy(isSavingSyncLyrics = false) }
                _messages.tryEmit(err.localizedMessage ?: "Error al guardar la letra sincronizada")
            }
        }
    }

    private fun currentQueue(): List<TrackEntity> {
        return libraryState.value.filteredTracks.ifEmpty { libraryState.value.allTracks }
    }

    private fun handleTrackEnded() {
        val mode = playbackState.value.repeatMode
        val current = _playerState.value.activeTrack
        when (mode) {
            RepeatMode.ONE -> if (current != null) playTrackInPlayer(current)
            RepeatMode.ALL -> playNext()
            RepeatMode.OFF -> {
                val queue = currentQueue()
                val idx = queue.indexOfFirst { it.uriString == current?.uriString }
                if (playbackState.value.shuffleEnabled && queue.size > 1) {
                    playNext()
                } else if (idx >= 0 && idx + 1 < queue.size) {
                    playTrackInPlayer(queue[idx + 1])
                }
            }
        }
    }

    private fun loadPlayerTrackDetails(track: TrackEntity) {
        viewModelScope.launch {
            _playerState.update {
                it.copy(
                    activeTrack = track,
                    isLoadingTags = true
                )
            }
            val tags = repository.loadTagsForTrack(track)
            val synced = LrcParser.parse(tags.lyrics)
            val plain = if (synced.isEmpty() && tags.lyrics.isNotBlank()) {
                tags.lyrics.lines().map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            _playerState.value = PlayerUiState(
                activeTrack = track,
                activeTags = tags,
                syncedLines = synced,
                plainLines = plain,
                isLoadingTags = false
            )
            previewPlayer.updateMetadataOnly(
                uriString = track.uriString,
                title = tags.title.ifBlank { track.displayTitle },
                artist = tags.artist.ifBlank { track.displayArtist }
            )
        }
    }

    fun runBatchAutoTag(uris: Set<String> = _selectedUris.value) {
        val targets = libraryState.value.allTracks.filter { it.uriString in uris }
        if (targets.isEmpty() || _batchProgress.value != null) return

        viewModelScope.launch {
            var ok = 0
            var fail = 0
            targets.forEachIndexed { index, track ->
                _batchProgress.value = BatchProgress(
                    currentIndex = index + 1,
                    total = targets.size,
                    currentTrackTitle = track.displayTitle,
                    successes = ok,
                    failures = fail
                )
                val res = repository.autoTagTrack(track)
                if (res.isSuccess) ok++ else fail++
            }
            _batchProgress.value = null
            _selectedUris.value = emptySet()
            _messages.tryEmit("Auto-etiquetado: $ok actualizadas, $fail sin coincidencia")
        }
    }

    fun batchApplyAlbumInfo(album: String, albumArtist: String, year: String, genre: String) {
        val targets = libraryState.value.allTracks.filter { it.uriString in _selectedUris.value }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            var ok = 0
            targets.forEachIndexed { index, track ->
                _batchProgress.value = BatchProgress(
                    currentIndex = index + 1,
                    total = targets.size,
                    currentTrackTitle = track.displayTitle,
                    successes = ok,
                    failures = 0
                )
                val current = repository.loadTagsForTrack(track)
                val updated = current.copy(
                    album = album.ifBlank { current.album },
                    albumArtist = albumArtist.ifBlank { current.albumArtist },
                    year = year.ifBlank { current.year },
                    genre = genre.ifBlank { current.genre }
                )
                if (repository.saveTagsForTrack(track, updated, false).isSuccess) ok++
            }
            _batchProgress.value = null
            _selectedUris.value = emptySet()
            _messages.tryEmit("Álbum aplicado a $ok canciones")
        }
    }

    // ---------------- EDITOR ----------------

    fun openTrackEditor(uriString: String) {
        viewModelScope.launch {
            _editorState.value = EditorUiState(isLoading = true)
            val track = repository.getTrack(uriString)
            if (track == null) {
                _editorState.value = EditorUiState()
                _messages.tryEmit("Canción no encontrada")
                return@launch
            }
            val tags = repository.loadTagsForTrack(track)
            val parsed = FilenameParser.parseFromFilename(track.fileName)
            val suggestedQuery = buildString {
                val a = tags.artist.ifBlank { parsed.artist }
                val t = tags.title.ifBlank { parsed.title }
                if (a.isNotBlank()) append("$a ")
                append(t)
            }.trim()

            _editorState.value = EditorUiState(
                isLoading = false,
                track = track,
                tags = tags,
                searchQuery = suggestedQuery
            )
        }
    }

    fun updateEditorTags(transform: (AudioTags) -> AudioTags) {
        _editorState.update { state ->
            state.copy(
                tags = transform(state.tags),
                hasUnsavedChanges = true
            )
        }
    }

    fun setEditorSearchQuery(query: String) {
        _editorState.update { it.copy(searchQuery = query) }
    }

    fun setSaveLrcSidecar(enabled: Boolean) {
        _editorState.update { it.copy(saveLrcSidecar = enabled) }
    }

    fun searchMatchesForEditor(customQuery: String? = null) {
        val query = (customQuery ?: _editorState.value.searchQuery).trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            _editorState.update { it.copy(isSearchingMatches = true, searchQuery = query) }
            val results = metadataRepository.searchTrackMetadata(query)
            _editorState.update {
                it.copy(isSearchingMatches = false, remoteMatches = results)
            }
            if (results.isEmpty()) {
                _messages.tryEmit("No se encontraron coincidencias para \"$query\"")
            }
        }
    }

    fun applyRemoteMatchToEditor(match: TrackMatchResult, options: AutoTagApplyOptions = AutoTagApplyOptions()) {
        viewModelScope.launch {
            _editorState.update { it.copy(isSearchingMatches = true) }

            val coverPair = if (options.applyCover && match.coverUrl != null) {
                metadataRepository.downloadCoverBytes(match.coverUrl)
            } else null

            val fetchedLyrics = if (options.applyLyrics) {
                metadataRepository.searchLyrics(
                    query = "${match.artist} ${match.title}",
                    trackName = match.title,
                    artistName = match.artist
                ).firstOrNull()?.preferredLyrics.orEmpty()
            } else ""

            _editorState.update { state ->
                val cur = state.tags
                val updated = cur.copy(
                    title = if (options.applyTitle && match.title.isNotBlank()) match.title else cur.title,
                    artist = if (options.applyArtist && match.artist.isNotBlank()) match.artist else cur.artist,
                    album = if (options.applyAlbum && match.album.isNotBlank()) match.album else cur.album,
                    albumArtist = if (options.applyAlbumArtist && match.albumArtist.isNotBlank()) match.albumArtist else cur.albumArtist,
                    year = if (options.applyYear && match.year.isNotBlank()) match.year else cur.year,
                    trackNumber = if (options.applyTrackNumber && match.trackNumber.isNotBlank()) match.trackNumber else cur.trackNumber,
                    discNumber = if (options.applyDiscNumber && match.discNumber.isNotBlank()) match.discNumber else cur.discNumber,
                    genre = if (options.applyGenre && match.genre.isNotBlank()) match.genre else cur.genre,
                    coverBytes = coverPair?.first ?: cur.coverBytes,
                    coverMimeType = coverPair?.second ?: cur.coverMimeType,
                    lyrics = if (options.applyLyrics && fetchedLyrics.isNotBlank()) fetchedLyrics else cur.lyrics
                )
                state.copy(
                    tags = updated,
                    hasUnsavedChanges = true,
                    isSearchingMatches = false
                )
            }
            _messages.tryEmit("Etiquetas aplicadas al editor. Pulsa Guardar para escribir el archivo.")
        }
    }

    fun searchCoversForEditor(customQuery: String? = null) {
        val state = _editorState.value
        val query = (customQuery ?: state.searchQuery).ifBlank {
            "${state.tags.artist} ${state.tags.album.ifBlank { state.tags.title }}"
        }.trim()
        if (query.isBlank()) return

        viewModelScope.launch {
            _editorState.update { it.copy(isSearchingCovers = true) }
            val covers = metadataRepository.searchCoverArt(query)
            _editorState.update { it.copy(isSearchingCovers = false, coverOptions = covers) }
        }
    }

    fun applyCoverFromUrl(url: String) {
        viewModelScope.launch {
            val pair = metadataRepository.downloadCoverBytes(url)
            if (pair == null) {
                _messages.tryEmit("No se pudo descargar esta portada")
                return@launch
            }
            _editorState.update {
                it.copy(
                    tags = it.tags.copy(coverBytes = pair.first, coverMimeType = pair.second),
                    hasUnsavedChanges = true
                )
            }
            _messages.tryEmit("Portada cargada")
        }
    }

    fun applyCoverFromGalleryUri(imageUri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
            }
            if (bytes != null && bytes.isNotEmpty()) {
                _editorState.update {
                    it.copy(
                        tags = it.tags.copy(coverBytes = bytes, coverMimeType = "image/jpeg"),
                        hasUnsavedChanges = true
                    )
                }
                _messages.tryEmit("Portada seleccionada desde galería")
            }
        }
    }

    fun removeCoverInEditor() {
        _editorState.update {
            it.copy(
                tags = it.tags.copy(coverBytes = null),
                hasUnsavedChanges = true
            )
        }
    }

    fun searchLyricsForEditor(customQuery: String? = null) {
        val state = _editorState.value
        val query = (customQuery ?: "${state.tags.artist} ${state.tags.title}").trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            _editorState.update { it.copy(isSearchingLyrics = true) }
            val results = metadataRepository.searchLyrics(
                query = query,
                trackName = state.tags.title,
                artistName = state.tags.artist
            )
            _editorState.update { it.copy(isSearchingLyrics = false, lyricsOptions = results) }
            if (results.isEmpty()) {
                _messages.tryEmit("No se encontraron letras para \"$query\"")
            }
        }
    }

    fun applyLyricsToEditor(lyricsText: String) {
        _editorState.update {
            it.copy(
                tags = it.tags.copy(lyrics = lyricsText),
                hasUnsavedChanges = true
            )
        }
        _messages.tryEmit("Letra aplicada")
    }

    fun saveEditorChanges(onSaved: (() -> Unit)? = null) {
        val state = _editorState.value
        val track = state.track ?: return
        viewModelScope.launch {
            _editorState.update { it.copy(isSaving = true) }
            val res = repository.saveTagsForTrack(track, state.tags, state.saveLrcSidecar)
            res.onSuccess { updatedTrack ->
                _editorState.update {
                    it.copy(
                        isSaving = false,
                        track = updatedTrack,
                        hasUnsavedChanges = false
                    )
                }
                if (_playerState.value.activeTrack?.uriString == updatedTrack.uriString) {
                    loadPlayerTrackDetails(updatedTrack)
                }
                _messages.tryEmit("Metadatos guardados en ${updatedTrack.fileName}")
                onSaved?.invoke()
            }.onFailure { err ->
                _editorState.update { it.copy(isSaving = false) }
                _messages.tryEmit(err.localizedMessage ?: "Error al guardar metadatos")
            }
        }
    }

    fun renameCurrentTrackFromTags() {
        val state = _editorState.value
        val track = state.track ?: return
        val newName = FilenameParser.buildCleanFilename(
            title = state.tags.title,
            artist = state.tags.artist,
            trackNumber = state.tags.trackNumber,
            originalFileName = track.fileName
        )
        if (newName == track.fileName) {
            _messages.tryEmit("El archivo ya tiene ese nombre organizado")
            return
        }
        viewModelScope.launch {
            _editorState.update { it.copy(isSaving = true) }
            val res = repository.renameTrackFile(track, newName)
            res.onSuccess { updatedTrack ->
                _editorState.update { it.copy(isSaving = false, track = updatedTrack) }
                _messages.tryEmit("Renombrado a $newName")
            }.onFailure { err ->
                _editorState.update { it.copy(isSaving = false) }
                _messages.tryEmit(err.localizedMessage ?: "No se pudo renombrar")
            }
        }
    }

    // ---------------- DISCOVER ----------------

    fun setDiscoverQuery(query: String) {
        _discoverState.update { it.copy(query = query) }
    }

    fun searchDiscover() {
        val q = _discoverState.value.query.trim()
        if (q.isBlank()) return
        viewModelScope.launch {
            _discoverState.update { it.copy(isLoading = true, hasSearched = true) }
            coroutineScope {
                val tracksDef = async(Dispatchers.IO) { metadataRepository.searchTrackMetadata(q) }
                val lyricsDef = async(Dispatchers.IO) { metadataRepository.searchLyrics(q) }
                val tracks = tracksDef.await()
                val lyrics = lyricsDef.await()
                _discoverState.update {
                    it.copy(
                        isLoading = false,
                        trackResults = tracks,
                        lyricsResults = lyrics
                    )
                }
            }
        }
    }

    fun openLyricsDetail(lyrics: LyricsResult?) {
        _discoverState.update { it.copy(selectedLyrics = lyrics) }
    }

    fun applyDiscoverMatchToLocalTrack(track: TrackEntity, match: TrackMatchResult) {
        viewModelScope.launch {
            val current = repository.loadTagsForTrack(track)
            val coverPair = match.coverUrl?.let { metadataRepository.downloadCoverBytes(it) }
            val lyrics = metadataRepository.searchLyrics(
                query = "${match.artist} ${match.title}",
                trackName = match.title,
                artistName = match.artist
            ).firstOrNull()?.preferredLyrics.orEmpty()

            val merged = current.copy(
                title = match.title.ifBlank { current.title },
                artist = match.artist.ifBlank { current.artist },
                album = match.album.ifBlank { current.album },
                albumArtist = match.albumArtist.ifBlank { current.albumArtist },
                year = match.year.ifBlank { current.year },
                trackNumber = match.trackNumber.ifBlank { current.trackNumber },
                discNumber = match.discNumber.ifBlank { current.discNumber },
                genre = match.genre.ifBlank { current.genre },
                coverBytes = coverPair?.first ?: current.coverBytes,
                coverMimeType = coverPair?.second ?: current.coverMimeType,
                lyrics = lyrics.ifBlank { current.lyrics }
            )
            repository.saveTagsForTrack(track, merged, false)
                .onSuccess { _messages.tryEmit("Aplicado a ${track.displayTitle}") }
                .onFailure { _messages.tryEmit(it.localizedMessage ?: "Error al aplicar") }
        }
    }

    override fun onCleared() {
        previewPlayer.stop()
        super.onCleared()
    }

    private data class FilterSortSnapshot(
        val query: String,
        val filter: LibraryFilter,
        val sort: LibrarySort,
        val selected: Set<String>
    )
}
