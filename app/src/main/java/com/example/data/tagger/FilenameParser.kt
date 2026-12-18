package com.example.data.tagger

object FilenameParser {

    data class ParsedQuery(
        val artist: String,
        val title: String,
        val searchQuery: String
    )

    private val bracketJunkRegex = Regex("""\[[^\]]*]|\((?:official|lyric|audio|video|hd|4k|hq|visualizer|remaster|feat\.?[^)]*|ft\.?[^)]*|explicit|clean)[^)]*\)""", RegexOption.IGNORE_CASE)
    private val leadingTrackNumRegex = Regex("""^\s*\d{1,3}[\s._-]+""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun parseFromFilename(fileName: String): ParsedQuery {
        val base = fileName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace(bracketJunkRegex, " ")
            .replace(leadingTrackNumRegex, "")
            .replace(multiSpaceRegex, " ")
            .trim()

        val parts = base.split(" - ", limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size == 2) {
            ParsedQuery(
                artist = parts[0],
                title = parts[1],
                searchQuery = "${parts[0]} ${parts[1]}"
            )
        } else {
            ParsedQuery(
                artist = "",
                title = base,
                searchQuery = base
            )
        }
    }

    fun buildCleanFilename(
        title: String,
        artist: String,
        trackNumber: String,
        originalFileName: String
    ): String {
        val ext = originalFileName.substringAfterLast('.', "mp3")
        val cleanTrack = trackNumber.substringBefore('/').trim().toIntOrNull()
        val trackPrefix = if (cleanTrack != null && cleanTrack > 0) {
            "%02d - ".format(cleanTrack)
        } else ""

        val safeArtist = sanitizeFilePart(artist)
        val safeTitle = sanitizeFilePart(title.ifBlank { originalFileName.substringBeforeLast('.') })

        val stem = buildString {
            append(trackPrefix)
            if (safeArtist.isNotBlank()) {
                append(safeArtist)
                append(" - ")
            }
            append(safeTitle)
        }.take(120).trim()

        return "$stem.$ext"
    }

    private fun sanitizeFilePart(input: String): String =
        input.replace(Regex("""[\\/:*?"<>|]"""), "")
            .replace(multiSpaceRegex, " ")
            .trim()
}
