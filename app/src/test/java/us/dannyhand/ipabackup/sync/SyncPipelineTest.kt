package us.dannyhand.ipabackup.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import us.dannyhand.ipabackup.music.SongImport
import us.dannyhand.ipabackup.plist.BinaryPlist
import us.dannyhand.ipabackup.util.AudioInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Date
import kotlin.random.Random

/**
 * Song files through everything the sync path does before the device sees them: reading tags, the
 * review's status, the track description, the operation file, and reading that file back.
 */
class SyncPipelineTest {
    private fun fixture(name: String) = javaClass.getResource("/sync/$name")!!.readBytes()

    private fun tmp(bytes: ByteArray, ext: String) = File.createTempFile("song", ".$ext").apply { writeBytes(bytes); deleteOnExit() }

    /** What the app would send for [bytes] named *.ext, or null if it wouldn't be sent; also checks the file round-trips. */
    private fun send(bytes: ByteArray, ext: String, name: String = "My Song.$ext"): Map<*, *>? {
        val info = runCatching { AudioInfo.read(tmp(bytes, ext)) }.getOrNull()
        val status = SongImport.classify(ext, info)
        if (status != SongImport.Status.READY || info == null) return null
        val track = SyncOps.trackFrom(info, name.substringBeforeLast('.'), 123456789L) ?: return null
        val file = SyncOps.operationFile(20, listOf(SyncOps.updateDbInfo(1, 2), SyncOps.insertTrack(track, Date())), Date())
        val back = BinaryPlist.parse(file) as Map<*, *>
        return ((back["operations"] as List<*>)[1] as Map<*, *>)
    }

    private fun item(op: Map<*, *>) = op["item"] as Map<*, *>

    // ------------------------------------------------------------------ real files

    @Test fun realFilesOfEachFormat() {
        for ((name, format) in listOf("tone-mp3-vbr.mp3" to 301L, "tone-mpeg2.mp3" to 302L, "tone-aac.m4a" to 502L, "tone-alac.m4a" to 601L)) {
            val op = send(fixture(name), name.substringAfterLast('.')) ?: throw AssertionError("$name wasn't accepted")
            assertEquals(name, format, (op["avformat_info"] as Map<*, *>)["audio_format"])
            assertEquals(name, "Format title", item(op)["title"])
            assertEquals(name, "Format artist", item(op)["artist"])
            assertEquals(name, 3L, item(op)["track_number"])
            assertEquals(name, 9L, item(op)["track_count"])
            assertTrue(name, ((op["avformat_info"] as Map<*, *>)["duration"] as Long) > 0)
        }
    }

    @Test fun formatsThatCantBeSentThisWay() {
        // WAV and AIFF pass the review (iOS plays them) but aren't sent: no tags to describe them yet.
        for (name in listOf("tone-wav.wav", "tone-aiff.aif", "tone-flac.flac")) assertNull(name, send(fixture(name), name.substringAfterLast('.')))
    }

    @Test fun theExtensionFollowsTheContent() {
        // An MP3 called .m4a: read as an MP3 and uploaded with .mp3.
        val info = AudioInfo.read(tmp(fixture("tone-mp3-vbr.mp3"), "m4a"))!!
        assertEquals(AudioInfo.Format.MP3, info.format)
        assertEquals("mp3", info.format.ext)
    }

    // ------------------------------------------------------------------ not songs at all

    @Test fun filesThatArentSongsAreRefused() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()) + ByteArray(4000)
        val text = "Hello, this is not a song.\n".repeat(200).toByteArray()
        val rnd = Random(1)
        val candidates = listOf("empty" to ByteArray(0), "one byte" to byteArrayOf(0xFF.toByte()), "png" to png, "text" to text,
            "zeros" to ByteArray(100_000)) + (1..200).map { "random $it" to rnd.nextBytes(rnd.nextInt(10, 200_000)) }
        var accepted = 0
        for ((what, bytes) in candidates) for (ext in listOf("mp3", "m4a")) {
            if (send(bytes, ext) != null) { accepted++; println("accepted $what as .$ext") }
        }
        assertEquals("non-audio files accepted", 0, accepted)
    }

    @Test fun truncatedAndDamagedSongsDontCrash() {
        for (name in listOf("tone-mp3-vbr.mp3", "tone-aac.m4a", "tone-alac.m4a")) {
            val good = fixture(name)
            val ext = name.substringAfterLast('.')
            for (cut in listOf(10, 50, 100, good.size / 2, good.size - 1)) send(good.copyOf(cut), ext)
            val rnd = Random(name.hashCode())
            repeat(200) {
                val bad = good.copyOf()
                repeat(rnd.nextInt(1, 20)) { bad[rnd.nextInt(bad.size)] = rnd.nextInt(256).toByte() }
                send(bad, ext) // mustn't throw
            }
        }
    }

    // ------------------------------------------------------------------ unusual tags

    /** The VBR tone's audio with its own ID3 tag replaced by [tag]. */
    private fun mp3With(tag: ByteArray): ByteArray {
        val src = fixture("tone-mp3-vbr.mp3")
        val size = ((src[6].toInt() and 0x7F) shl 21) or ((src[7].toInt() and 0x7F) shl 14) or ((src[8].toInt() and 0x7F) shl 7) or (src[9].toInt() and 0x7F)
        return tag + src.copyOfRange(10 + size, src.size)
    }

    private fun syncsafe(n: Int) = byteArrayOf(((n shr 21) and 0x7F).toByte(), ((n shr 14) and 0x7F).toByte(), ((n shr 7) and 0x7F).toByte(), (n and 0x7F).toByte())

    /** An ID3v2.[ver] tag with text frames; enc 0 Latin-1, 1 UTF-16 with BOM, 2 UTF-16BE, 3 UTF-8. */
    private fun id3(ver: Int, enc: Int, frames: List<Pair<String, String>>, extra: ByteArray = ByteArray(0), padding: Int = 0): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, value) in frames) {
            val text = when (enc) {
                1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + value.toByteArray(Charsets.UTF_16LE)
                2 -> value.toByteArray(Charsets.UTF_16BE)
                3 -> value.toByteArray(Charsets.UTF_8)
                else -> value.toByteArray(Charsets.ISO_8859_1)
            }
            val content = byteArrayOf(enc.toByte()) + text
            body.write(id.toByteArray())
            body.write(if (ver == 4) syncsafe(content.size) else ByteBuffer.allocate(4).putInt(content.size).array())
            body.write(byteArrayOf(0, 0))
            body.write(content)
        }
        body.write(extra)
        body.write(ByteArray(padding))
        val b = body.toByteArray()
        return byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), ver.toByte(), 0, 0) + syncsafe(b.size) + b
    }

    @Test fun unusualTextSurvivesIntact() {
        val title = "Café – 東京 🎵 \"quotes\" & <brackets> \\ back/slash"
        for (ver in listOf(3, 4)) for (enc in if (ver == 4) listOf(0, 1, 2, 3) else listOf(0, 1)) {
            val t = if (enc == 0) "Cafe - Tokyo \"quotes\" & <brackets>" else title
            val op = send(mp3With(id3(ver, enc, listOf("TIT2" to t, "TPE1" to "Ünïcödé Artist", "TALB" to "The Album"))), "mp3")!!
            assertEquals("v2.$ver enc $enc", t, item(op)["title"])
            if (enc != 0) assertEquals("Ünïcödé Artist", item(op)["artist"])
            assertEquals("Album", item(op)["sort_album"]) // "The" is ignored for sorting
        }
    }

    @Test fun oddNumbersAndEmptyTags() {
        val op = send(mp3With(id3(3, 0, listOf(
            "TIT2" to "   ", "TPE1" to "", "TRCK" to "abc", "TPOS" to "2/x", "TYER" to "20", "TCON" to "(17)",
        ))), "mp3", name = "From The File Name.mp3")!!
        val i = item(op)
        assertEquals("From The File Name", i["title"])  // blank title: the file name
        assertNull(i["artist"]); assertNull(i["track_number"]); assertNull(i["year"])
        assertEquals(2L, i["disc_number"]); assertNull(i["disc_count"])
        assertEquals("Rock", i["genre"])
    }

    @Test fun controlCharactersAndHugeValues() {
        val long = "x".repeat(5000)
        val op = send(mp3With(id3(4, 3, listOf(
            "TIT2" to "Line\none\ttab\u0007bell", "TPE1" to long, "TRCK" to "99999/99999", "TDRC" to "99999-01-01",
        ))), "mp3")!!
        val i = item(op)
        assertEquals("Line one tab bell", i["title"])
        assertEquals(long, i["artist"])
        assertEquals(9999L, i["track_number"]); assertEquals(9999L, i["track_count"])
        assertEquals(9999L, i["year"])
    }

    @Test fun multipleValuesUseTheFirst() {
        val op = send(mp3With(id3(4, 3, listOf("TPE1" to "First\u0000Second", "TIT2" to "Song"))), "mp3")!!
        assertEquals("First", item(op)["artist"])
    }

    @Test fun damagedTagsKeepTheSong() {
        // A frame claiming to be larger than the tag, a frame with no body, an extended header with a silly size.
        val broken = id3(3, 0, listOf("TIT2" to "Fine"), extra = "TPE1".toByteArray() + ByteBuffer.allocate(4).putInt(1 shl 30).array() + byteArrayOf(0, 0))
        assertEquals("Fine", item(send(mp3With(broken), "mp3")!!)["title"])
        val empty = id3(3, 0, emptyList(), extra = "TIT2".toByteArray() + byteArrayOf(0, 0, 0, 0, 0, 0))
        assertNotNull(send(mp3With(empty), "mp3"))
        val ext = id3(3, 0, listOf("TIT2" to "x")).also { it[5] = 0x40 } // says there's an extended header
        assertNotNull(send(mp3With(ext), "mp3"))
        // The tag says it's far longer than the file.
        val liar = id3(3, 0, listOf("TIT2" to "x")).also { syncsafe(50_000_000).copyInto(it, 6) }
        send(mp3With(liar), "mp3")
    }

    @Test fun aHugeCoverIsFine() {
        val apic = "APIC".toByteArray() + ByteBuffer.allocate(4).putInt(3_000_013).array() + byteArrayOf(0, 0) +
            byteArrayOf(0) + "image/jpeg\u0000".toByteArray() + byteArrayOf(3, 0) + ByteArray(3_000_000) { 0x55 }
        assertNotNull(send(mp3With(id3(3, 0, listOf("TIT2" to "Big cover"), extra = apic)), "mp3"))
    }

    @Test fun personalIdsDiffer() {
        assertNotEquals(SyncOps.nameId("album", "A", "B"), SyncOps.nameId("album", "AB", ""))
        assertEquals(SyncOps.nameId("artist", "Band"), SyncOps.nameId("artist", "BAND"))
    }
}
