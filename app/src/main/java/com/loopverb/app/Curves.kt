package com.loopverb.app

import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Effects that can follow a curve over the song. Values in the same units as the sliders. */
enum class CurveTarget(val key: String, val label: String, val min: Float, val max: Float, val percent: Boolean) {
    BOOST("boost", "Volume boost", 0f, 24f, false),
    BASS("bass", "Bass", 0f, 24f, false),
    REVERB("reverb", "Reverb", 0f, 1f, true),
    MUFFLE("muffle", "Muffle", 0f, 1f, true),
    PAN8D("pan8d", "8D", 0f, 1f, true);

    fun format(v: Float) = if (percent) "${Math.round(v * 100)}%" else String.format(Locale.ROOT, "+%.0f dB", v)
}

/** One point: song time (ms, same clock as cuts/lyrics) and value. */
data class CurvePoint(val timeMs: Long, val value: Float)

/** Points sorted by time. [smooth] = rounded curve (no overshoot), else straight lines. */
data class Curve(val points: List<CurvePoint>, val smooth: Boolean = true) {
    /** Value at [t]: flat before the first / after the last point. Null if there are no points. */
    fun valueAt(t: Long): Float? {
        val p = points
        if (p.isEmpty()) return null
        if (t <= p.first().timeMs) return p.first().value
        if (t >= p.last().timeMs) return p.last().value
        var k = 0
        while (p[k + 1].timeMs < t) k++
        val x0 = p[k].timeMs.toDouble(); val x1 = p[k + 1].timeMs.toDouble()
        val y0 = p[k].value.toDouble(); val y1 = p[k + 1].value.toDouble()
        val h = x1 - x0
        if (h <= 0) return p[k + 1].value
        val s = (t - x0) / h
        if (!smooth) return (y0 + (y1 - y0) * s).toFloat()
        val m = tangents()
        // Cubic Hermite with monotone tangents: smooth, never overshoots past the points.
        val h00 = 2 * s * s * s - 3 * s * s + 1; val h10 = s * s * s - 2 * s * s + s
        val h01 = -2 * s * s * s + 3 * s * s; val h11 = s * s * s - s * s
        return (h00 * y0 + h10 * h * m[k] + h01 * y1 + h11 * h * m[k + 1]).toFloat()
    }

    /** Fritsch–Carlson monotone tangents (per ms). */
    private fun tangents(): DoubleArray {
        val n = points.size
        val d = DoubleArray(n - 1) { (points[it + 1].value - points[it].value).toDouble() / (points[it + 1].timeMs - points[it].timeMs).coerceAtLeast(1) }
        val m = DoubleArray(n)
        m[0] = d[0]; m[n - 1] = d[n - 2]
        for (k in 1 until n - 1) m[k] = if (d[k - 1] * d[k] <= 0) 0.0 else (d[k - 1] + d[k]) / 2
        for (k in 0 until n - 1) {
            if (d[k] == 0.0) { m[k] = 0.0; m[k + 1] = 0.0; continue }
            val a = m[k] / d[k]; val b = m[k + 1] / d[k]
            val r = a * a + b * b
            if (r > 9) { val tau = 3 / sqrt(r); m[k] = tau * a * d[k]; m[k + 1] = tau * b * d[k] }
        }
        return m
    }

    /** Average over 0..[durationMs] (for the MP3 export, which can only follow the volume curve). */
    fun average(durationMs: Long): Float? {
        if (points.isEmpty() || durationMs <= 0) return valueAt(0)
        val steps = 200
        return ((0..steps).sumOf { (valueAt(durationMs * it / steps) ?: 0f).toDouble() } / (steps + 1)).toFloat()
    }
}

typealias CurveSet = Map<CurveTarget, Curve>

/** "boost~1:0,0;5000,12|bass~0:…" → curves. Unknown or broken parts are skipped. */
fun parseCurves(s: String?): CurveSet {
    if (s.isNullOrBlank()) return emptyMap()
    val out = mutableMapOf<CurveTarget, Curve>()
    for (part in s.split('|')) {
        val head = part.substringBefore(':'); val body = part.substringAfter(':', "")
        val target = CurveTarget.entries.find { it.key == head.substringBefore('~') } ?: continue
        val smooth = head.substringAfter('~', "1") != "0"
        val pts = body.split(';').mapNotNull { p ->
            val (t, v) = p.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
            val tm = t.toLongOrNull() ?: return@mapNotNull null
            val vf = v.toFloatOrNull() ?: return@mapNotNull null
            CurvePoint(tm.coerceAtLeast(0), vf.coerceIn(target.min, target.max))
        }.sortedBy { it.timeMs }
        if (pts.isNotEmpty()) out[target] = Curve(pts, smooth)
    }
    return out
}

fun formatCurves(c: CurveSet): String = c.entries.filter { it.value.points.isNotEmpty() }.joinToString("|") { (t, curve) ->
    "${t.key}~${if (curve.smooth) 1 else 0}:" + curve.points.sortedBy { it.timeMs }
        .joinToString(";") { "${it.timeMs},${String.format(Locale.ROOT, "%.3f", it.value)}" }
}

/** Ready-made shapes over a song [durationMs] long, between the target's [lo]..[hi]. */
enum class CurveShape(val label: String) { RAMP_UP("Ramp up"), RAMP_DOWN("Ramp down"), SWELL("Swell"), WOBBLE("Wobble"), DUCK("Dip") }

fun shapePoints(shape: CurveShape, durationMs: Long, lo: Float, hi: Float): List<CurvePoint> {
    val d = durationMs.coerceAtLeast(1000)
    fun at(f: Double, v: Float) = CurvePoint((d * f).toLong(), v)
    return when (shape) {
        CurveShape.RAMP_UP -> listOf(at(0.0, lo), at(1.0, hi))
        CurveShape.RAMP_DOWN -> listOf(at(0.0, hi), at(1.0, lo))
        CurveShape.SWELL -> listOf(at(0.0, lo), at(0.5, hi), at(1.0, lo))
        CurveShape.WOBBLE -> (0..12).map { at(it / 12.0, lo + (hi - lo) * ((sin(it / 12.0 * 6 * PI) + 1) / 2).toFloat()) }
        CurveShape.DUCK -> listOf(at(0.0, hi), at(0.45, hi), at(0.5, lo), at(0.6, lo), at(0.65, hi), at(1.0, hi))
    }
}
