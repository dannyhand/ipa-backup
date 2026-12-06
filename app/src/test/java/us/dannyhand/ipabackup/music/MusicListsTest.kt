package us.dannyhand.ipabackup.music

import org.junit.Assert.assertEquals
import org.junit.Test
import us.dannyhand.ipabackup.music.MusicLists.Art
import us.dannyhand.ipabackup.music.MusicLists.Field
import us.dannyhand.ipabackup.music.MusicLists.Options

class MusicListsTest {
    private var pid = 0L
    private fun t(title: String, artist: String, album: String, track: Int, year: Int = 0, albumArtist: String? = null, disc: Int = 1) =
        MusicLibrary.Track(++pid, title, artist, album, "/iTunes_Control/Music/F00/$pid.mp3", 1000, track,
            albumArtist = albumArtist, year = year, discNumber = disc)

    private val lib = listOf(
        t("Tonight", "Halifax", "The Inevitability of a Strange World", 2, 2006),
        t("No Saturation", "Halifax", "The Inevitability of a Strange World", 1, 2006),
        t("Posters", "Jack Johnson", "Brushfire Fairytales", 3, 2001),
        t("Inaudible Melodies", "Jack Johnson", "Brushfire Fairytales", 1, 2001),
        t("Middle Man", "Jack Johnson", "Brushfire Fairytales", 2, 2002),
        t("Feat Song", "Jack Johnson feat. Someone", "Brushfire Fairytales", 4, 2001, albumArtist = "Jack Johnson"),
    )

    @Test fun artistAlbumMissingArtWithYear() {
        val covered = setOf(1L, 2L, 3L) // Halifax has art, Jack Johnson's album partly
        val r = MusicLists.build(lib, covered, Options(listOf(Field.ARTIST, Field.ALBUM), year = true, art = Art.WITHOUT))
        // The album appears once, as the album artist, with its latest year.
        assertEquals("Jack Johnson - Brushfire Fairytales (2002)\n", r.text())
        assertEquals("﻿Artist,Album,Year\r\nJack Johnson,Brushfire Fairytales,2002\r\n", r.csv())
    }

    @Test fun songsInTrackOrderVersusAlphabetical() {
        val o = Options(listOf(Field.ARTIST, Field.SONG), trackOrder = true)
        assertEquals(listOf("Halifax - No Saturation", "Halifax - Tonight", "Jack Johnson - Inaudible Melodies",
            "Jack Johnson - Middle Man", "Jack Johnson - Posters", "Jack Johnson - Feat Song"),
            MusicLists.build(lib, emptySet(), o).text().trim().lines())
        val a = MusicLists.build(lib, emptySet(), o.copy(trackOrder = false)).text().trim().lines()
        assertEquals("Jack Johnson - Feat Song", a[2])
    }

    @Test fun songArtistAlbumAndTheSongArtistWhenAsked() {
        val r = MusicLists.build(lib, emptySet(), Options(listOf(Field.SONG, Field.ARTIST, Field.ALBUM), albumArtist = false))
        assertEquals("Feat Song - Jack Johnson feat. Someone - Brushfire Fairytales", r.text().lines().first())
    }

    @Test fun csvQuotesWhatNeedsIt() {
        assertEquals("plain", MusicLists.csvCell("plain"))
        assertEquals("\"Bright Lights, Big City\"", MusicLists.csvCell("Bright Lights, Big City"))
        assertEquals("\"Say \"\"Hi\"\"\"", MusicLists.csvCell("Say \"Hi\""))
    }

    @Test fun oddTagsStayOnOneLine() {
        val odd = listOf(
            t("Line\r\nBreak\tand  tab\u0000", "  Björk  ", "Homogenic", 1),
            t("=SUM(A1)", "Sigur Rós", "( )", 1),
            t("\u0001", "Emoji 🎵 Artist", "ザ・アルバム", 1),
        )
        val r = MusicLists.build(odd, emptySet(), Options(listOf(Field.ARTIST, Field.ALBUM, Field.SONG)))
        assertEquals(listOf("Björk - Homogenic - Line Break and tab", "Emoji 🎵 Artist - ザ・アルバム - (no title)",
            "Sigur Rós - ( ) - =SUM(A1)"), r.text().trim().lines())
        val csv = r.csv().removePrefix("\uFEFF").split("\r\n")
        assertEquals("Sigur Rós,( ),'=SUM(A1)", csv[3])
        assertEquals(5, csv.size) // header, three rows, and the empty string after the last line break
    }

    @Test fun missingTagsAreStillListed() {
        val bare = listOf(
            t("No Tags", "", "", 1),                       // blank artist and album
            t("Has Year", "Band", "Album A", 1, 1999),
            t("No Year", "Band", "Album B", 1),
        )
        val covered = setOf(pid - 1) // only "Has Year" has art
        val all = MusicLists.build(bare, covered, Options(listOf(Field.ARTIST, Field.ALBUM, Field.SONG), year = true))
        assertEquals(listOf("Band - Album A (1999) - Has Year", "Band - Album B - No Year", "Unknown Artist - Unknown Album - No Tags"),
            all.text().trim().lines())
        assertEquals("Band,Album B,,No Year", all.csv().split("\r\n")[2])
        // The art filter still applies to them.
        val missing = MusicLists.build(bare, covered, Options(listOf(Field.ARTIST, Field.ALBUM), year = true, art = Art.WITHOUT))
        assertEquals(listOf("Band - Album B", "Unknown Artist - Unknown Album"), missing.text().trim().lines())
    }

    @Test(expected = IllegalArgumentException::class) fun noRepeatedColumns() {
        Options(listOf(Field.ARTIST, Field.ARTIST))
    }
}
