package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test fun parsesStampsFractionsAndMetadata() {
        val lines = parseLrc("[ar:Rick]\n[00:12.34]Never gonna\n[00:15.5]give you up\n[01:02.345]up\n\n[00:00]")
        assertEquals(listOf(0L, 12_340L, 15_500L, 62_345L), lines.map { it.timeMs })
        assertEquals("Never gonna", lines[1].text)
        assertEquals("", lines[0].text) // instrumental gap line kept
    }

    @Test fun repeatedStampsAndOffset() {
        val lines = parseLrc("[offset:+500]\n[00:10.00][00:30.00]Chorus")
        assertEquals(listOf(9_500L, 29_500L), lines.map { it.timeMs })
        assertTrue(lines.all { it.text == "Chorus" })
    }

    @Test fun emptyInput() { assertTrue(parseLrc(null).isEmpty()); assertTrue(parseLrc("plain words").isEmpty()) }

    @Test fun currentLineFollowsPosition() {
        val lines = listOf(LrcLine(1000, "a"), LrcLine(5000, "b"), LrcLine(9000, "c"))
        assertEquals(-1, currentLine(lines, 500))
        assertEquals(0, currentLine(lines, 1000))
        assertEquals(1, currentLine(lines, 8999))
        assertEquals(2, currentLine(lines, 60_000))
    }

    @Test fun cleansVideoTitles() {
        assertEquals("Never Gonna Give You Up", cleanTitle("Never Gonna Give You Up (Official Video) (4K Remaster)"))
        assertEquals("Miss The Rage", cleanTitle("Miss The Rage ft. Playboi Carti (Official Visualizer)"))
        assertEquals("Alone", cleanTitle("Alone [Official Music Video] | Monstercat"))
        assertEquals("Cake By The Ocean", cleanTitle("Cake By The Ocean (Lyrics)"))
        assertEquals("KatyPerry", cleanArtist("KatyPerryVEVO"))
        assertEquals("PSY", cleanArtist("PSY - Topic"))
    }

    @Test fun guessesArtistAndTrackFromDashTitles() {
        val q = lyricQueries("Mario Judah - I Miss the Rage", "732zachary")
        assertEquals("I Miss the Rage" to "Mario Judah", q.first())
        assertEquals("Mario Judah - I Miss the Rage" to "732zachary", q[1])
        assertEquals(listOf("Alone" to "Marshmello"), lyricQueries("Alone (Official Music Video)", "Marshmello"))
    }

    private fun hit(d: Double, synced: Boolean = true, plain: Boolean = true) =
        LyricsHit("t", "a", d, false, if (plain) "words" else null, if (synced) "[00:01.00]words" else null)

    @Test fun picksClosestLengthPreferringSynced() {
        val best = pickBest(listOf(hit(200.0), hit(181.0, synced = false), hit(180.5)), 180.0)
        assertEquals(180.5, best!!.durationSec, 0.0)
        assertEquals(181.0, pickBest(listOf(hit(181.0, synced = false), hit(250.0)), 180.0)!!.durationSec, 0.0)
    }

    @Test fun rejectsWrongLengthsAndEmptyRecords() {
        assertNull(pickBest(listOf(hit(200.0)), 180.0))
        assertNull(pickBest(listOf(hit(180.0, synced = false, plain = false)), 180.0))
    }

    @Test fun editTagsAreStripped() {
        assertEquals("When I Am Champion", stripEditTags("When I Am Champion - Bass Boosted + Slowed"))
        assertEquals("Sweater Weather", stripEditTags("Sweater Weather (slowed + reverb)"))
        assertEquals("Song", stripEditTags("Song | sped up"))
        assertEquals("Bass Line", stripEditTags("Bass Line")) // a normal word, not an edit tag
        assertTrue(isEdit("x - Bass Boosted + Slowed"))
        assertEquals("When I Am Champion" to "MC Innes", lyricQueries("When I Am Champion - Bass Boosted + Slowed", "MC Innes")[0])
    }

    @Test fun editPickAcceptsStretchedLength() {
        val orig = LyricsHit("t", "a", 300.0, false, "w", "[00:10.00]w")
        assertEquals(orig, pickForEdit(listOf(orig), 380.0))      // slowed to ~0.79×
        val far = pickForEdit(listOf(orig), 900.0)               // 3× longer: timing not plausible
        assertNull(far!!.synced)                                  // …so only the plain words are kept
        assertEquals("w", far.plain)
    }

    @Test fun stretchAndShiftRewriteTimes() {
        assertEquals("[00:12.50]a\n[01:15.00]b", stretchLrc("[00:10.00]a\n[01:00.00]b", 1.25))
        assertEquals("[00:09.50]a", shiftLrc("[00:10.00]a", -500))
        assertEquals("[00:00.00]a", shiftLrc("[00:00.20]a", -500))
        assertEquals(listOf(9_500L), parseLrc(shiftLrc("[00:10.00]a", -500)).map { it.timeMs })
    }
}
