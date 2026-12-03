package us.dannyhand.ipabackup.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import us.dannyhand.ipabackup.plist.BinaryPlist
import us.dannyhand.ipabackup.plist.BinaryPlistWriter
import us.dannyhand.ipabackup.service.ByteConnection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Date

class AtcTest {
    /** A device that has already said everything it will say; records what the host sends. */
    private class Script(incoming: ByteArray) : ByteConnection {
        private val input = DataInputStream(ByteArrayInputStream(incoming))
        val sent = ByteArrayOutputStream()
        override fun write(data: ByteArray) { sent.write(data) }
        override fun readFully(n: Int, timeoutMs: Long) = ByteArray(n).also { input.readFully(it) }
        override fun close() {}
        fun commands(): List<Map<*, *>> {
            val b = sent.toByteArray()
            val out = ArrayList<Map<*, *>>()
            var at = 0
            while (at < b.size) {
                val len = ByteBuffer.wrap(b, at, 4).order(ByteOrder.LITTLE_ENDIAN).int
                out += BinaryPlist.parse(b.copyOfRange(at + 4, at + 4 + len)) as Map<*, *>
                at += 4 + len
            }
            return out
        }
    }

    private fun frame(command: String, params: Map<String, Any>? = null): ByteArray {
        val msg = linkedMapOf<String, Any>("Command" to command, "Session" to 2L)
        if (params != null) msg["Params"] = params
        val body = BinaryPlistWriter.write(msg)
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size).array() + body
    }

    @Test fun runsASession() {
        val allowed = mapOf("ManualSync" to true, "DataProtected" to false, "DisabledAssetTypes" to listOf("Photo"))
        val device = frame("Pong") +
            frame("Capabilities", mapOf("GrappaSupportInfo" to mapOf("version" to 1L))) +
            frame("SyncAllowed", allowed) +
            frame("SyncAllowed", allowed) +
            frame("ReadyForSync", mapOf("DataclassAnchors" to mapOf("Media" to 19L), "DeviceInfo" to mapOf("Grappa" to ByteArray(83) { 1 }))) +
            frame("Progress", mapOf("OverallProgress" to 0.5)) +
            frame("Ping") +
            frame("AssetManifest", mapOf("AssetManifest" to mapOf("Media" to listOf(
                mapOf("AssetID" to "-5", "AssetType" to "Music", "Variant" to mapOf("AssetParts" to 3L)))))) +
            frame("SyncFinished")
        val s = Script(device)
        val atc = Atc(s)
        assertEquals(listOf("Photo"), atc.handshake())
        val ready = atc.requestSync("0123456789ABCDEF", "test", "19")
        assertEquals("19", ready.anchor) // an old device's number anchor reads as its decimal string
        assertEquals(83, ready.grappa.size)
        atc.finishedMetadata("20")
        assertEquals(Atc.Event.Progress(0.5), atc.nextEvent())
        assertEquals(Atc.Event.Manifest(listOf(Atc.Asset("-5", "Music", 3))), atc.nextEvent())
        atc.fileComplete("-5", "iTunes_Control/Music/F01/ABCD.mp3")
        assertEquals(Atc.Event.Finished, atc.nextEvent())

        val sent = s.commands()
        assertEquals(listOf("Ping", "RequestingSync", "FinishedSyncingMetadata", "Pong", "FileComplete"), sent.map { it["Command"] })
        assertEquals(1L, sent[0]["Session"]); assertEquals(2L, sent[1]["Session"])
        val info = (sent[1]["Params"] as Map<*, *>)["HostInfo"] as Map<*, *>
        assertEquals("0123456789ABCDEF", info["LibraryID"])
        assertEquals(84, (info["Grappa"] as ByteArray).size)
        val fin = sent[2]["Params"] as Map<*, *>
        assertEquals(1L, (fin["SyncTypes"] as Map<*, *>)["Media"])
        assertEquals("20", (fin["DataclassAnchors"] as Map<*, *>)["Media"])
    }

    @Test fun refusesADeviceITunesManages() {
        val device = frame("Capabilities", mapOf("GrappaSupportInfo" to mapOf<String, Any>())) +
            frame("SyncAllowed", mapOf("ManualSync" to false))
        val s = Script(device)
        val e = runCatching { Atc(s).handshake() }.exceptionOrNull()!!
        assertTrue(e.message!!.contains("Manually manage music"))
        assertEquals(listOf("Ping"), s.commands().map { it["Command"] })
    }

    @Test fun buildsAnOperationFile() {
        val t = SyncOps.Track(-42, "The Song", "Band", "Record", null, null, "Rock", 3, 10, 1, 1, 2001,
            200_000, 301, "MPEG audio file", 320, 44_100)
        val bytes = SyncOps.operationFile(20, listOf(SyncOps.updateDbInfo(7, 8), SyncOps.insertTrack(t, Date(0))), Date(0))
        val root = BinaryPlist.parse(bytes) as Map<*, *>
        assertEquals(20L, root["revision"])
        val ops = root["operations"] as List<*>
        val ins = ops[1] as Map<*, *>
        assertEquals("insert_track", ins["operation"]); assertEquals(-42L, ins["pid"])
        val item = ins["item"] as Map<*, *>
        assertEquals("Song", item["sort_name"]); assertEquals(true, item["is_song"])
        assertEquals(SyncOps.nameId("album", "Band", "Record"), item["album_pid"])
        assertEquals(200_000L * 44_100 / 1000, (ins["avformat_info"] as Map<*, *>)["duration"])
        assertEquals("Sync_00000014.plist", SyncOps.fileName(20))
    }

    @Test fun readsTheLibraryIdentity() {
        val prefs = ByteArray(0x30)
        "frpd".toByteArray().copyInto(prefs)
        ByteBuffer.wrap(prefs).order(ByteOrder.LITTLE_ENDIAN).putLong(0x0C, 0x1111_2222_3333_4444L).putLong(0x14, 0x0000_0000_FFFF_0000L)
        assertEquals("11112222CCCC4444", SyncOps.libraryId(prefs))
        assertEquals(null, SyncOps.libraryId(ByteArray(0x30)))
    }
}

class CoverOpTest {
    @Test fun registersACover() {
        val t = SyncOps.Track(5, "Song", null, null, null, null, null, 0, 0, 0, 0, 0, 1000, 301, "MPEG audio file", 128, 44_100)
        val plain = SyncOps.insertTrack(t, Date(0))["item"] as Map<*, *>
        assertEquals(0L, plain["artwork_checksum"]); assertEquals(null, plain["artwork_cache_id"])
        val withArt = with(SyncOps) { t.withArtwork(12098, 54_000) }
        val item = SyncOps.insertTrack(withArt, Date(0))["item"] as Map<*, *>
        assertEquals(54_017L, item["artwork_checksum"]); assertEquals(12098L, item["artwork_cache_id"])
    }
}
