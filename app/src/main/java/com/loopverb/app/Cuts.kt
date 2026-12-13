package com.loopverb.app

/** Cuts are stored on Song as "startMs-endMs;startMs-endMs". Bad entries are ignored. */
fun parseCuts(s: String): List<LongRange> = s.split(';').mapNotNull { part ->
    val bounds = part.split('-')
    val start = bounds.getOrNull(0)?.trim()?.toLongOrNull()
    val end = bounds.getOrNull(1)?.trim()?.toLongOrNull()
    if (bounds.size != 2 || start == null || end == null || start < 0 || end <= start) null else start..end
}.sortedBy { it.first }

fun formatCuts(cuts: List<LongRange>) = cuts.joinToString(";") { "${it.first}-${it.last}" }

/** The cut [positionMs] is inside, if any (end is exclusive: that's where playback resumes). */
fun cutAt(positionMs: Long, cuts: List<LongRange>) = cuts.firstOrNull { positionMs >= it.first && positionMs < it.last }

/** Start of the next cut after [positionMs], or null. */
fun nextCutStart(positionMs: Long, cuts: List<LongRange>) = cuts.firstOrNull { it.first > positionMs }?.first

/** "23", "23.5", "1:05" or "1:02:03" → milliseconds; null if it isn't a time. */
fun parseTime(text: String): Long? {
    val parts = text.trim().split(':')
    if (parts.isEmpty() || parts.size > 3 || parts.any { it.isBlank() }) return null
    var seconds = 0.0
    for (p in parts) seconds = seconds * 60 + (p.toDoubleOrNull()?.takeIf { it >= 0 } ?: return null)
    return (seconds * 1000).toLong()
}

/** 65_000 → "1:05", 3_723_000 → "1:02:03". */
fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
