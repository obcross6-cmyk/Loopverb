package com.loopverb.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Bass boost (low-shelf), muffle (low-pass), 8D (rotating pan), reverb (Freeverb) and volume boost with a soft limiter.
 * Pure Kotlin so it runs the same on every phone and can be unit-tested on the PC.
 * Settings are written from the UI thread and read on the audio thread, hence @Volatile.
 */
class EffectsDsp {
    @Volatile var boostDb = 0f
    /** "Even out volume" gain for this song (can be negative). Added to [boostDb]. */
    @Volatile var normDb = 0f
    @Volatile var bassDb = 0f
    @Volatile var reverbWet = 0f
    @Volatile var roomSize = 0.5f
    /** 0 = off, 1 = heavily muffled ("from another room"). */
    @Volatile var muffle = 0f
    /** 0 = off, 1 = sound fully circles between left and right ("8D audio"). */
    @Volatile var pan8d = 0f

    val isNeutral get() = boostDb == 0f && normDb == 0f && bassDb == 0f && reverbWet == 0f && muffle == 0f && pan8d == 0f

    private var sampleRate = 44_100
    private var channels = 2

    fun configure(sampleRate: Int, channels: Int) {
        this.sampleRate = sampleRate
        this.channels = channels
        reverbL = Freeverb(sampleRate, 0)
        reverbR = Freeverb(sampleRate, STEREO_SPREAD)
        reset()
    }

    fun reset() {
        shelfState.fill(0.0)
        lowpassState.fill(0.0)
        reverbL.clear()
        reverbR.clear()
    }

    /** Processes [frames] interleaved frames of [buf] (samples in -1..1) in place. */
    fun process(buf: FloatArray, frames: Int) {
        val bass = bassDb
        if (bass != coeffBassDb) updateShelf(bass)
        val muf = muffle
        if (muf != coeffMuffle) updateLowpass(muf)
        val pan = pan8d
        val panStep = 2 * PI * PAN_HZ / sampleRate
        val wet = reverbWet
        reverbL.setRoom(roomSize); reverbR.setRoom(roomSize)
        val dry = 1f - 0.4f * wet
        val gain = 10f.pow((boostDb + normDb) / 20f)
        val stereo = channels >= 2

        for (f in 0 until frames) {
            val i = f * channels
            var l = buf[i]
            var r = if (stereo) buf[i + 1] else l
            if (bass != 0f) { l = shelf(l, 0); r = if (stereo) shelf(r, 1) else l }
            if (muf != 0f) { l = lowpass(l, 0); r = if (stereo) lowpass(r, 1) else l }
            if (pan != 0f && stereo) {
                // Equal-power pan of the mid signal, swinging left↔right, blended in by [pan].
                val angle = (sin(panPhase) + 1) * PI / 4
                val mid = (l + r) / 2
                l = l * (1 - pan) + (mid * cos(angle) * SQRT2).toFloat() * pan
                r = r * (1 - pan) + (mid * sin(angle) * SQRT2).toFloat() * pan
                panPhase = (panPhase + panStep) % (2 * PI)
            }
            if (wet > 0f) {
                val input = (l + r) * REVERB_INPUT_GAIN
                val revL = reverbL.process(input)
                val revR = if (stereo) reverbR.process(input) else revL
                l = l * dry + revL * wet * REVERB_WET_SCALE
                r = r * dry + revR * wet * REVERB_WET_SCALE
            }
            buf[i] = softClip(l * gain)
            if (stereo) buf[i + 1] = softClip(r * gain)
            // Channels past 2 (rare) are passed through untouched.
        }
    }

    // --- Low-shelf biquad at 100 Hz (RBJ audio EQ cookbook, slope 1) ---
    private var coeffBassDb = Float.NaN
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private val shelfState = DoubleArray(8) // per channel (2): x1, x2, y1, y2

    private fun updateShelf(db: Float) {
        coeffBassDb = db
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * 100.0 / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0) // slope S = 1
        val twoSqrtAAlpha = 2 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha
        b0 = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha) / a0
        b1 = 2 * a * ((a - 1) - (a + 1) * cosW) / a0
        b2 = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha) / a0
        a1 = -2 * ((a - 1) + (a + 1) * cosW) / a0
        a2 = ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha) / a0
    }

    private fun shelf(x: Float, ch: Int): Float {
        val s = ch * 4
        val y = b0 * x + b1 * shelfState[s] + b2 * shelfState[s + 1] - a1 * shelfState[s + 2] - a2 * shelfState[s + 3]
        shelfState[s + 1] = shelfState[s]; shelfState[s] = x.toDouble()
        shelfState[s + 3] = shelfState[s + 2]; shelfState[s + 2] = y
        return y.toFloat()
    }

    // --- Low-pass biquad for "muffle": cutoff slides from 20 kHz (0) down to 250 Hz (1), log scale ---
    private var coeffMuffle = Float.NaN
    private var lb0 = 1.0; private var lb1 = 0.0; private var lb2 = 0.0; private var la1 = 0.0; private var la2 = 0.0
    private val lowpassState = DoubleArray(8)
    private var panPhase = 0.0

    private fun updateLowpass(amount: Float) {
        coeffMuffle = amount
        val cutoff = (20_000.0 * (250.0 / 20_000.0).pow(amount.toDouble())).coerceAtMost(sampleRate * 0.45)
        val w0 = 2 * PI * cutoff / sampleRate
        val alpha = sin(w0) / (2 * 0.707)
        val cosW = cos(w0)
        val a0 = 1 + alpha
        lb0 = (1 - cosW) / 2 / a0; lb1 = (1 - cosW) / a0; lb2 = lb0
        la1 = -2 * cosW / a0; la2 = (1 - alpha) / a0
    }

    private fun lowpass(x: Float, ch: Int): Float {
        val s = ch * 4
        val y = lb0 * x + lb1 * lowpassState[s] + lb2 * lowpassState[s + 1] - la1 * lowpassState[s + 2] - la2 * lowpassState[s + 3]
        lowpassState[s + 1] = lowpassState[s]; lowpassState[s] = x.toDouble()
        lowpassState[s + 3] = lowpassState[s + 2]; lowpassState[s + 2] = y
        return y.toFloat()
    }

    // --- Freeverb (Jezar's public-domain design): 8 combs + 4 allpasses per channel ---
    private var reverbL = Freeverb(sampleRate, 0)
    private var reverbR = Freeverb(sampleRate, STEREO_SPREAD)

    private class Freeverb(sampleRate: Int, spread: Int) {
        private val scale = sampleRate / 44_100.0
        private val combs = COMB_TUNING.map { DoubleArray(((it + spread) * scale).toInt().coerceAtLeast(1)) }
        private val combIdx = IntArray(combs.size)
        private val combStore = DoubleArray(combs.size)
        private val allpasses = ALLPASS_TUNING.map { DoubleArray(((it + spread) * scale).toInt().coerceAtLeast(1)) }
        private val allpassIdx = IntArray(allpasses.size)
        private var feedback = 0.84

        fun setRoom(room: Float) { feedback = room.coerceIn(0f, 1f) * 0.28 + 0.7 }

        fun clear() {
            combs.forEach { it.fill(0.0) }; allpasses.forEach { it.fill(0.0) }; combStore.fill(0.0)
        }

        fun process(input: Float): Float {
            var out = 0.0
            for (c in combs.indices) {
                val buf = combs[c]; val i = combIdx[c]
                val y = buf[i]
                combStore[c] = y * (1 - DAMP) + combStore[c] * DAMP
                buf[i] = input + combStore[c] * feedback
                combIdx[c] = if (i + 1 == buf.size) 0 else i + 1
                out += y
            }
            for (a in allpasses.indices) {
                val buf = allpasses[a]; val i = allpassIdx[a]
                val stored = buf[i]
                buf[i] = out + stored * 0.5
                out = stored - out
                allpassIdx[a] = if (i + 1 == buf.size) 0 else i + 1
            }
            return out.toFloat()
        }
    }

    companion object {
        private const val STEREO_SPREAD = 23
        private const val PAN_HZ = 0.125 // one full left→right→left swing every 8 s
        private val SQRT2 = sqrt(2.0)
        private const val REVERB_INPUT_GAIN = 0.015f
        private const val REVERB_WET_SCALE = 3f
        private const val DAMP = 0.2
        private val COMB_TUNING = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALLPASS_TUNING = intArrayOf(556, 441, 341, 225)

        /** Untouched below 0.8, then eases into ±1 so heavy boost distorts warmly instead of crackling. */
        fun softClip(x: Float): Float {
            val m = abs(x)
            return if (m <= 0.8f) x else sign(x) * (0.8f + 0.2f * tanh((m - 0.8f) / 0.2f))
        }
    }
}
