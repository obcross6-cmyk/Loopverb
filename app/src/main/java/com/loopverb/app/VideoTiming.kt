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
 * Measures [pcm] (mono, -1..1 at [rate] Hz) per video frame: overall loudness and bass loudness (both smoothed, so the
 * picture doesn't jitter), and [Beat.kick]: a pulse on every beat of the song's tempo that jumps up on the beat and
 * dies away. Beats come from the tempo, not from single loud hits, so every beat pulses, and evenly: the pulse size
 * only follows how loud that part of the song is.
 */
fun analyzeBeat(pcm: FloatArray, rate: Int, fps: Int): Beat {
    val hop = rate / fps
    val n = maxOf(1, (pcm.size + hop - 1) / hop)
    val level = FloatArray(n); val bass = FloatArray(n)
    // One-pole low-pass around 150 Hz picks out kick drums and bass lines.
    val a = exp(-2.0 * Math.PI * 150.0 / rate).toFloat()
    // Onsets are measured 4× finer than video frames, so the tempo isn't rounded to whole frames.
    val oHop = maxOf(1, hop / 4); val oRate = rate.toDouble() / oHop
    val on = FloatArray(maxOf(1, (pcm.size + oHop - 1) / oHop))
    var lp = 0f
    for (f in 0 until n) {
        var sum = 0.0; var sumB = 0.0
        val end = minOf(pcm.size, (f + 1) * hop)
        for (i in f * hop until end) {
            val x = pcm[i]
            lp = a * lp + (1 - a) * x
            sum += x * x; sumB += lp * lp
            on[i / oHop] += lp * lp
        }
        val count = maxOf(1, end - f * hop)
        level[f] = sqrt(sum / count).toFloat(); bass[f] = sqrt(sumB / count).toFloat()
    }
    normalize(level); normalize(bass)
    smooth(level); smooth(bass)

    val beats = trackBeats(onsets(on), oRate)
    val kick = FloatArray(n)
    var k = -1
    for (f in 0 until n) {
        val t = f.toDouble() / fps
        while (k + 1 < beats.size && beats[k + 1] <= t + 0.5 / fps) k++
        if (k < 0) continue
        // How loud this part of the song is (±half a second) sets the pulse size; silence = no pulse.
        val bf = (beats[k] * fps).toInt()
        var loud = 0f; var c = 0
        for (j in maxOf(0, bf - fps / 2)..minOf(n - 1, bf + fps / 2)) { loud += bass[j]; c++ }
        loud = (loud / maxOf(1, c)).coerceIn(0f, 1f)
        val strength = 0.35f * minOf(1f, loud / 0.1f) + 0.65f * sqrt(loud)
        kick[f] = (strength * exp(-maxOf(0.0, t - beats[k]) / 0.16)).toFloat()
    }
    return Beat(level, bass, kick)
}

/** Bass energy → how much it rises at each step (log so quiet and loud songs look alike), local average removed. */
private fun onsets(energy: FloatArray): FloatArray {
    val e = FloatArray(energy.size) { kotlin.math.ln(1f + 1000f * energy[it]) }
    val o = FloatArray(e.size) { if (it == 0) 0f else maxOf(0f, e[it] - e[it - 1]) }
    val w = 30; var acc = 0f
    val out = FloatArray(o.size)
    for (i in o.indices) {
        acc += o[i]; if (i >= w) acc -= o[i - w]
        out[i] = maxOf(0f, o[i] - acc / minOf(i + 1, w))
    }
    val sd = sqrt(out.map { it * it }.average()).toFloat()
    if (sd > 1e-6f) for (i in out.indices) out[i] /= sd
    return out
}

/**
 * Beat times in seconds. Finds the tempo (autocorrelation, preferring 80–160 bpm), then the beat positions that best
 * match the onsets while keeping to that tempo (dynamic programming, as in Ellis 2007), so a missing or extra hit
 * doesn't break the pulse. No clear rhythm → no beats.
 */
internal fun trackBeats(o: FloatArray, rate: Double): DoubleArray {
    val minLag = (rate * 60 / 200).toInt(); val maxLag = (rate * 60 / 60).toInt()
    if (o.size < maxLag * 4 || o.all { it == 0f }) return DoubleArray(0)
    var best = 0.0; var bestLag = 0
    val ac = DoubleArray(maxLag + 2)
    for (lag in minLag..maxLag + 1) {
        var s = 0.0
        for (i in lag until o.size) s += o[i] * o[i - lag]
        ac[lag] = s / (o.size - lag)
    }
    for (lag in minLag..maxLag) {
        val bpm = rate * 60 / lag
        val w = exp(-0.5 * (kotlin.math.ln(bpm / 120) / kotlin.math.ln(2.0) / 0.9).let { it * it })
        if (ac[lag] * w > best) { best = ac[lag] * w; bestLag = lag }
    }
    if (bestLag == 0) return DoubleArray(0)
    // Parabolic peak → fractional period.
    val (y0, y1, y2) = Triple(ac[bestLag - 1], ac[bestLag], ac[bestLag + 1])
    val period = bestLag + (0.5 * (y0 - y2) / (y0 - 2 * y1 + y2)).takeIf { it.isFinite() }.let { (it ?: 0.0).coerceIn(-0.5, 0.5) }
    val score = DoubleArray(o.size); val back = IntArray(o.size) { -1 }
    val lo = (period / 2).toInt().coerceAtLeast(1); val hi = (period * 2).toInt()
    for (t in o.indices) {
        var bv = Double.NEGATIVE_INFINITY; var bp = -1
        for (prev in maxOf(0, t - hi)..t - lo) {
            val d = kotlin.math.ln((t - prev) / period)
            val v = score[prev] - 100 * d * d
            if (v > bv) { bv = v; bp = prev }
        }
        score[t] = o[t] + if (bp >= 0) bv else 0.0
        back[t] = bp
    }
    var t = (o.size - period.toInt().coerceAtLeast(1)).coerceAtLeast(0).let { s -> (s until o.size).maxByOrNull { score[it] } ?: return DoubleArray(0) }
    val out = ArrayList<Double>()
    while (t >= 0) { out.add(t / rate); t = back[t] }
    return out.asReversed().toDoubleArray()
}

/** Quick rise, slower fall: follows the music without flickering frame to frame. */
private fun smooth(v: FloatArray) {
    var y = 0f
    for (i in v.indices) { y += (v[i] - y) * (if (v[i] > y) 0.6f else 0.15f); v[i] = y }
}

/** Scales so the 95th percentile becomes 1 (one very loud moment can't flatten the rest), clamped to 0..1. */
private fun normalize(v: FloatArray) {
    if (v.isEmpty()) return
    val ref = v.sortedArray()[((v.size - 1) * 0.95).toInt()].takeIf { it > 1e-6f } ?: return
    for (i in v.indices) v[i] = (v[i] / ref).coerceIn(0f, 1f)
}
