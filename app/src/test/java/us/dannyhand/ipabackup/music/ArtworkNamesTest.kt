package us.dannyhand.ipabackup.music

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkNamesTest {
    // From Danny's iPod: artwork_info cache_id → the files in iTunes_Control/iTunes/Artwork.
    @Test fun matchesTheDevice() {
        assertEquals(ArtworkNames.Location(0x1a, "9deee693a8e5187c"), ArtworkNames.of("10164"))
        // Bytes under 0x10 are written without their leading zero: 15 and 13 characters.
        assertEquals(ArtworkNames.Location(0x1a, "f1a58a962d13e9a"), ArtworkNames.of("11777"))
        assertEquals(ArtworkNames.Location(0x1a, "61f89757e3de7"), ArtworkNames.of("9018"))
    }

    @Test fun ownerOfTimeBasedIds() {
        assertEquals("-1058644199443743911", ArtworkNames.owner("-1058644199443743911-1110225"))
        assertEquals("-1058644199443743911", ArtworkNames.owner("-1058644199443743911"))
        assertEquals("332", ArtworkNames.owner("332"))
    }
}
