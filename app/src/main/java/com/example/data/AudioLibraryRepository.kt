package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.data.local.FolderEntity
import com.example.data.local.TrackDao
import com.example.data.local.TrackEntity
import com.example.data.remote.MetadataRepository
import com.example.data.tagger.AudioTagEngine
import com.example.data.tagger.FilenameParser
import com.example.model.AudioTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class AudioLibraryRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    val tagEngine: AudioTagEngine,
    val metadataRepository: MetadataRepository
) {
    private val supportedExtensions = setOf("mp3", "m4a", "flac", "ogg", "wav", "aac", "opus")

    val tracks: Flow<List<TrackEntity>> = trackDao.observeAllTracks()
    val folders: Flow<List<FolderEntity>> = trackDao.observeFolders()

    suspend fun addAndScanFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
        }

        val folderName = resolveTreeDisplayName(treeUri)
        trackDao.upsertFolder(
            FolderEntity(
                treeUriString = treeUri.toString(),
                displayName = folderName,
                addedAt = System.currentTimeMillis()
            )
        )
        scanFolder(treeUri)
    }

    suspend fun scanFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val foundFiles = mutableListOf<ScannedDoc>()
        collectAudioDocsRecursive(treeUri, treeDocId, foundFiles)

        val scannedEntities = foundFiles.map { doc ->
            buildTrackEntity(doc.uri, doc.name, doc.size, doc.lastModified, treeUri.toString())
        }
        trackDao.deleteTracksInFolder(treeUri.toString())
        if (scannedEntities.isNotEmpty()) {
            trackDao.upsertTracks(scannedEntities)
        }
        scannedEntities.size
    }

    suspend fun rescanAllFolders(): Int = withContext(Dispatchers.IO) {
        var total = 0
        for (folder in trackDao.getAllFolders()) {
            runCatching {
                total += scanFolder(Uri.parse(folder.treeUriString))
            }
        }
        total
    }

    suspend fun removeFolder(treeUriString: String) = withContext(Dispatchers.IO) {
        trackDao.deleteTracksInFolder(treeUriString)
        trackDao.deleteFolder(treeUriString)
    }

    suspend fun importIndividualFiles(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var added = 0
        val entities = mutableListOf<TrackEntity>()
        for (uri in uris) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (_: SecurityException) {
            }

            val meta = querySingleUriMetadata(uri) ?: continue
            entities.add(buildTrackEntity(uri, meta.name, meta.size, meta.lastModified, null))
            added++
        }
        if (entities.isNotEmpty()) {
            trackDao.upsertTracks(entities)
        }
        added
    }

    suspend fun getTrack(uriString: String): TrackEntity? = trackDao.getTrackByUri(uriString)

    suspend fun loadTagsForTrack(track: TrackEntity): AudioTags {
        return tagEngine.readTags(Uri.parse(track.uriString), track.fileName)
    }

    suspend fun saveTagsForTrack(
        track: TrackEntity,
        updatedTags: AudioTags,
        saveLrcSidecar: Boolean
    ): Result<TrackEntity> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(track.uriString)
        val writeResult = tagEngine.writeTags(uri, track.fileName, updatedTags)
        if (writeResult.isFailure) {
            return@withContext Result.failure(writeResult.exceptionOrNull() ?: Exception("Error al guardar"))
        }

        if (saveLrcSidecar && track.folderUriString != null && updatedTags.lyrics.isNotBlank()) {
            tagEngine.writeLrcSidecar(
                folderTreeUri = Uri.parse(track.folderUriString),
                audioFileName = track.fileName,
                lyrics = updatedTags.lyrics
            )
        }

        val refreshed = buildTrackEntity(
            uri = uri,
            fileName = track.fileName,
            sizeBytes = track.sizeBytes,
            lastModified = System.currentTimeMillis(),
            folderUriString = track.folderUriString,
            knownTags = updatedTags
        )
        trackDao.upsertTrack(refreshed)
        Result.success(refreshed)
    }

    suspend fun renameTrackFile(track: TrackEntity, newFileName: String): Result<TrackEntity> = withContext(Dispatchers.IO) {
        val oldUri = Uri.parse(track.uriString)
        val renamedResult = tagEngine.renameDocument(oldUri, newFileName)
        if (renamedResult.isFailure) {
            return@withContext Result.failure(renamedResult.exceptionOrNull() ?: Exception("No se pudo renombrar"))
        }
        val newUri = renamedResult.getOrThrow()
        trackDao.deleteTrackByUri(track.uriString)
        val updated = track.copy(
            uriString = newUri.toString(),
            fileName = newFileName,
            lastModified = System.currentTimeMillis()
        )
        trackDao.upsertTrack(updated)
        Result.success(updated)
    }

    suspend fun autoTagTrack(track: TrackEntity): Result<TrackEntity> = withContext(Dispatchers.IO) {
        val currentTags = loadTagsForTrack(track)
        val parsed = FilenameParser.parseFromFilename(track.fileName)
        val query = buildString {
            val a = currentTags.artist.ifBlank { parsed.artist }
            val t = currentTags.title.ifBlank { parsed.title }
            if (a.isNotBlank()) append("$a ")
            append(t)
        }.trim()

        val matches = metadataRepository.searchTrackMetadata(query)
        val bestMatch = matches.firstOrNull()
            ?: return@withContext Result.failure(Exception("Sin coincidencias para ${track.displayTitle}"))

        val coverPair = bestMatch.coverUrl?.let { metadataRepository.downloadCoverBytes(it) }
        val lyricsList = metadataRepository.searchLyrics(
            query = "${bestMatch.artist} ${bestMatch.title}",
            trackName = bestMatch.title,
            artistName = bestMatch.artist
        )
        val bestLyrics = lyricsList.firstOrNull()?.preferredLyrics.orEmpty()

        val merged = currentTags.copy(
            title = bestMatch.title.ifBlank { currentTags.title },
            artist = bestMatch.artist.ifBlank { currentTags.artist },
            album = bestMatch.album.ifBlank { currentTags.album },
            albumArtist = bestMatch.albumArtist.ifBlank { currentTags.albumArtist },
            year = bestMatch.year.ifBlank { currentTags.year },
            trackNumber = bestMatch.trackNumber.ifBlank { currentTags.trackNumber },
            discNumber = bestMatch.discNumber.ifBlank { currentTags.discNumber },
            genre = bestMatch.genre.ifBlank { currentTags.genre },
            lyrics = bestLyrics.ifBlank { currentTags.lyrics },
            coverBytes = coverPair?.first ?: currentTags.coverBytes,
            coverMimeType = coverPair?.second ?: currentTags.coverMimeType
        )

        saveTagsForTrack(track, merged, saveLrcSidecar = false)
    }

    private suspend fun buildTrackEntity(
        uri: Uri,
        fileName: String,
        sizeBytes: Long,
        lastModified: Long,
        folderUriString: String?,
        knownTags: AudioTags? = null
    ): TrackEntity {
        val tags = knownTags ?: tagEngine.readTags(uri, fileName)
        val coverPath = tagEngine.cacheCoverBytes(uri.toString(), tags.coverBytes)
        return TrackEntity(
            uriString = uri.toString(),
            folderUriString = folderUriString,
            fileName = fileName,
            format = tags.format.ifBlank { fileName.substringAfterLast('.', "AUDIO").uppercase() },
            sizeBytes = sizeBytes,
            lastModified = lastModified,
            durationMs = tags.durationMs,
            bitrateKbps = tags.bitrateKbps,
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            year = tags.year,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber,
            genre = tags.genre,
            comment = tags.comment,
            hasCover = tags.hasCover,
            coverCachePath = coverPath,
            hasLyrics = tags.hasLyrics,
            isSyncedLyrics = tags.isSyncedLyrics,
            lyricsPreview = tags.lyrics.lines().take(2).joinToString(" ").take(90),
            lastScannedAt = System.currentTimeMillis()
        )
    }

    private fun collectAudioDocsRecursive(
        treeUri: Uri,
        parentDocId: String,
        out: MutableList<ScannedDoc>
    ) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx)
                val name = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx).orEmpty()
                val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectAudioDocsRecursive(treeUri, docId, out)
                } else {
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (mime.startsWith("audio/") || ext in supportedExtensions) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        out.add(ScannedDoc(docUri, name, size, mod))
                    }
                }
            }
        }
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (docId != null) {
            val clean = docId.substringAfterLast(':')
            if (clean.isNotBlank()) return clean.substringAfterLast('/')
        }
        return treeUri.lastPathSegment?.substringAfterLast(':') ?: "Carpeta de música"
    }

    private fun querySingleUriMetadata(uri: Uri): ScannedDoc? {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "audio.mp3"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return ScannedDoc(uri, name, size, System.currentTimeMillis())
    }

    private data class ScannedDoc(
        val uri: Uri,
        val name: String,
        val size: Long,
        val lastModified: Long
    )
}
