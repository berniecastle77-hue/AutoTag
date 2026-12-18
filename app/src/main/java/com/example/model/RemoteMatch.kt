package com.example.model

enum class MetadataSource(val label: String) {
    ITUNES("iTunes"),
    MUSICBRAINZ("MusicBrainz"),
    LRCLIB("LRCLIB")
}

data class TrackMatchResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val year: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val coverUrl: String? = null,
    val coverUrlSmall: String? = null,
    val durationMs: Long = 0L,
    val source: MetadataSource,
    val releaseId: String? = null
)

data class LyricsResult(
    val id: String,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSec: Double,
    val plainLyrics: String,
    val syncedLyrics: String
) {
    val hasSynced: Boolean get() = syncedLyrics.isNotBlank()
    val preferredLyrics: String get() = syncedLyrics.ifBlank { plainLyrics }
}

data class CoverArtOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val imageUrl: String,
    val thumbnailUrl: String,
    val source: MetadataSource
)

data class AutoTagApplyOptions(
    val applyTitle: Boolean = true,
    val applyArtist: Boolean = true,
    val applyAlbum: Boolean = true,
    val applyAlbumArtist: Boolean = true,
    val applyYear: Boolean = true,
    val applyTrackNumber: Boolean = true,
    val applyDiscNumber: Boolean = true,
    val applyGenre: Boolean = true,
    val applyCover: Boolean = true,
    val applyLyrics: Boolean = true
)
