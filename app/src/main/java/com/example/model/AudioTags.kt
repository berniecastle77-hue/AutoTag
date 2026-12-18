package com.example.model

data class AudioTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val year: String = "",
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val comment: String = "",
    val lyrics: String = "",
    val coverBytes: ByteArray? = null,
    val coverMimeType: String = "image/jpeg",
    val durationMs: Long = 0L,
    val bitrateKbps: Int = 0,
    val format: String = ""
) {
    val hasCover: Boolean get() = coverBytes != null && coverBytes.isNotEmpty()
    val hasLyrics: Boolean get() = lyrics.isNotBlank()
    val isSyncedLyrics: Boolean get() = Regex("""\[\d{2}:\d{2}(\.\d{2,3})?]""").containsMatchIn(lyrics)

    val completenessScore: Int
        get() {
            var score = 0
            if (title.isNotBlank()) score++
            if (artist.isNotBlank()) score++
            if (album.isNotBlank()) score++
            if (year.isNotBlank()) score++
            if (genre.isNotBlank()) score++
            if (hasCover) score += 2
            if (hasLyrics) score += 2
            return score
        }

    val isComplete: Boolean
        get() = title.isNotBlank() && artist.isNotBlank() && album.isNotBlank() && hasCover

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioTags) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            albumArtist == other.albumArtist &&
            year == other.year &&
            trackNumber == other.trackNumber &&
            discNumber == other.discNumber &&
            genre == other.genre &&
            comment == other.comment &&
            lyrics == other.lyrics &&
            coverBytes.contentEquals(other.coverBytes) &&
            coverMimeType == other.coverMimeType &&
            durationMs == other.durationMs &&
            bitrateKbps == other.bitrateKbps &&
            format == other.format
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + albumArtist.hashCode()
        result = 31 * result + year.hashCode()
        result = 31 * result + trackNumber.hashCode()
        result = 31 * result + discNumber.hashCode()
        result = 31 * result + genre.hashCode()
        result = 31 * result + comment.hashCode()
        result = 31 * result + lyrics.hashCode()
        result = 31 * result + (coverBytes?.contentHashCode() ?: 0)
        result = 31 * result + coverMimeType.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + bitrateKbps
        result = 31 * result + format.hashCode()
        return result
    }
}
