package com.loopverb.app

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Song time → time in the edited audio (what Make video and "Download MP3 with effects" produce):
 * cut parts are removed, then everything is divided by the speed.
 */
class EditTimeline(durationMs: Long, cuts: List<LongRange>, speed: Float) {
    private val speed = speed.toDouble().coerceIn(0.25, 2.0)
    private val cuts = cuts.filter { it.first < durationMs }.map { it.first..minOf(it.last, durationMs) }

    /** Length of the edited audio. */
    val outDurationMs: Long = toOut(durationMs)

    /** Where [songMs] lands in the edited audio. Inside a cut → where the cut's join is. */
    fun toOut(songMs: Long): Long {
        var removed = 0L
        var t = songMs
        for (c in cuts) {
            if (t <= c.first) break
            if (t < c.last) t = c.last // inside the cut: playback resumes at its end
            removed += c.last - c.first
        }
        return Math.round((t - removed) / speed)
    }

    /**
     * Lyrics on the edited clock. A line that starts inside a cut is shown from the join, unless
     * another line also starts there (then the later one wins, as it's the one being sung after the cut).
     */
    fun lyrics(lines: List<LrcLine>): List<LrcLine> =
        lines.map { it.copy(timeMs = toOut(it.timeMs)) }
            .asReversed().distinctBy { it.timeMs }.asReversed()
}

/** How the music moves, one value per video frame, each 0..1. */
class Beat(val level: FloatArray, val bass: FloatArray, val kick: FloatArray) {
    val frames get() = level.size
    fun at(frame: Int) = frame.coerceIn(0, maxOf(0, frames - 1))
}

/**
 * Measures [pcm] (mono, -1..1 at [rate] Hz) per video frame: overall loudness, bass loudness, and kicks
 * (sudden bass rises). Each is scaled so the loud parts of this song reach about 1.
 */
fun analyzeBeat(pcm: FloatArray, rate: Int, fps: Int): Beat {
    val hop = rate / fps
    val n = maxOf(1, (pcm.size + hop - 1) / hop)
    val level = FloatArray(n); val bass = FloatArray(n)
    // One-pole low-pass around 150 Hz picks out kick drums and bass lines.
    val a = exp(-2.0 * Math.PI * 150.0 / rate).toFloat()
    var lp = 0f
    for (f in 0 until n) {
        var sum = 0.0; var sumB = 0.0
        val end = minOf(pcm.size, (f + 1) * hop)
        for (i in f * hop until end) {
            val x = pcm[i]
            lp = a * lp + (1 - a) * x
            sum += x * x; sumB += lp * lp
        }
        val count = maxOf(1, end - f * hop)
        level[f] = sqrt(sum / count).toFloat(); bass[f] = sqrt(sumB / count).toFloat()
    }
    normalize(level); normalize(bass)
    // Kick = bass jumping above its recent average; decays over a few frames so the orb gets a push, not a flicker.
    val kick = FloatArray(n)
    var avg = 0f; var hold = 0f
    for (f in 0 until n) {
        val rise = (bass[f] - avg - 0.12f).coerceAtLeast(0f) * 3f
        hold = maxOf(hold * 0.82f, rise.coerceAtMost(1f))
        kick[f] = hold
        avg = avg * 0.9f + bass[f] * 0.1f
    }
    return Beat(level, bass, kick)
}

/** Scales so the 95th percentile becomes 1 (one very loud moment can't flatten the rest), clamped to 0..1. */
private fun normalize(v: FloatArray) {
    if (v.isEmpty()) return
    val ref = v.sortedArray()[((v.size - 1) * 0.95).toInt()].takeIf { it > 1e-6f } ?: return
    for (i in v.indices) v[i] = (v[i] / ref).coerceIn(0f, 1f)
}
