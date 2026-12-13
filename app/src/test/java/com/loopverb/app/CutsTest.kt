package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CutsTest {
    @Test fun roundTripsAndSorts() {
        val cuts = parseCuts("23000-43000;0-5000")
        assertEquals(listOf(0L..5000L, 23000L..43000L), cuts)
        assertEquals("0-5000;23000-43000", formatCuts(cuts))
    }

    @Test fun ignoresJunk() = assertEquals(listOf(1L..2L), parseCuts(";abc;5-3;1-2;-4-9;7"))

    @Test fun findsCutAndNext() {
        val cuts = parseCuts("0-23000;30000-43000")
        assertEquals(0L..23000L, cutAt(0, cuts))
        assertNull(cutAt(23000, cuts)) // resumes exactly at the end
        assertEquals(30000L, nextCutStart(25000, cuts))
        assertNull(nextCutStart(31000, cuts))
    }

    @Test fun parsesTimes() {
        assertEquals(23_000L, parseTime("23"))
        assertEquals(23_500L, parseTime(" 23.5 "))
        assertEquals(65_000L, parseTime("1:05"))
        assertEquals(3_723_000L, parseTime("1:02:03"))
        assertNull(parseTime("")); assertNull(parseTime("abc")); assertNull(parseTime("-3")); assertNull(parseTime("1::2"))
    }

    @Test fun formatsTimes() {
        assertEquals("0:00", formatTime(0)); assertEquals("1:05", formatTime(65_400)); assertEquals("1:02:03", formatTime(3_723_000))
    }
}
