package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExporterTest {
    private val plain = Song(title = "T", sourceUrl = "u", filePath = "f")

    @Test fun neutralSongOnlyResamples() = assertEquals("aresample=44100", effectsFilter(plain))

    @Test fun slowedLowersPitchWithoutAtempo() {
        val f = effectsFilter(plain.copy(speed = 0.75f)) // exact in binary, unlike 0.8
        assertTrue(f, f.contains("asetrate=33075.000"))
        assertFalse(f, f.contains("atempo"))
    }

    @Test fun pitchOnlyKeepsTempo() {
        val f = effectsFilter(plain.copy(pitchSemis = 12f)) // one octave up, same speed
        assertTrue(f, f.contains("asetrate=88200.000"))
        assertTrue(f, f.contains("atempo=0.500"))
    }

    @Test fun cutsBecomeSelect() {
        val f = effectsFilter(plain.copy(cuts = "0-23000;30000-43000"))
        assertTrue(f, f.startsWith("aselect='not(between(t,0.000,23.000)+between(t,30.000,43.000))',asetpts=N/SR/TB,"))
    }

    @Test fun fullChainOrderAndDots() {
        val f = effectsFilter(plain.copy(bassDb = 24f, boostDb = 6f, muffle = 1f, pan8d = 1f, reverbWet = 0.5f))
        val order = listOf("bass=g=24.000:f=100", "lowpass=f=250.000", "apulsator", "aecho", "volume=6.000dB", "asoftclip")
        val at = order.map { f.indexOf(it) }
        assertTrue(f, at.all { it >= 0 } && at == at.sorted())
        assertFalse("no decimal commas", Regex("""\d,\d""").containsMatchIn(f))
    }

    @Test fun fileNames() {
        assertEquals("AC_DC _ Live.mp3", fileName("AC/DC : Live", withEffects = false))
        assertEquals("Song (effects).mp3", fileName("  ", withEffects = true))
        assertEquals(100 + ".mp3".length, fileName("x".repeat(300), false).length)
    }

    @Test fun parsesEbur128Summary() {
        val log = "[Parsed_ebur128_0 @ 0x7]\nSummary:\n\n  Integrated loudness:\n    I:          -9.3 LUFS\n    Threshold: -19.6 LUFS\n"
        assertEquals(-9.3f, parseIntegratedLufs(log)!!, 0.001f)
        assertEquals(null, parseIntegratedLufs("no summary"))
    }

    @Test fun normGainTargetsMinus14AndCaps() {
        assertEquals(-4.7f, normGainDb(-9.3f), 0.001f)   // loud master turned down
        assertEquals(6f, normGainDb(-30f), 0.001f)       // quiet: capped boost
        assertEquals(-12f, normGainDb(0f), 0.001f)       // extreme: capped cut
        assertEquals(0f, normGainDb(null), 0.0f)
        assertEquals(0f, normGainDb(-80f), 0.0f)         // silence: leave alone
    }

    @Test fun normGainJoinsBoostInExport() {
        assertTrue(effectsFilter(plain.copy(boostDb = 6f), normDb = -4f).contains("volume=2.000dB"))
        assertFalse(effectsFilter(plain, normDb = 0f).contains("volume"))
    }
}
