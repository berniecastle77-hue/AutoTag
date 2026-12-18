package com.example.data.player

data class LrcLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {

    const val UNSYNCED_TIME_MS = -1L
    private val timestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val metadataTagRegex = Regex("""^\s*\[[a-zA-Z]{2,4}:[^]]*]\s*$""")

    fun parse(rawLyrics: String): List<LrcLine> {
        if (rawLyrics.isBlank()) return emptyList()
        val parsed = mutableListOf<LrcLine>()

        for (rawLine in rawLyrics.lines()) {
            val matches = timestampRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) continue

            val cleanText = rawLine.replace(timestampRegex, "").trim()
            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = match.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val totalMs = minutes * 60_000L + seconds * 1_000L + millis
                parsed.add(LrcLine(timeMs = totalMs, text = cleanText.ifBlank { "♪" }))
            }
        }
        return parsed.sortedBy { it.timeMs }
    }

    fun extractEditableLines(rawLyrics: String): List<LrcLine> {
        if (rawLyrics.isBlank()) return emptyList()
        val result = mutableListOf<LrcLine>()
        for (rawLine in rawLyrics.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (metadataTagRegex.matches(trimmed) && !timestampRegex.containsMatchIn(trimmed)) continue

            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val cleanText = trimmed.replace(timestampRegex, "").trim().ifBlank { "♪" }
                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracRaw = match.groupValues[3]
                    val millis = when (fracRaw.length) {
                        0 -> 0L
                        1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                        else -> fracRaw.take(3).toLongOrNull() ?: 0L
                    }
                    result.add(LrcLine(timeMs = minutes * 60_000L + seconds * 1_000L + millis, text = cleanText))
                }
            } else {
                result.add(LrcLine(timeMs = UNSYNCED_TIME_MS, text = trimmed))
            }
        }
        return result
    }

    fun formatTimestamp(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (safeMs % 1000L) / 10L
        return "[%02d:%02d.%02d]".format(minutes, seconds, centis)
    }

    fun toLrcString(lines: List<LrcLine>): String {
        return lines
            .filter { it.text.isNotBlank() }
            .joinToString("\n") { line ->
                if (line.timeMs >= 0L) {
                    "${formatTimestamp(line.timeMs)} ${line.text.trim()}"
                } else {
                    line.text.trim()
                }
            }
    }

    fun shiftTimestamps(lines: List<LrcLine>, deltaMs: Long): List<LrcLine> {
        return lines.map { line ->
            if (line.timeMs >= 0L) {
                line.copy(timeMs = (line.timeMs + deltaMs).coerceAtLeast(0L))
            } else {
                line
            }
        }
    }

    fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs + 120L) {
                active = i
            } else {
                break
            }
        }
        return active
    }
}
