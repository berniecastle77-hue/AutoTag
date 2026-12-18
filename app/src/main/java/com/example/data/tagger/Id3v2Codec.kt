package com.example.data.tagger

import com.example.model.AudioTags
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

object Id3v2Codec {

    private val UTF16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val ID3V1_GENRES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
        "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
        "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
        "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
        "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
        "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
        "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40",
        "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave",
        "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk",
        "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock"
    )

    fun isMp3OrId3(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
            return true
        }
        // Check MPEG frame sync 0xFF 0xE0
        for (i in 0 until minOf(bytes.size - 1, 4096)) {
            if ((bytes[i].toInt() and 0xFF) == 0xFF && (bytes[i + 1].toInt() and 0xE0) == 0xE0) {
                return true
            }
        }
        return false
    }

    fun read(bytes: ByteArray): AudioTags {
        var tags = AudioTags(format = "MP3")
        if (bytes.size >= 10 &&
            bytes[0] == 'I'.code.toByte() &&
            bytes[1] == 'D'.code.toByte() &&
            bytes[2] == '3'.code.toByte()
        ) {
            val majorVersion = bytes[3].toInt() and 0xFF
            val flags = bytes[5].toInt() and 0xFF
            val tagSize = decodeSyncSafe(bytes, 6)
            val totalTagEnd = minOf(10 + tagSize, bytes.size)
            val isUnsync = (flags and 0x80) != 0
            val hasExtendedHeader = (flags and 0x40) != 0

            var offset = 10
            if (hasExtendedHeader && offset + 4 <= totalTagEnd) {
                val extSize = if (majorVersion == 4) decodeSyncSafe(bytes, offset) else decodeInt32(bytes, offset) + 4
                offset += maxOf(4, extSize)
            }

            if (majorVersion >= 3) {
                while (offset + 10 <= totalTagEnd) {
                    val frameIdBytes = bytes.copyOfRange(offset, offset + 4)
                    if (frameIdBytes.all { it == 0.toByte() }) break
                    val frameId = String(frameIdBytes, StandardCharsets.ISO_8859_1)
                    val frameSize = if (majorVersion == 4) {
                        decodeSyncSafe(bytes, offset + 4)
                    } else {
                        decodeInt32(bytes, offset + 4)
                    }
                    val frameFlags = ((bytes[offset + 8].toInt() and 0xFF) shl 8) or (bytes[offset + 9].toInt() and 0xFF)
                    offset += 10

                    if (frameSize <= 0 || offset + frameSize > totalTagEnd) break

                    var payload = bytes.copyOfRange(offset, offset + frameSize)
                    offset += frameSize

                    if (isUnsync || (majorVersion == 4 && (frameFlags and 0x0002) != 0)) {
                        payload = removeUnsync(payload)
                    }

                    tags = applyId3v2Frame(tags, frameId, payload)
                }
            } else if (majorVersion == 2) {
                while (offset + 6 <= totalTagEnd) {
                    val frameIdBytes = bytes.copyOfRange(offset, offset + 3)
                    if (frameIdBytes.all { it == 0.toByte() }) break
                    val frameId = String(frameIdBytes, StandardCharsets.ISO_8859_1)
                    val frameSize = ((bytes[offset + 3].toInt() and 0xFF) shl 16) or
                        ((bytes[offset + 4].toInt() and 0xFF) shl 8) or
                        (bytes[offset + 5].toInt() and 0xFF)
                    offset += 6
                    if (frameSize <= 0 || offset + frameSize > totalTagEnd) break
                    val payload = bytes.copyOfRange(offset, offset + frameSize)
                    offset += frameSize
                    tags = applyId3v22Frame(tags, frameId, payload)
                }
            }
        }

        // ID3v1 fallback if essential fields are still missing
        if (bytes.size >= 128) {
            val v1Start = bytes.size - 128
            if (bytes[v1Start] == 'T'.code.toByte() &&
                bytes[v1Start + 1] == 'A'.code.toByte() &&
                bytes[v1Start + 2] == 'G'.code.toByte()
            ) {
                fun readV1Field(start: Int, len: Int): String {
                    return String(bytes, v1Start + start, len, StandardCharsets.ISO_8859_1)
                        .trimEnd('\u0000', ' ')
                }
                val v1Title = readV1Field(3, 30)
                val v1Artist = readV1Field(33, 30)
                val v1Album = readV1Field(63, 30)
                val v1Year = readV1Field(93, 4)
                val genreIdx = bytes[v1Start + 127].toInt() and 0xFF
                val v1Genre = ID3V1_GENRES.getOrNull(genreIdx).orEmpty()

                tags = tags.copy(
                    title = tags.title.ifBlank { v1Title },
                    artist = tags.artist.ifBlank { v1Artist },
                    album = tags.album.ifBlank { v1Album },
                    year = tags.year.ifBlank { v1Year },
                    genre = tags.genre.ifBlank { v1Genre }
                )
            }
        }

        return tags
    }

    fun write(originalBytes: ByteArray, tags: AudioTags): ByteArray {
        val audioStart = findId3v2End(originalBytes)
        val audioDataEnd = stripId3v1IfPresent(originalBytes)
        val audioPayload = if (audioStart < audioDataEnd) {
            originalBytes.copyOfRange(audioStart, audioDataEnd)
        } else {
            originalBytes.copyOfRange(minOf(audioStart, originalBytes.size), originalBytes.size)
        }

        val frames = ByteArrayOutputStream()
        if (tags.title.isNotBlank()) frames.write(buildTextFrame("TIT2", tags.title))
        if (tags.artist.isNotBlank()) frames.write(buildTextFrame("TPE1", tags.artist))
        if (tags.album.isNotBlank()) frames.write(buildTextFrame("TALB", tags.album))
        if (tags.albumArtist.isNotBlank()) frames.write(buildTextFrame("TPE2", tags.albumArtist))
        if (tags.year.isNotBlank()) {
            frames.write(buildTextFrame("TYER", tags.year.take(4)))
            frames.write(buildTextFrame("TDRC", tags.year))
        }
        if (tags.trackNumber.isNotBlank()) frames.write(buildTextFrame("TRCK", tags.trackNumber))
        if (tags.discNumber.isNotBlank()) frames.write(buildTextFrame("TPOS", tags.discNumber))
        if (tags.genre.isNotBlank()) frames.write(buildTextFrame("TCON", tags.genre))
        if (tags.comment.isNotBlank()) frames.write(buildCommentFrame(tags.comment))
        if (tags.lyrics.isNotBlank()) frames.write(buildLyricsFrame(tags.lyrics))
        val cover = tags.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            frames.write(buildApicFrame(tags.coverMimeType.ifBlank { "image/jpeg" }, cover))
        }

        val frameBytes = frames.toByteArray()
        val paddingSize = 512
        val totalTagBodySize = frameBytes.size + paddingSize

        val out = ByteArrayOutputStream(10 + totalTagBodySize + audioPayload.size)
        // ID3v2.3 header
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
        out.write(encodeSyncSafe(totalTagBodySize))
        out.write(frameBytes)
        out.write(ByteArray(paddingSize))
        out.write(audioPayload)
        return out.toByteArray()
    }

    private fun findId3v2End(bytes: ByteArray): Int {
        if (bytes.size >= 10 &&
            bytes[0] == 'I'.code.toByte() &&
            bytes[1] == 'D'.code.toByte() &&
            bytes[2] == '3'.code.toByte()
        ) {
            val tagSize = decodeSyncSafe(bytes, 6)
            return minOf(10 + tagSize, bytes.size)
        }
        return 0
    }

    private fun stripId3v1IfPresent(bytes: ByteArray): Int {
        if (bytes.size >= 128) {
            val v1Start = bytes.size - 128
            if (bytes[v1Start] == 'T'.code.toByte() &&
                bytes[v1Start + 1] == 'A'.code.toByte() &&
                bytes[v1Start + 2] == 'G'.code.toByte()
            ) {
                return v1Start
            }
        }
        return bytes.size
    }

    private fun applyId3v2Frame(tags: AudioTags, id: String, payload: ByteArray): AudioTags {
        return when (id) {
            "TIT2" -> tags.copy(title = decodeTextFrame(payload))
            "TPE1" -> tags.copy(artist = decodeTextFrame(payload))
            "TALB" -> tags.copy(album = decodeTextFrame(payload))
            "TPE2" -> tags.copy(albumArtist = decodeTextFrame(payload))
            "TYER" -> tags.copy(year = tags.year.ifBlank { decodeTextFrame(payload).take(4) })
            "TDRC" -> tags.copy(year = decodeTextFrame(payload).take(4))
            "TRCK" -> tags.copy(trackNumber = decodeTextFrame(payload))
            "TPOS" -> tags.copy(discNumber = decodeTextFrame(payload))
            "TCON" -> tags.copy(genre = cleanGenre(decodeTextFrame(payload)))
            "COMM" -> tags.copy(comment = tags.comment.ifBlank { decodeLangTextFrame(payload) })
            "USLT" -> tags.copy(lyrics = tags.lyrics.ifBlank { decodeLangTextFrame(payload) })
            "APIC" -> {
                val (mime, picBytes) = decodeApicFrame(payload)
                if (picBytes != null && picBytes.isNotEmpty() && tags.coverBytes == null) {
                    tags.copy(coverBytes = picBytes, coverMimeType = mime)
                } else tags
            }
            else -> tags
        }
    }

    private fun applyId3v22Frame(tags: AudioTags, id: String, payload: ByteArray): AudioTags {
        return when (id) {
            "TT2" -> tags.copy(title = decodeTextFrame(payload))
            "TP1" -> tags.copy(artist = decodeTextFrame(payload))
            "TAL" -> tags.copy(album = decodeTextFrame(payload))
            "TP2" -> tags.copy(albumArtist = decodeTextFrame(payload))
            "TYE" -> tags.copy(year = decodeTextFrame(payload).take(4))
            "TRK" -> tags.copy(trackNumber = decodeTextFrame(payload))
            "TPA" -> tags.copy(discNumber = decodeTextFrame(payload))
            "TCO" -> tags.copy(genre = cleanGenre(decodeTextFrame(payload)))
            "ULT" -> tags.copy(lyrics = tags.lyrics.ifBlank { decodeLangTextFrame(payload) })
            "PIC" -> {
                if (payload.size > 6 && tags.coverBytes == null) {
                    val fmt = String(payload, 1, 3, StandardCharsets.ISO_8859_1).lowercase()
                    val mime = if (fmt == "png") "image/png" else "image/jpeg"
                    val enc = payload[0].toInt() and 0xFF
                    val descEnd = findNullTerminator(payload, 5, enc)
                    val imgStart = minOf(descEnd + terminatorSize(enc), payload.size)
                    if (imgStart < payload.size) {
                        tags.copy(coverBytes = payload.copyOfRange(imgStart, payload.size), coverMimeType = mime)
                    } else tags
                } else tags
            }
            else -> tags
        }
    }

    private fun cleanGenre(raw: String): String {
        val match = Regex("""^\((\d+)\)(.*)$""").find(raw.trim())
        if (match != null) {
            val idx = match.groupValues[1].toIntOrNull()
            val extra = match.groupValues[2].trim()
            if (extra.isNotBlank()) return extra
            if (idx != null) return ID3V1_GENRES.getOrNull(idx).orEmpty()
        }
        return raw.trim()
    }

    private fun decodeTextFrame(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val encoding = payload[0].toInt() and 0xFF
        return decodeEncodedString(payload, 1, payload.size, encoding)
            .replace('\u0000', ' ')
            .trim()
    }

    private fun decodeLangTextFrame(payload: ByteArray): String {
        if (payload.size <= 4) return ""
        val encoding = payload[0].toInt() and 0xFF
        val descEnd = findNullTerminator(payload, 4, encoding)
        val textStart = minOf(descEnd + terminatorSize(encoding), payload.size)
        return decodeEncodedString(payload, textStart, payload.size, encoding)
            .trimEnd('\u0000')
    }

    private fun decodeApicFrame(payload: ByteArray): Pair<String, ByteArray?> {
        if (payload.size < 4) return "image/jpeg" to null
        val encoding = payload[0].toInt() and 0xFF
        var idx = 1
        while (idx < payload.size && payload[idx] != 0.toByte()) idx++
        val mime = String(payload, 1, idx - 1, StandardCharsets.ISO_8859_1).ifBlank { "image/jpeg" }
        idx++ // skip null
        if (idx >= payload.size) return mime to null
        idx++ // skip picture type
        val descEnd = findNullTerminator(payload, idx, encoding)
        val picStart = minOf(descEnd + terminatorSize(encoding), payload.size)
        if (picStart >= payload.size) return mime to null
        val actualMime = if (mime == "image/png" || mime == "image/jpeg") mime else "image/jpeg"
        return actualMime to payload.copyOfRange(picStart, payload.size)
    }

    private fun decodeEncodedString(bytes: ByteArray, start: Int, end: Int, encoding: Int): String {
        if (start >= end) return ""
        val slice = bytes.copyOfRange(start, end)
        return when (encoding) {
            0 -> String(slice, StandardCharsets.ISO_8859_1)
            1 -> String(slice, Charset.forName("UTF-16"))
            2 -> String(slice, StandardCharsets.UTF_16BE)
            3 -> String(slice, StandardCharsets.UTF_8)
            else -> String(slice, StandardCharsets.UTF_8)
        }
    }

    private fun findNullTerminator(bytes: ByteArray, start: Int, encoding: Int): Int {
        var i = start
        if (encoding == 1 || encoding == 2) {
            while (i + 1 < bytes.size) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) return i
                i += 2
            }
            return bytes.size
        } else {
            while (i < bytes.size) {
                if (bytes[i] == 0.toByte()) return i
                i++
            }
            return bytes.size
        }
    }

    private fun terminatorSize(encoding: Int): Int = if (encoding == 1 || encoding == 2) 2 else 1

    private fun buildTextFrame(frameId: String, text: String): ByteArray {
        val textBytes = text.toByteArray(StandardCharsets.UTF_16LE)
        val payload = ByteArray(1 + 2 + textBytes.size)
        payload[0] = 0x01 // UTF-16 with BOM (universally supported in ID3v2.3)
        payload[1] = UTF16_LE_BOM[0]
        payload[2] = UTF16_LE_BOM[1]
        System.arraycopy(textBytes, 0, payload, 3, textBytes.size)
        return wrapFrame(frameId, payload)
    }

    private fun buildCommentFrame(comment: String): ByteArray {
        val textBytes = comment.toByteArray(StandardCharsets.UTF_16LE)
        val payload = ByteArrayOutputStream(1 + 3 + 4 + 2 + textBytes.size)
        payload.write(0x01)
        payload.write("eng".toByteArray(StandardCharsets.ISO_8859_1))
        payload.write(UTF16_LE_BOM)
        payload.write(byteArrayOf(0, 0)) // empty description
        payload.write(UTF16_LE_BOM)
        payload.write(textBytes)
        return wrapFrame("COMM", payload.toByteArray())
    }

    private fun buildLyricsFrame(lyrics: String): ByteArray {
        val textBytes = lyrics.toByteArray(StandardCharsets.UTF_16LE)
        val payload = ByteArrayOutputStream(1 + 3 + 4 + 2 + textBytes.size)
        payload.write(0x01)
        payload.write("eng".toByteArray(StandardCharsets.ISO_8859_1))
        payload.write(UTF16_LE_BOM)
        payload.write(byteArrayOf(0, 0)) // empty content descriptor
        payload.write(UTF16_LE_BOM)
        payload.write(textBytes)
        return wrapFrame("USLT", payload.toByteArray())
    }

    private fun buildApicFrame(mimeType: String, imageBytes: ByteArray): ByteArray {
        val mimeBytes = mimeType.toByteArray(StandardCharsets.ISO_8859_1)
        val payload = ByteArrayOutputStream(1 + mimeBytes.size + 1 + 1 + 1 + imageBytes.size)
        payload.write(0x00) // ISO-8859-1 description
        payload.write(mimeBytes)
        payload.write(0x00) // null terminate mime
        payload.write(0x03) // 0x03 = Front cover
        payload.write(0x00) // empty description null
        payload.write(imageBytes)
        return wrapFrame("APIC", payload.toByteArray())
    }

    private fun wrapFrame(frameId: String, payload: ByteArray): ByteArray {
        val out = ByteArray(10 + payload.size)
        val idBytes = frameId.toByteArray(StandardCharsets.ISO_8859_1)
        System.arraycopy(idBytes, 0, out, 0, 4)
        val sizeBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size).array()
        System.arraycopy(sizeBuf, 0, out, 4, 4)
        out[8] = 0
        out[9] = 0
        System.arraycopy(payload, 0, out, 10, payload.size)
        return out
    }

    private fun removeUnsync(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            out.write(bytes[i].toInt())
            if (bytes[i] == 0xFF.toByte() && i + 1 < bytes.size && bytes[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    private fun decodeSyncSafe(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun encodeSyncSafe(value: Int): ByteArray {
        return byteArrayOf(
            ((value shr 21) and 0x7F).toByte(),
            ((value shr 14) and 0x7F).toByte(),
            ((value shr 7) and 0x7F).toByte(),
            (value and 0x7F).toByte()
        )
    }

    private fun decodeInt32(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }
}
