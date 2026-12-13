package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class EffectsDspTest {
    private val rate = 44_100

    /** Stereo sine, [seconds] long, interleaved. */
    private fun sine(hz: Double, amp: Float, seconds: Double = 1.0) = FloatArray((rate * seconds).toInt() * 2) { i ->
        (amp * sin(2 * PI * hz * (i / 2) / rate)).toFloat()
    }

    private fun rms(b: FloatArray, from: Int = b.size / 2) = sqrt(b.drop(from).map { it * it }.average()).toFloat()

    private fun dsp(block: EffectsDsp.() -> Unit) = EffectsDsp().apply { configure(rate, 2); block() }

    @Test fun neutralLeavesQuietAudioUntouched() {
        val input = sine(440.0, 0.5f); val buf = input.copyOf()
        dsp { }.process(buf, buf.size / 2)
        assertTrue(input.indices.all { abs(input[it] - buf[it]) < 1e-6f })
    }

    @Test fun bassBoostRaisesLowsNotHighs() {
        val low = sine(50.0, 0.05f); val high = sine(5_000.0, 0.05f)
        val lowRms = rms(low); val highRms = rms(high)
        dsp { bassDb = 12f }.process(low, low.size / 2)
        dsp { bassDb = 12f }.process(high, high.size / 2)
        assertTrue("50 Hz should gain ~4x, got ${rms(low) / lowRms}", rms(low) / lowRms in 3.0f..4.5f)
        assertEquals(1f, rms(high) / highRms, 0.05f)
    }

    @Test fun maxBoostNeverExceedsFullScale() {
        val buf = sine(100.0, 0.9f)
        dsp { boostDb = 24f; bassDb = 24f }.process(buf, buf.size / 2)
        assertTrue(buf.all { abs(it) <= 1f })
        assertTrue("should be much louder", rms(buf) > 0.7f)
    }

    @Test fun reverbRingsAfterTheSoundStops() {
        val buf = sine(440.0, 0.5f, seconds = 1.0) + FloatArray(rate) // 1 s tone then 0.5 s silence
        dsp { reverbWet = 0.5f; roomSize = 0.8f }.process(buf, buf.size / 2)
        val tail = buf.copyOfRange(buf.size - rate, buf.size - rate / 2) // the silence part, first 0.25 s
        assertTrue("tail rms ${rms(tail, 0)}", rms(tail, 0) > 0.005f)
    }

    @Test fun softClipIsContinuousAndBounded() {
        assertEquals(0.8f, EffectsDsp.softClip(0.8f), 1e-6f)
        assertEquals(0.8f, EffectsDsp.softClip(0.8001f), 1e-3f)
        assertTrue(EffectsDsp.softClip(100f) <= 1f && EffectsDsp.softClip(-100f) >= -1f)
    }

    @Test fun muffleCutsHighsKeepsLows() {
        val high = sine(5_000.0, 0.3f); val low = sine(100.0, 0.3f)
        val highRms = rms(high); val lowRms = rms(low)
        dsp { muffle = 0.8f }.process(high, high.size / 2)
        dsp { muffle = 0.8f }.process(low, low.size / 2)
        assertTrue("5 kHz should drop a lot, kept ${rms(high) / highRms}", rms(high) / highRms < 0.1f)
        assertEquals(1f, rms(low) / lowRms, 0.1f)
    }

    @Test fun eightDMovesSoundBetweenEars() {
        val buf = sine(440.0, 0.4f, seconds = 8.0)
        dsp { pan8d = 1f }.process(buf, buf.size / 2)
        // Left/right loudness over 0.5 s windows: somewhere left must clearly win, somewhere right must.
        val window = rate / 2
        val balance = (0 until 16).map { w ->
            val idx = (w * window until (w + 1) * window)
            val l = sqrt(idx.map { buf[it * 2] * buf[it * 2] }.average()); val r = sqrt(idx.map { buf[it * 2 + 1] * buf[it * 2 + 1] }.average())
            l / r
        }
        assertTrue("balance $balance", balance.max() > 2 && balance.min() < 0.5)
    }
}
