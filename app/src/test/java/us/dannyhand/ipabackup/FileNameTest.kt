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
