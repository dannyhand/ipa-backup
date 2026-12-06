package us.dannyhand.ipabackup.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test fun releasesAndBetas() {
        assertTrue(Versions.isNewer("v3.11.0", "3.10.0"))
        assertTrue(Versions.isNewer("v3.11.0", "3.11.0-beta.11"))
        assertTrue(Versions.isNewer("3.11.0-beta.11", "3.11.0-beta.2")) // by number, not as text
        assertTrue(Versions.isNewer("v3.10.0", "3.9.0"))
        assertTrue(Versions.isNewer("v4.0", "3.99.99"))
        assertFalse(Versions.isNewer("v3.10.0", "3.11.0-beta.1"))
        assertFalse(Versions.isNewer("v3.11.0", "3.11.0"))
        assertEquals(0, Versions.compare("v3.11.0", "3.11"))
    }

    @Test fun unreadableTagsAreNotNewer() {
        assertNull(Versions.compare("latest", "3.11.0"))
        assertFalse(Versions.isNewer("nightly", "3.11.0"))
    }
}
