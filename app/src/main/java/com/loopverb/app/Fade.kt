package com.loopverb.app

/**
 * Player volume (0..1) for the fade around a song restart.
 * [msToEnd]: time left before this same song starts over (null if it won't loop).
 * [msSinceRestart]: time since the song last jumped back to the start (null if it hasn't).
 */
fun fadeVolume(fadeMs: Int, msToEnd: Long?, msSinceRestart: Long?): Float {
    if (fadeMs <= 0) return 1f
    var v = 1f
    if (msToEnd != null && msToEnd < fadeMs) v = minOf(v, msToEnd.coerceAtLeast(0) / fadeMs.toFloat())
    if (msSinceRestart != null && msSinceRestart < fadeMs) v = minOf(v, msSinceRestart.coerceAtLeast(0) / fadeMs.toFloat())
    return v
}

/** Equal-power crossfade at progress [p] (0..1): (outgoing gain, incoming gain). Loudness stays even in the middle. */
fun crossGains(p: Float): Pair<Float, Float> {
    val x = p.coerceIn(0f, 1f) * (Math.PI / 2)
    return kotlin.math.cos(x).toFloat() to kotlin.math.sin(x).toFloat()
}

/** Sleep-timer volume: 1 until the last [fadeMs] before [remainingMs] runs out, then down to 0. */
fun sleepGain(remainingMs: Long?, fadeMs: Long = 8_000): Float =
    if (remainingMs == null) 1f else (remainingMs.toFloat() / fadeMs).coerceIn(0f, 1f)
