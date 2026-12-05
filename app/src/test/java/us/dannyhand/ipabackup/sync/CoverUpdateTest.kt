package us.dannyhand.ipabackup.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import us.dannyhand.ipabackup.plist.BinaryPlist
import java.util.Date

class CoverUpdateTest {
    @Test fun updateCarriesOnlyTheCover() {
        val op = SyncOps.updateTrackArtwork(-8123456789012345678L, 677, 187306)
        val file = SyncOps.operationFile(21, listOf(SyncOps.updateDbInfo(5, 6), op), Date(0))
        val root = BinaryPlist.parse(file) as Map<*, *>
        assertEquals(21L, root["revision"])
        val ops = root["operations"] as List<*>
        val update = ops[1] as Map<*, *>
        assertEquals(setOf("operation", "pid", "item"), update.keys)
        assertEquals("update_track", update["operation"])
        assertEquals(-8123456789012345678L, update["pid"])
        // rustunes' recorded artwork update: cache ID 677, checksum 187323 (the JPEG's size plus 17).
        assertEquals(mapOf("artwork_cache_id" to 677L, "artwork_checksum" to 187323L), update["item"])
    }

    @Test(expected = IllegalArgumentException::class) fun refusesAReservedCoverId() {
        SyncOps.updateTrackArtwork(1, 50, 1000)
    }
}
