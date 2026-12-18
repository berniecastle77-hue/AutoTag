package com.example

import com.example.data.tagger.FilenameParser
import com.example.data.tagger.FlacCodec
import com.example.data.tagger.Id3v2Codec
import com.example.data.tagger.Mp4Codec
import com.example.model.AudioTags
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class AudioCodecsTest {

    @Test
    fun id3v2RoundTripPreservesMetadataCoverLyricsAndAudioFrames() {
        val fakeAudioFrames = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00, 0x11, 0x22, 0x33, 0x44)
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x01, 0x02)
        val inputTags = AudioTags(
            title = "Canción de Prueba",
            artist = "Los Bunkers",
            album = "Vida de Perros",
            albumArtist = "Los Bunkers",
            year = "2005",
            trackNumber = "3/11",
            discNumber = "1/1",
            genre = "Rock Alternativo",
            comment = "Editado con AutoTag",
            lyrics = "[00:10.00] Primera línea\n[00:15.50] Segunda línea",
            coverBytes = fakeCover,
            coverMimeType = "image/jpeg"
        )

        val taggedMp3 = Id3v2Codec.write(fakeAudioFrames, inputTags)
        assertTrue(Id3v2Codec.isMp3OrId3(taggedMp3))

        val readBack = Id3v2Codec.read(taggedMp3)
        assertEquals(inputTags.title, readBack.title)
        assertEquals(inputTags.artist, readBack.artist)
        assertEquals(inputTags.album, readBack.album)
        assertEquals(inputTags.albumArtist, readBack.albumArtist)
        assertEquals(inputTags.year, readBack.year)
        assertEquals(inputTags.trackNumber, readBack.trackNumber)
        assertEquals(inputTags.discNumber, readBack.discNumber)
        assertEquals(inputTags.genre, readBack.genre)
        assertEquals(inputTags.comment, readBack.comment)
        assertEquals(inputTags.lyrics, readBack.lyrics)
        assertArrayEquals(fakeCover, readBack.coverBytes)

        // Ensure original MP3 audio frames remain intact at the end
        val tail = taggedMp3.copyOfRange(taggedMp3.size - fakeAudioFrames.size, taggedMp3.size)
        assertArrayEquals(fakeAudioFrames, tail)
    }

    @Test
    fun flacRoundTripPreservesStreamInfoCommentsPictureAndAudio() {
        val streamInfo = ByteArray(34) { (it + 1).toByte() }
        val audioData = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        val initialFlac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(StandardCharsets.US_ASCII))
            write(0x80) // last block, type 0 = STREAMINFO
            write(0); write(0); write(34)
            write(streamInfo)
            write(audioData)
        }.toByteArray()

        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val inputTags = AudioTags(
            title = "Instant Crush",
            artist = "Daft Punk",
            album = "Random Access Memories",
            year = "2013",
            trackNumber = "5",
            genre = "Electronic",
            lyrics = "I didn't want to be the one to forget",
            coverBytes = fakePng,
            coverMimeType = "image/png"
        )

        val taggedFlac = FlacCodec.write(initialFlac, inputTags)
        assertTrue(FlacCodec.isFlac(taggedFlac))

        val readBack = FlacCodec.read(taggedFlac)
        assertEquals("Instant Crush", readBack.title)
        assertEquals("Daft Punk", readBack.artist)
        assertEquals("Random Access Memories", readBack.album)
        assertEquals("2013", readBack.year)
        assertEquals("5", readBack.trackNumber)
        assertEquals("Electronic", readBack.genre)
        assertEquals("I didn't want to be the one to forget", readBack.lyrics)
        assertArrayEquals(fakePng, readBack.coverBytes)

        val tail = taggedFlac.copyOfRange(taggedFlac.size - audioData.size, taggedFlac.size)
        assertArrayEquals(audioData, tail)
    }

    @Test
    fun mp4RoundTripUpdatesMetadataAndShiftsStcoOffsets() {
        fun atom(type: String, body: ByteArray): ByteArray {
            val out = ByteArray(8 + body.size)
            ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(out.size)
            System.arraycopy(type.toByteArray(StandardCharsets.ISO_8859_1), 0, out, 4, 4)
            System.arraycopy(body, 0, out, 8, body.size)
            return out
        }

        val ftyp = atom("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + ByteArray(8))
        val stcoBody = ByteArray(12).apply {
            ByteBuffer.wrap(this, 4, 4).order(ByteOrder.BIG_ENDIAN).putInt(1)
            ByteBuffer.wrap(this, 8, 4).order(ByteOrder.BIG_ENDIAN).putInt(100)
        }
        val stco = atom("stco", stcoBody)
        val stbl = atom("stbl", stco)
        val minf = atom("minf", stbl)
        val mdia = atom("mdia", minf)
        val trak = atom("trak", mdia)
        val moov = atom("moov", trak)
        val mdat = atom("mdat", byteArrayOf(1, 2, 3, 4))
        val initialMp4 = ftyp + moov + mdat

        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x10, 0x20)
        val inputTags = AudioTags(
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            year = "2011",
            trackNumber = "2/22",
            genre = "Synthpop",
            lyrics = "Waiting in a car",
            coverBytes = fakeCover,
            coverMimeType = "image/jpeg"
        )

        val taggedMp4 = Mp4Codec.write(initialMp4, inputTags)
        assertTrue(Mp4Codec.isMp4(taggedMp4))

        val readBack = Mp4Codec.read(taggedMp4)
        assertEquals("Midnight City", readBack.title)
        assertEquals("M83", readBack.artist)
        assertEquals("Hurry Up, We're Dreaming", readBack.album)
        assertEquals("2011", readBack.year)
        assertEquals("2/22", readBack.trackNumber)
        assertEquals("Synthpop", readBack.genre)
        assertEquals("Waiting in a car", readBack.lyrics)
        assertArrayEquals(fakeCover, readBack.coverBytes)

        // Verify stco chunk offset shifted by exact delta in moov size
        val delta = taggedMp4.size - initialMp4.size
        assertTrue(delta > 0)
        // Find stco in taggedMp4
        val idx = String(taggedMp4, StandardCharsets.ISO_8859_1).indexOf("stco")
        assertTrue(idx > 0)
        val shiftedOffset = ByteBuffer.wrap(taggedMp4, idx + 12, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(100 + delta, shiftedOffset)
    }

    @Test
    fun filenameParserCleansMessyNamesAndBuildsOrganizedNames() {
        val parsed = FilenameParser.parseFromFilename("04. Soda Stereo - De Música Ligera (Official Video) [320kbps].mp3")
        assertEquals("Soda Stereo", parsed.artist)
        assertEquals("De Música Ligera", parsed.title)

        val clean = FilenameParser.buildCleanFilename(
            title = "De Música Ligera",
            artist = "Soda Stereo",
            trackNumber = "4/10",
            originalFileName = "track04.mp3"
        )
        assertEquals("04 - Soda Stereo - De Música Ligera.mp3", clean)
    }

    @Test
    fun lrcParserParsesSyncedTimestampsAndFindsActiveLine() {
        val raw = """
            [ti:Test Song]
            [00:05.00] First line
            [00:12.50][00:45.250] Chorus line
            [00:20.1] Third line
        """.trimIndent()

        val lines = com.example.data.player.LrcParser.parse(raw)
        assertEquals(4, lines.size)
        assertEquals(5_000L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(12_500L, lines[1].timeMs)
        assertEquals("Chorus line", lines[1].text)
        assertEquals(20_100L, lines[2].timeMs)
        assertEquals("Third line", lines[2].text)
        assertEquals(45_250L, lines[3].timeMs)

        assertEquals(-1, com.example.data.player.LrcParser.findActiveLineIndex(lines, 1_000L))
        assertEquals(0, com.example.data.player.LrcParser.findActiveLineIndex(lines, 7_000L))
        assertEquals(1, com.example.data.player.LrcParser.findActiveLineIndex(lines, 15_000L))
        assertEquals(3, com.example.data.player.LrcParser.findActiveLineIndex(lines, 50_000L))
    }

    @Test
    fun lrcParserSupportsManualSyncFormattingAndShifting() {
        val plain = "Primera línea\nSegunda línea"
        val editable = com.example.data.player.LrcParser.extractEditableLines(plain)
        assertEquals(2, editable.size)
        assertEquals(-1L, editable[0].timeMs)

        val stamped = listOf(
            editable[0].copy(timeMs = 4_250L),
            editable[1].copy(timeMs = 12_800L)
        )
        assertEquals("[00:04.25]", com.example.data.player.LrcParser.formatTimestamp(4_250L))
        assertEquals("[00:04.25] Primera línea\n[00:12.80] Segunda línea", com.example.data.player.LrcParser.toLrcString(stamped))

        val shifted = com.example.data.player.LrcParser.shiftTimestamps(stamped, -500L)
        assertEquals(3_750L, shifted[0].timeMs)
        assertEquals(12_300L, shifted[1].timeMs)
    }
}
