package us.dannyhand.ipabackup.jailbreak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import us.dannyhand.ipabackup.versionOk
import java.io.File

class DebInfoTest {
    @Test fun readsTheBundledAppSyncPackage() {
        val deb = File("src/main/assets/appsync/ai.akemi.appsyncunified_116.0_iphoneos-arm.deb").readBytes()
        val c = DebInfo.read(deb)!!
        assertEquals("ai.akemi.appsyncunified", c["Package"])
        assertEquals("116.0", c["Version"])
        assertEquals("iphoneos-arm", c["Architecture"])
        assertTrue("mobilesubstrate" in DebInfo.ids(c["Depends"]))
        assertTrue("us.hackulo.appsync50" in DebInfo.ids(c["Conflicts"]))
    }

    @Test fun readsTheBundledMobileTerminalPackage() {
        val c = DebInfo.read(File("src/main/assets/mobileterminal/MobileTerminal_520-2_iphoneos-arm.deb").readBytes())!!
        assertEquals("mobileterminal-applesdk", c["Package"])
        assertEquals("520-2", c["Version"])
        assertEquals(listOf("firmware", "dpkg"), DebInfo.ids(c["Pre-Depends"]))
        assertEquals(listOf("bash", "coreutils", "ncurses", "system-cmds"), DebInfo.ids(c["Depends"]))
    }

    @Test fun rejectsOtherFiles() {
        assertNull(DebInfo.read("not a deb".toByteArray()))
    }

    @Test fun comparesFirmwareVersions() {
        assertTrue(versionOk("6.1.6", ">=", "5.0"))
        assertTrue(versionOk("6.1.6", "<=", "18.2"))
        assertTrue(!versionOk("4.3", ">=", "5.0"))
        assertTrue(!versionOk("18.3", "<=", "18.2"))
    }
}
