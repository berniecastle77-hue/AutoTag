package com.example.data.tagger

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.example.model.AudioTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class AudioTagEngine(private val context: Context) {

    suspend fun readTags(uri: Uri, fileName: String): AudioTags = withContext(Dispatchers.IO) {
        val bytes = readBytes(uri) ?: return@withContext AudioTags(format = detectFormat(fileName, null))
        var tags = when {
            FlacCodec.isFlac(bytes) -> FlacCodec.read(bytes)
            Mp4Codec.isMp4(bytes) -> Mp4Codec.read(bytes)
            Id3v2Codec.isMp3OrId3(bytes) -> Id3v2Codec.read(bytes)
            else -> AudioTags(format = detectFormat(fileName, bytes))
        }

        // Supplement with Android MediaMetadataRetriever for duration, bitrate, and exotic containers
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            val mmrTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
            val mmrArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val mmrAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val mmrAlbumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty()
            val mmrYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty().take(4)
            val mmrGenre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty()
            val mmrTrack = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty()
            val mmrPic = retriever.embeddedPicture

            tags = tags.copy(
                title = tags.title.ifBlank { mmrTitle },
                artist = tags.artist.ifBlank { mmrArtist },
                album = tags.album.ifBlank { mmrAlbum },
                albumArtist = tags.albumArtist.ifBlank { mmrAlbumArtist },
                year = tags.year.ifBlank { mmrYear },
                genre = tags.genre.ifBlank { mmrGenre },
                trackNumber = tags.trackNumber.ifBlank { mmrTrack },
                coverBytes = tags.coverBytes ?: mmrPic,
                durationMs = if (dur > 0) dur else tags.durationMs,
                bitrateKbps = if (bitrateBps > 0) bitrateBps / 1000 else tags.bitrateKbps,
                format = tags.format.ifBlank { detectFormat(fileName, bytes) }
            )
        } catch (_: Exception) {
            if (tags.format.isBlank()) {
                tags = tags.copy(format = detectFormat(fileName, bytes))
            }
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
        tags
    }

    suspend fun writeTags(uri: Uri, fileName: String, tags: AudioTags): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val originalBytes = readBytes(uri)
                ?: error("No se pudo leer el archivo de audio")

            val updatedBytes = when {
                FlacCodec.isFlac(originalBytes) -> FlacCodec.write(originalBytes, tags)
                Mp4Codec.isMp4(originalBytes) -> Mp4Codec.write(originalBytes, tags)
                Id3v2Codec.isMp3OrId3(originalBytes) || fileName.endsWith(".mp3", ignoreCase = true) -> {
                    Id3v2Codec.write(originalBytes, tags)
                }
                else -> error("Formato aún no compatible para escritura directa (${detectFormat(fileName, originalBytes)})")
            }

            if (updatedBytes.isEmpty()) {
                error("Error interno al empaquetar las etiquetas")
            }

            // Stage in temp cache file first to ensure integrity
            val tempFile = File.createTempFile("autotag_stage_", ".tmp", context.cacheDir)
            try {
                FileOutputStream(tempFile).use { fos ->
                    fos.write(updatedBytes)
                    fos.fd.sync()
                }
                writeBytesToUri(uri, tempFile)
            } finally {
                tempFile.delete()
            }
        }
    }

    suspend fun writeLrcSidecar(
        folderTreeUri: Uri,
        audioFileName: String,
        lyrics: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (lyrics.isBlank()) return@runCatching
            val lrcName = audioFileName.substringBeforeLast('.') + ".lrc"
            val treeDocId = DocumentsContract.getTreeDocumentId(folderTreeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(folderTreeUri, treeDocId)

            val existingLrcUri = findChildDocumentUri(folderTreeUri, treeDocId, lrcName)
            val targetUri = existingLrcUri ?: DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/octet-stream",
                lrcName
            ) ?: error("No se pudo crear el archivo .lrc")

            context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(lyrics.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("No se pudo escribir el archivo .lrc")
        }
    }

    suspend fun renameDocument(uri: Uri, newDisplayName: String): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            DocumentsContract.renameDocument(context.contentResolver, uri, newDisplayName)
                ?: error("El proveedor de almacenamiento no permite renombrar este archivo")
        }
    }

    fun cacheCoverBytes(uriString: String, coverBytes: ByteArray?): String? {
        if (coverBytes == null || coverBytes.isEmpty()) return null
        val coversDir = File(context.cacheDir, "covers").apply { mkdirs() }
        val file = File(coversDir, "${uriString.hashCode().toUInt()}.jpg")
        file.writeBytes(coverBytes)
        return file.absolutePath
    }

    private fun readBytes(uri: Uri): ByteArray? {
        return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }

    private fun writeBytesToUri(uri: Uri, sourceFile: File) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
        if (pfd != null) {
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { out ->
                    out.channel.truncate(0)
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    out.fd.sync()
                }
            }
            return
        }
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            sourceFile.inputStream().use { input ->
                input.copyTo(out)
            }
            out.flush()
        } ?: error("Sin permisos de escritura para este archivo")
    }

    private fun findChildDocumentUri(treeUri: Uri, parentDocId: String, targetName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)
                if (name.equals(targetName, ignoreCase = true)) {
                    val docId = cursor.getString(idIdx)
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }
            }
        }
        return null
    }

    private fun detectFormat(fileName: String, bytes: ByteArray?): String {
        if (bytes != null) {
            if (FlacCodec.isFlac(bytes)) return "FLAC"
            if (Mp4Codec.isMp4(bytes)) return "M4A"
            if (Id3v2Codec.isMp3OrId3(bytes)) return "MP3"
        }
        return fileName.substringAfterLast('.', "AUDIO").uppercase()
    }
}
