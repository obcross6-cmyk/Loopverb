package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetsTest {
    private val song = Song(
        id = 7, title = "T", artist = "A", sourceUrl = "u", filePath = "f", coverPath = "c",
        speed = 0.8f, pitchSemis = -2f, boostDb = 6f, bassDb = 20f, reverbWet = 0.4f, roomSize = 0.9f,
        muffle = 0.3f, pan8d = 1f, fadeMs = 1200, cuts = "0-23000",
    )

    @Test fun roundTripKeepsEveryEffect() {
        val preset = song.toPreset("Night", "Chill", forSongId = null)
        val blank = song.copy(speed = 1f, pitchSemis = 0f, boostDb = 0f, bassDb = 0f, reverbWet = 0f, roomSize = 0.5f, muffle = 0f, pan8d = 0f, fadeMs = 400)
        assertEquals(song, preset.applyTo(blank))
    }

    @Test fun applyLeavesCutsAndInfoAlone() {
        val other = Song(id = 9, title = "Other", sourceUrl = "x", filePath = "y", cuts = "5000-9000")
        val applied = song.toPreset("Night", "", null).applyTo(other)
        assertEquals("5000-9000", applied.cuts)
        assertEquals("Other", applied.title)
        assertEquals(9, applied.id)
        assertEquals(0.8f, applied.speed)
        assertEquals(1200, applied.fadeMs)
    }

    @Test fun scope() {
        assertNull(song.toPreset("All", "", null).songId)
        assertEquals(7L, song.toPreset("Mine", "", 7L).songId)
    }

    @Test fun matches() {
        val p = song.toPreset("Night", "", null)
        assertTrue(song.matches(p))
        assertFalse(song.copy(speed = 1f).matches(p))
        assertTrue(song.copy(cuts = "").matches(p)) // cuts don't count
    }

    @Test fun summary() {
        assertEquals("0.80× · pitch -2 · boost +6 dB · bass +20 dB · reverb 40% · muffle 30% · 8D 100%", song.toPreset("x", "", null).summary())
        assertEquals("No changes", EffectPreset(name = "n").summary())
    }
}
