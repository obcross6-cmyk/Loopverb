package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VideoTimingTest {
    @Test fun slowerSongMakesLongerVideo() {
        val t = EditTimeline(200_000, emptyList(), 0.8f)
        assertEquals(250_000, t.outDurationMs)
        assertEquals(125_000, t.toOut(100_000))
    }

    @Test fun cutsAreRemovedBeforeSpeed() {
        val t = EditTimeline(100_000, listOf(10_000L..20_000L, 50_000L..60_000L), 2f)
        assertEquals(40_000, t.outDurationMs) // (100 - 20) / 2
        assertEquals(2_500, t.toOut(5_000))
        assertEquals(5_000, t.toOut(15_000)) // inside the first cut → its join
        assertEquals(10_000, t.toOut(30_000)) // (30 - 10) / 2
        assertEquals(25_000, t.toOut(70_000)) // both cuts behind: (70 - 20) / 2
    }

    @Test fun cutPastTheEndIsClamped() {
        assertEquals(90_000, EditTimeline(100_000, listOf(90_000L..200_000L), 1f).outDurationMs)
    }

    @Test fun lyricsFollowCutsAndSpeed() {
        val t = EditTimeline(100_000, listOf(10_000L..20_000L), 1f)
        val out = t.lyrics(listOf(LrcLine(5_000, "a"), LrcLine(12_000, "cut 1"), LrcLine(15_000, "cut 2"), LrcLine(25_000, "b")))
        // Both cut lines land on the join; the later one is what's sung after it.
        assertEquals(listOf(LrcLine(5_000, "a"), LrcLine(10_000, "cut 2"), LrcLine(15_000, "b")), out)
    }

    /** [seconds] of a 60 Hz thump on every beat at [bpm] (loudness per beat from [amp]), faint hiss between. */
    private fun clicks(rate: Int, seconds: Int, bpm: Double, amp: (Int) -> Float = { 0.9f }) = FloatArray(rate * seconds) { i ->
        val period = rate * 60 / bpm
        val b = (i / period).toInt(); val inBeat = i - b * period < rate / 20
        (if (inBeat) amp(b) * sin(2 * PI * 60 * i / rate).toFloat() else 0f) + 0.01f * sin(2 * PI * 3000 * i / rate).toFloat()
    }

    @Test fun kicksAreFoundInAClickTrack() {
        val rate = 8000; val fps = 25
        val beat = analyzeBeat(clicks(rate, 8, 120.0), rate, fps)
        assertEquals(200, beat.frames)
        // Each beat starts every 12.5 frames: the kick value should peak right there, and be low just before.
        for (b in 1 until 15) {
            val f = (b * 12.5).toInt()
            val peak = (f..f + 1).maxOf { beat.kick[it] }
            assertTrue("beat $b peak $peak", peak > 0.5f)
            assertTrue("quiet before beat $b", beat.kick[f - 2] < peak * 0.3f)
        }
        assertTrue(beat.level.all { it in 0f..1f } && beat.bass.all { it in 0f..1f })
    }

    @Test fun everyBeatPulsesEvenlyWhenHitsVary() {
        val rate = 8000; val fps = 30
        // Hits alternate loud and soft, and every 5th is missing: the pulse should still land on every beat, evenly.
        val beat = analyzeBeat(clicks(rate, 12, 128.0) { b -> if (b % 5 == 4) 0f else if (b % 2 == 0) 0.9f else 0.45f }, rate, fps)
        val period = fps * 60 / 128.0
        val peaks = (3 until 24).map { b -> val f = (b * period).toInt(); (f..f + 1).maxOf { beat.kick[it] } }
        assertTrue("all beats pulse: $peaks", peaks.all { it > 0.5f })
        assertTrue("even: $peaks", peaks.max() / peaks.min() < 1.35f)
    }

    @Test fun silenceHasNoBeats() {
        val beat = analyzeBeat(FloatArray(8000 * 6), 8000, 30)
        assertTrue(beat.kick.all { it == 0f })
    }
}
