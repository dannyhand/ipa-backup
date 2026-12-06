package us.dannyhand.ipabackup.music

import org.junit.Assert.assertEquals
import org.junit.Test
import us.dannyhand.ipabackup.music.AppLists.App
import us.dannyhand.ipabackup.music.AppLists.Field
import us.dannyhand.ipabackup.music.AppLists.Options

class AppListsTest {
    private val apps = listOf(
        App("Bookworm", "PopCap Games, Inc.", "1.1.2", "com.popcap.Bookworm"),
        App("awesome Solitaire", "Wolter Group", "1.0", "com.woltergroup.solitaire"),
        App("MobileTerminal", null, "520-2", "com.googlecode.mobileterminal"),
    )

    @Test fun anyColumnsInAnyOrder() {
        val r = AppLists.build(apps, Options(listOf(Field.PUBLISHER, Field.TITLE, Field.VERSION, Field.PACKAGE)))
        assertEquals(listOf(
            "PopCap Games, Inc. - Bookworm - 1.1.2 - com.popcap.Bookworm",
            "Unknown Publisher - MobileTerminal - 520-2 - com.googlecode.mobileterminal",
            "Wolter Group - awesome Solitaire - 1.0 - com.woltergroup.solitaire",
        ), r.text().trim().lines())
        val csv = r.csv().removePrefix("﻿").split("\r\n")
        assertEquals("Publisher,Title,Version,Package Name", csv[0])
        assertEquals("\"PopCap Games, Inc.\",Bookworm,1.1.2,com.popcap.Bookworm", csv[1])
    }

    @Test fun titleSortIgnoresCase() {
        val r = AppLists.build(apps, Options(listOf(Field.TITLE, Field.VERSION)))
        assertEquals(listOf("awesome Solitaire - 1.0", "Bookworm - 1.1.2", "MobileTerminal - 520-2"), r.text().trim().lines())
    }
}
