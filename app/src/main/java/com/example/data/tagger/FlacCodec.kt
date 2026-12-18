package com.example.data.tagger

import com.example.model.AudioTags
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

object FlacCodec {

    private const val BLOCK_VORBIS_COMMENT = 4
    private const val BLOCK_PICTURE = 6

    fun isFlac(bytes: ByteArray): Boolean {
        return bytes.size >= 8 &&
            bytes[0] == 'f'.code.toByte() &&
            bytes[1] == 'L'.code.toByte() &&
            bytes[2] == 'a'.code.toByte() &&
            bytes[3] == 'C'.code.toByte()
    }

    fun read(bytes: ByteArray): AudioTags {
        if (!isFlac(bytes)) return AudioTags()
        var tags = AudioTags(format = "FLAC")
        var pos = 4
        var isLast = false

        while (!isLast && pos + 4 <= bytes.size) {
            val header = bytes[pos].toInt() and 0xFF
            isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val length = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + length > bytes.size) break

            val blockData = bytes.copyOfRange(pos, pos + length)
            pos += length

            when (blockType) {
                BLOCK_VORBIS_COMMENT -> tags = parseVorbisComments(tags, blockData)
                BLOCK_PICTURE -> {
                    val (mime, picBytes) = parsePictureBlock(blockData)
                    if (picBytes != null && tags.coverBytes == null) {
                        tags = tags.copy(coverBytes = picBytes, coverMimeType = mime)
                    }
                }
            }
        }
        return tags
    }

    fun write(originalBytes: ByteArray, tags: AudioTags): ByteArray {
        if (!isFlac(originalBytes)) return originalBytes

        val preservedBlocks = mutableListOf<Pair<Int, ByteArray>>()
        var pos = 4
        var isLast = false

        while (!isLast && pos + 4 <= originalBytes.size) {
            val header = originalBytes[pos].toInt() and 0xFF
            isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val length = ((originalBytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((originalBytes[pos + 2].toInt() and 0xFF) shl 8) or
                (originalBytes[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + length > originalBytes.size) break
            val blockData = originalBytes.copyOfRange(pos, pos + length)
            pos += length

            if (blockType != BLOCK_VORBIS_COMMENT && blockType != BLOCK_PICTURE && blockType != 1) {
                preservedBlocks.add(blockType to blockData)
            }
        }

        val audioFramesStart = pos
        val allBlocks = mutableListOf<Pair<Int, ByteArray>>()
        allBlocks.addAll(preservedBlocks)
        allBlocks.add(BLOCK_VORBIS_COMMENT to buildVorbisCommentBlock(tags))
        val cover = tags.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            allBlocks.add(BLOCK_PICTURE to buildPictureBlock(tags.coverMimeType.ifBlank { "image/jpeg" }, cover))
        }

        val out = ByteArrayOutputStream(originalBytes.size + (cover?.size ?: 0) + 1024)
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
        allBlocks.forEachIndexed { index, (type, data) ->
            val lastFlag = if (index == allBlocks.lastIndex) 0x80 else 0x00
            out.write(lastFlag or (type and 0x7F))
            out.write((data.size shr 16) and 0xFF)
            out.write((data.size shr 8) and 0xFF)
            out.write(data.size and 0xFF)
            out.write(data)
        }
        if (audioFramesStart < originalBytes.size) {
            out.write(originalBytes, audioFramesStart, originalBytes.size - audioFramesStart)
        }
        return out.toByteArray()
    }

    private fun parseVorbisComments(initial: AudioTags, data: ByteArray): AudioTags {
        if (data.size < 8) return initial
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = buf.int
        if (vendorLen < 0 || 4 + vendorLen + 4 > data.size) return initial
        buf.position(4 + vendorLen)
        val commentCount = buf.int
        var tags = initial

        repeat(maxOf(0, commentCount)) {
            if (buf.remaining() < 4) return tags
            val len = buf.int
            if (len < 0 || buf.remaining() < len) return tags
            val strBytes = ByteArray(len)
            buf.get(strBytes)
            val entry = String(strBytes, StandardCharsets.UTF_8)
            val eqIdx = entry.indexOf('=')
            if (eqIdx > 0) {
                val key = entry.substring(0, eqIdx).uppercase()
                val value = entry.substring(eqIdx + 1)
                tags = when (key) {
                    "TITLE" -> tags.copy(title = value)
                    "ARTIST" -> tags.copy(artist = value)
                    "ALBUM" -> tags.copy(album = value)
                    "ALBUMARTIST", "ALBUM ARTIST" -> tags.copy(albumArtist = value)
                    "DATE", "YEAR" -> tags.copy(year = value.take(4))
                    "TRACKNUMBER" -> tags.copy(trackNumber = value)
                    "DISCNUMBER" -> tags.copy(discNumber = value)
                    "GENRE" -> tags.copy(genre = value)
                    "COMMENT", "DESCRIPTION" -> tags.copy(comment = value)
                    "LYRICS", "UNSYNCEDLYRICS" -> tags.copy(lyrics = tags.lyrics.ifBlank { value })
                    else -> tags
                }
            }
        }
        return tags
    }

    private fun buildVorbisCommentBlock(tags: AudioTags): ByteArray {
        val entries = mutableListOf<String>()
        if (tags.title.isNotBlank()) entries.add("TITLE=${tags.title}")
        if (tags.artist.isNotBlank()) entries.add("ARTIST=${tags.artist}")
        if (tags.album.isNotBlank()) entries.add("ALBUM=${tags.album}")
        if (tags.albumArtist.isNotBlank()) entries.add("ALBUMARTIST=${tags.albumArtist}")
        if (tags.year.isNotBlank()) entries.add("DATE=${tags.year}")
        if (tags.trackNumber.isNotBlank()) entries.add("TRACKNUMBER=${tags.trackNumber}")
        if (tags.discNumber.isNotBlank()) entries.add("DISCNUMBER=${tags.discNumber}")
        if (tags.genre.isNotBlank()) entries.add("GENRE=${tags.genre}")
        if (tags.comment.isNotBlank()) entries.add("COMMENT=${tags.comment}")
        if (tags.lyrics.isNotBlank()) entries.add("LYRICS=${tags.lyrics}")

        val vendor = "AutoTag Android".toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream()
        writeLeInt(out, vendor.size)
        out.write(vendor)
        writeLeInt(out, entries.size)
        for (entry in entries) {
            val b = entry.toByteArray(StandardCharsets.UTF_8)
            writeLeInt(out, b.size)
            out.write(b)
        }
        return out.toByteArray()
    }

    private fun parsePictureBlock(data: ByteArray): Pair<String, ByteArray?> {
        if (data.size < 32) return "image/jpeg" to null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        buf.int // picture type
        val mimeLen = buf.int
        if (mimeLen < 0 || buf.remaining() < mimeLen + 4) return "image/jpeg" to null
        val mimeBytes = ByteArray(mimeLen)
        buf.get(mimeBytes)
        val mime = String(mimeBytes, StandardCharsets.US_ASCII).ifBlank { "image/jpeg" }
        val descLen = buf.int
        if (descLen < 0 || buf.remaining() < descLen + 20) return mime to null
        buf.position(buf.position() + descLen + 16) // skip desc + width/height/depth/colors
        val picLen = buf.int
        if (picLen <= 0 || buf.remaining() < picLen) return mime to null
        val pic = ByteArray(picLen)
        buf.get(pic)
        return mime to pic
    }

    private fun buildPictureBlock(mimeType: String, imageBytes: ByteArray): ByteArray {
        val mimeBytes = mimeType.toByteArray(StandardCharsets.US_ASCII)
        val out = ByteArrayOutputStream(32 + mimeBytes.size + imageBytes.size)
        writeBeInt(out, 3) // Front cover
        writeBeInt(out, mimeBytes.size)
        out.write(mimeBytes)
        writeBeInt(out, 0) // description length
        writeBeInt(out, 0) // width
        writeBeInt(out, 0) // height
        writeBeInt(out, 0) // color depth
        writeBeInt(out, 0) // indexed colors
        writeBeInt(out, imageBytes.size)
        out.write(imageBytes)
        return out.toByteArray()
    }

    private fun writeLeInt(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }

    private fun writeBeInt(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 24) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
