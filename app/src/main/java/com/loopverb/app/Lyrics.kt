package com.loopverb.app

import kotlin.math.abs

/** One timed lyric line. [timeMs] is song time (same clock as cuts and the seek bar). */
data class LrcLine(val timeMs: Long, val text: String)

private val stamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

/** Parses LRC text ("[01:02.34]words", several stamps per line allowed). Sorted by time; metadata tags skipped. */
fun parseLrc(lrc: String?): List<LrcLine> {
    if (lrc.isNullOrBlank()) return emptyList()
    // [offset:+500] means lyrics come 0.5 s early, so shift lines later by subtracting.
    val offset = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val out = mutableListOf<LrcLine>()
    for (raw in lrc.lines()) {
        val stamps = stamp.findAll(raw).toList()
        if (stamps.isEmpty()) continue
        val text = raw.substring(stamps.last().range.last + 1).trim()
        for (m in stamps) {
            val (mm, ss, frac) = m.destructured
            val fracMs = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.toLong() }
            out += LrcLine((mm.toLong() * 60_000 + ss.toLong() * 1000 + fracMs - offset).coerceAtLeast(0), text)
        }
    }
    return out.sortedBy { it.timeMs }
}

/** Index of the line being sung at [positionMs], or -1 before the first line. */
fun currentLine(lines: List<LrcLine>, positionMs: Long): Int {
    var lo = 0; var hi = lines.lastIndex; var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
    }
    return ans
}

// Video-title noise: "(Official Video)", "[4K Remaster]", "(Lyrics)", "| Visualizer", "ft. X" …
private val noise = Regex(
    """\s*[(\[][^)\]]*(official|video|audio|lyric|visuali[sz]er|music|remaster|hd|4k|mv|clip|version|explicit|live|edit)[^)\]]*[)\]]""",
    RegexOption.IGNORE_CASE,
)
private val feat = Regex("""\s*[(\[]?\s*(ft\.?|feat\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
private val pipeTail = Regex("""\s*[|｜].*$""")

// Fan edits of a song: same words, different length/speed.
private const val EDIT_WORDS = """slowed|sped\s*up|speed\s*up|nightcore|reverb|bass\s*boost(?:ed)?|8d(?:\s*audio)?|daycore|super\s*slowed|ultra\s*slowed"""
private val editBracket = Regex("""\s*[(\[][^)\]]*($EDIT_WORDS)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
// " - Bass Boosted + Slowed", " | slowed & reverb", "(slowed)": a tail made only of edit words and joiners.
private val editTail = Regex("""\s*[-–—|/]?\s*(?:(?:$EDIT_WORDS)\s*(?:[+&,/x]|and)?\s*)+$""", RegexOption.IGNORE_CASE)

/** True if the title says it's a slowed / sped-up / bass-boosted edit. */
fun isEdit(title: String) = Regex(EDIT_WORDS, RegexOption.IGNORE_CASE).containsMatchIn(title)

/** Title without edit tags: "When I Am Champion - Bass Boosted + Slowed" → "When I Am Champion". */
fun stripEditTags(title: String): String = title.replace(editBracket, "").replace(editTail, "").trim()

/** Track name without video noise or featured artists. */
fun cleanTitle(title: String): String =
    stripEditTags(title).replace(noise, "").replace(pipeTail, "").replace(feat, "")
        .replace(Regex("""["“”]"""), "").replace(Regex("""\s+"""), " ").trim()

/** Channel name without YouTube suffixes ("PsyOfficial - Topic", "KatyPerryVEVO"). */
fun cleanArtist(artist: String): String =
    artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""VEVO$"""), "").replace(feat, "").trim()

/**
 * Candidate (track, artist) pairs to try, best first. "Artist - Song (Official Video)" by "SomeChannel"
 * gives ("Song", "Artist") then ("Artist - Song", "SomeChannel").
 */
fun lyricQueries(title: String, artist: String): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    val dash = Regex("""\s+[-–—]\s+""").split(stripEditTags(title), limit = 2)
    if (dash.size == 2) out += cleanTitle(dash[1]) to cleanArtist(dash[0])
    out += cleanTitle(title) to cleanArtist(artist)
    // Edits are often uploaded by fan channels: also try the song name alone (search only, artist unknown).
    if (isEdit(title)) out += cleanTitle(title) to ""
    return out.filter { it.first.isNotBlank() }.distinct()
}

/** A lyrics record from LRCLIB. */
data class LyricsHit(
    val trackName: String, val artistName: String, val durationSec: Double,
    val instrumental: Boolean, val plain: String?, val synced: String?,
)

/**
 * Best search result for a song [durationSec] long: within ±3 s (LRCLIB's own tolerance is ±2 s), prefer synced
 * lyrics, then the closest length. Null if nothing is close enough (a wrong song's lyrics are worse than none).
 */
fun pickBest(hits: List<LyricsHit>, durationSec: Double): LyricsHit? =
    hits.filter { durationSec <= 0 || abs(it.durationSec - durationSec) <= 3.0 }
        .filter { it.instrumental || !it.plain.isNullOrBlank() || !it.synced.isNullOrBlank() }
        .minWithOrNull(compareBy<LyricsHit>({ if (!it.synced.isNullOrBlank()) 0 else 1 }, { abs(it.durationSec - durationSec) }))

/**
 * For edits (slowed, sped up): the original song's lyrics, picked by relevance, if its length is plausible
 * (edit = 0.5…1.6× the original). Caller stretches the timing to fit.
 */
fun pickForEdit(hits: List<LyricsHit>, durationSec: Double): LyricsHit? =
    hits.firstOrNull { !it.synced.isNullOrBlank() && it.durationSec > 0 && durationSec / it.durationSec in 0.5..1.6 }
        // Length doesn't fit: keep only the untimed words (timing would be wrong).
        ?: hits.firstOrNull { !it.plain.isNullOrBlank() }?.copy(synced = null)

/** Writes lines back as LRC ("[mm:ss.xx]text"). */
fun formatLrc(lines: List<LrcLine>): String = lines.joinToString("\n") {
    val cs = it.timeMs / 10
    "[%02d:%02d.%02d]%s".format(cs / 6000, (cs / 100) % 60, cs % 100, it.text)
}

/** Stretches all times by [factor] (slowed edit 1.25× longer → factor 1.25). */
fun stretchLrc(lrc: String?, factor: Double): String? =
    lrc?.let { formatLrc(parseLrc(it).map { l -> l.copy(timeMs = Math.round(l.timeMs * factor)) }) }

/** Moves all lines [deltaMs] later (negative = earlier). */
fun shiftLrc(lrc: String?, deltaMs: Long): String? =
    lrc?.let { formatLrc(parseLrc(it).map { l -> l.copy(timeMs = (l.timeMs + deltaMs).coerceAtLeast(0)) }) }
