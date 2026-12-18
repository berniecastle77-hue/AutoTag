package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val uriString: String,
    val folderUriString: String?,
    val fileName: String,
    val format: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val durationMs: Long,
    val bitrateKbps: Int,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: String,
    val trackNumber: String,
    val discNumber: String,
    val genre: String,
    val comment: String,
    val hasCover: Boolean,
    val coverCachePath: String?,
    val hasLyrics: Boolean,
    val isSyncedLyrics: Boolean,
    val lyricsPreview: String,
    val lastScannedAt: Long
) {
    val displayTitle: String
        get() = title.ifBlank { fileName.substringBeforeLast('.') }

    val displayArtist: String
        get() = artist.ifBlank { "Artista desconocido" }

    val displayAlbum: String
        get() = album.ifBlank { "Álbum desconocido" }

    val isComplete: Boolean
        get() = title.isNotBlank() && artist.isNotBlank() && album.isNotBlank() && hasCover
}
