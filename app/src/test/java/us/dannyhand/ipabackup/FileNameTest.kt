package us.dannyhand.ipabackup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class FileNameTest {
    @Test fun acceptsWhatHfsAllows() {
        for (ok in listOf("song.mp3", "a:b?c*.txt", "Café 🎵", ".hidden", "x".repeat(255))) assertEquals(ok, null, fileNameProblem(ok))
    }

    @Test fun rejectsBadNames() {
        for (bad in listOf("", "   ", ".", "..", "a/b", "tab\there", "line\nbreak", "nul\u0000", "x".repeat(256))) assertNotNull(bad, fileNameProblem(bad))
    }
}

class OrphanKeyTest {
    @Test fun libraryPathsMatchFilePaths() {
        val file = mediaFileKey("/iTunes_Control/Music/F26/JXWR.mp3")
        for ((base, loc) in listOf("iTunes_Control/Music/F26" to "JXWR.mp3", "/iTunes_Control/Music/F26/" to "jxwr.MP3",
                "/var/mobile/Media/iTunes_Control/Music/F26" to "JXWR.mp3", "/private/var/mobile/Media/iTunes_Control/Music/F26" to "JXWR.mp3"))
            assertEquals("$base + $loc", file, libraryFileKey(base, loc))
        assertNotNull(file.takeIf { it != libraryFileKey("iTunes_Control/Music/F27", "JXWR.mp3") })
    }
}
