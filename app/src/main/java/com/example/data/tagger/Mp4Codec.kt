package com.example.data.tagger

import com.example.model.AudioTags
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

object Mp4Codec {

    private data class AtomSlice(
        val type: String,
        val start: Int,
        val end: Int,
        val headerSize: Int
    )

    fun isMp4(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
    }

    fun read(bytes: ByteArray): AudioTags {
        if (!isMp4(bytes)) return AudioTags()
        var tags = AudioTags(format = "M4A")
        val topAtoms = parseAtoms(bytes, 0, bytes.size)
        val moov = topAtoms.firstOrNull { it.type == "moov" } ?: return tags
        val udta = parseAtoms(bytes, moov.start + moov.headerSize, moov.end).firstOrNull { it.type == "udta" } ?: return tags
        val meta = parseAtoms(bytes, udta.start + udta.headerSize, udta.end).firstOrNull { it.type == "meta" } ?: return tags
        val metaContentStart = meta.start + meta.headerSize + 4 // meta is FullBox (4 bytes version+flags)
        if (metaContentStart >= meta.end) return tags
        val ilst = parseAtoms(bytes, metaContentStart, meta.end).firstOrNull { it.type == "ilst" } ?: return tags

        val items = parseAtoms(bytes, ilst.start + ilst.headerSize, ilst.end)
        for (item in items) {
            val dataAtom = parseAtoms(bytes, item.start + item.headerSize, item.end).firstOrNull { it.type == "data" }
                ?: continue
            val dataPayloadStart = dataAtom.start + dataAtom.headerSize + 8 // type(4) + locale(4)
            if (dataPayloadStart > dataAtom.end) continue
            val typeIndicator = readInt32(bytes, dataAtom.start + dataAtom.headerSize)
            val payload = bytes.copyOfRange(dataPayloadStart, dataAtom.end)

            when (item.type) {
                "\u00A9nam" -> tags = tags.copy(title = String(payload, StandardCharsets.UTF_8))
                "\u00A9ART" -> tags = tags.copy(artist = String(payload, StandardCharsets.UTF_8))
                "\u00A9alb" -> tags = tags.copy(album = String(payload, StandardCharsets.UTF_8))
                "aART" -> tags = tags.copy(albumArtist = String(payload, StandardCharsets.UTF_8))
                "\u00A9day" -> tags = tags.copy(year = String(payload, StandardCharsets.UTF_8).take(4))
                "\u00A9gen" -> tags = tags.copy(genre = String(payload, StandardCharsets.UTF_8))
                "\u00A9cmt" -> tags = tags.copy(comment = String(payload, StandardCharsets.UTF_8))
                "\u00A9lyr" -> tags = tags.copy(lyrics = String(payload, StandardCharsets.UTF_8))
                "trkn" -> if (payload.size >= 4) {
                    val num = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
                    val total = if (payload.size >= 6) ((payload[4].toInt() and 0xFF) shl 8) or (payload[5].toInt() and 0xFF) else 0
                    if (num > 0) {
                        tags = tags.copy(trackNumber = if (total > 0) "$num/$total" else "$num")
                    }
                }
                "disk" -> if (payload.size >= 4) {
                    val num = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
                    if (num > 0) tags = tags.copy(discNumber = "$num")
                }
                "covr" -> if (payload.isNotEmpty() && tags.coverBytes == null) {
                    val mime = if (typeIndicator == 14) "image/png" else "image/jpeg"
                    tags = tags.copy(coverBytes = payload, coverMimeType = mime)
                }
            }
        }
        return tags
    }

    fun write(originalBytes: ByteArray, tags: AudioTags): ByteArray {
        if (!isMp4(originalBytes)) return originalBytes
        val topAtoms = parseAtoms(originalBytes, 0, originalBytes.size)
        val moov = topAtoms.firstOrNull { it.type == "moov" } ?: return originalBytes
        val mdat = topAtoms.firstOrNull { it.type == "mdat" }

        val newIlst = buildIlstAtom(tags)
        val hdlr = buildMdirHdlrAtom()
        val metaBody = ByteArrayOutputStream()
        metaBody.write(byteArrayOf(0, 0, 0, 0)) // version & flags
        metaBody.write(hdlr)
        metaBody.write(newIlst)
        val newMeta = wrapAtom("meta", metaBody.toByteArray())

        val moovChildren = parseAtoms(originalBytes, moov.start + moov.headerSize, moov.end)
        val existingUdta = moovChildren.firstOrNull { it.type == "udta" }
        val newUdta = if (existingUdta != null) {
            val udtaChildren = parseAtoms(originalBytes, existingUdta.start + existingUdta.headerSize, existingUdta.end)
                .filter { it.type != "meta" }
            val udtaOut = ByteArrayOutputStream()
            for (child in udtaChildren) {
                udtaOut.write(originalBytes, child.start, child.end - child.start)
            }
            udtaOut.write(newMeta)
            wrapAtom("udta", udtaOut.toByteArray())
        } else {
            wrapAtom("udta", newMeta)
        }

        val newMoovContent = ByteArrayOutputStream()
        for (child in moovChildren) {
            if (child.type != "udta") {
                newMoovContent.write(originalBytes, child.start, child.end - child.start)
            }
        }
        newMoovContent.write(newUdta)
        val newMoovBytes = wrapAtom("moov", newMoovContent.toByteArray())

        val oldMoovSize = moov.end - moov.start
        val delta = newMoovBytes.size - oldMoovSize

        // If moov appears before mdat, shift chunk offsets (stco / co64) inside newMoovBytes
        if (mdat != null && moov.start < mdat.start && delta != 0) {
            shiftChunkOffsetsInMoov(newMoovBytes, 8, newMoovBytes.size, delta)
        }

        val out = ByteArrayOutputStream(originalBytes.size + delta)
        for (atom in topAtoms) {
            if (atom.type == "moov") {
                out.write(newMoovBytes)
            } else {
                out.write(originalBytes, atom.start, atom.end - atom.start)
            }
        }
        return out.toByteArray()
    }

    private fun shiftChunkOffsetsInMoov(bytes: ByteArray, start: Int, end: Int, delta: Int) {
        val containerTypes = setOf("moov", "trak", "mdia", "minf", "stbl")
        for (atom in parseAtoms(bytes, start, end)) {
            when (atom.type) {
                in containerTypes -> shiftChunkOffsetsInMoov(bytes, atom.start + atom.headerSize, atom.end, delta)
                "stco" -> {
                    val base = atom.start + atom.headerSize
                    if (base + 8 <= atom.end) {
                        val count = readInt32(bytes, base + 4)
                        for (i in 0 until count) {
                            val entryPos = base + 8 + i * 4
                            if (entryPos + 4 <= atom.end) {
                                val oldVal = readInt32(bytes, entryPos)
                                writeInt32(bytes, entryPos, oldVal + delta)
                            }
                        }
                    }
                }
                "co64" -> {
                    val base = atom.start + atom.headerSize
                    if (base + 8 <= atom.end) {
                        val count = readInt32(bytes, base + 4)
                        for (i in 0 until count) {
                            val entryPos = base + 8 + i * 8
                            if (entryPos + 8 <= atom.end) {
                                val buf = ByteBuffer.wrap(bytes, entryPos, 8).order(ByteOrder.BIG_ENDIAN)
                                val oldVal = buf.long
                                ByteBuffer.wrap(bytes, entryPos, 8).order(ByteOrder.BIG_ENDIAN).putLong(oldVal + delta)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildMdirHdlrAtom(): ByteArray {
        val out = ByteArrayOutputStream(33)
        out.write(ByteArray(8)) // version/flags + pre_defined
        out.write("mdir".toByteArray(StandardCharsets.US_ASCII))
        out.write("appl".toByteArray(StandardCharsets.US_ASCII))
        out.write(ByteArray(9))
        return wrapAtom("hdlr", out.toByteArray())
    }

    private fun buildIlstAtom(tags: AudioTags): ByteArray {
        val out = ByteArrayOutputStream()
        if (tags.title.isNotBlank()) out.write(buildTextItem("\u00A9nam", tags.title))
        if (tags.artist.isNotBlank()) out.write(buildTextItem("\u00A9ART", tags.artist))
        if (tags.album.isNotBlank()) out.write(buildTextItem("\u00A9alb", tags.album))
        if (tags.albumArtist.isNotBlank()) out.write(buildTextItem("aART", tags.albumArtist))
        if (tags.year.isNotBlank()) out.write(buildTextItem("\u00A9day", tags.year))
        if (tags.genre.isNotBlank()) out.write(buildTextItem("\u00A9gen", tags.genre))
        if (tags.comment.isNotBlank()) out.write(buildTextItem("\u00A9cmt", tags.comment))
        if (tags.lyrics.isNotBlank()) out.write(buildTextItem("\u00A9lyr", tags.lyrics))
        if (tags.trackNumber.isNotBlank()) {
            val parts = tags.trackNumber.split('/')
            val num = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val total = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            if (num > 0) out.write(buildTupleItem("trkn", num, total, 8))
        }
        if (tags.discNumber.isNotBlank()) {
            val parts = tags.discNumber.split('/')
            val num = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val total = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            if (num > 0) out.write(buildTupleItem("disk", num, total, 6))
        }
        val cover = tags.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            val typeCode = if (tags.coverMimeType == "image/png") 14 else 13
            out.write(buildDataItem("covr", typeCode, cover))
        }
        return wrapAtom("ilst", out.toByteArray())
    }

    private fun buildTextItem(atomType: String, value: String): ByteArray {
        return buildDataItem(atomType, 1, value.toByteArray(StandardCharsets.UTF_8))
    }

    private fun buildTupleItem(atomType: String, num: Int, total: Int, size: Int): ByteArray {
        val payload = ByteArray(size)
        payload[2] = ((num shr 8) and 0xFF).toByte()
        payload[3] = (num and 0xFF).toByte()
        if (size >= 6) {
            payload[4] = ((total shr 8) and 0xFF).toByte()
            payload[5] = (total and 0xFF).toByte()
        }
        return buildDataItem(atomType, 0, payload)
    }

    private fun buildDataItem(atomType: String, typeIndicator: Int, payload: ByteArray): ByteArray {
        val dataBody = ByteArrayOutputStream(8 + payload.size)
        dataBody.write(byteArrayOf(0, 0, 0, typeIndicator.toByte()))
        dataBody.write(ByteArray(4)) // locale
        dataBody.write(payload)
        val dataAtom = wrapAtom("data", dataBody.toByteArray())
        return wrapAtom(atomType, dataAtom)
    }

    private fun wrapAtom(type: String, body: ByteArray): ByteArray {
        val totalSize = 8 + body.size
        val out = ByteArray(totalSize)
        writeInt32(out, 0, totalSize)
        val typeBytes = type.toByteArray(StandardCharsets.ISO_8859_1)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(body, 0, out, 8, body.size)
        return out
    }

    private fun parseAtoms(bytes: ByteArray, start: Int, end: Int): List<AtomSlice> {
        val list = mutableListOf<AtomSlice>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readInt32(bytes, pos).toLong() and 0xFFFFFFFFL
            val type = String(bytes, pos + 4, 4, StandardCharsets.ISO_8859_1)
            var headerSize = 8
            val atomSize: Long = when (size32) {
                0L -> (end - pos).toLong()
                1L -> {
                    if (pos + 16 > end) break
                    headerSize = 16
                    ByteBuffer.wrap(bytes, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long
                }
                else -> size32
            }
            if (atomSize < headerSize || pos + atomSize > end) break
            val atomEnd = (pos + atomSize).toInt()
            list.add(AtomSlice(type, pos, atomEnd, headerSize))
            pos = atomEnd
        }
        return list
    }

    private fun readInt32(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun writeInt32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value shr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value shr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value shr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }
}
