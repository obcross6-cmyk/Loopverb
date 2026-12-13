package com.loopverb.app

/** The song with this preset's effects. Cuts, title, files stay the song's own. */
fun EffectPreset.applyTo(song: Song) = song.copy(
    speed = speed, pitchSemis = pitchSemis, boostDb = boostDb, bassDb = bassDb,
    reverbWet = reverbWet, roomSize = roomSize, muffle = muffle, pan8d = pan8d, fadeMs = fadeMs,
)

/** A preset holding this song's current effects. [forSongId] null = usable on every song. */
fun Song.toPreset(name: String, category: String, forSongId: Long?) = EffectPreset(
    name = name, category = category, songId = forSongId,
    speed = speed, pitchSemis = pitchSemis, boostDb = boostDb, bassDb = bassDb,
    reverbWet = reverbWet, roomSize = roomSize, muffle = muffle, pan8d = pan8d, fadeMs = fadeMs,
)

/** Same values in [preset] fields as [EffectPreset.applyTo] would set, for "which preset is this song on" checks. */
fun Song.matches(preset: EffectPreset) = preset.applyTo(this) == this

/** Short description of what a preset changes, e.g. "0.85× · bass +15 dB · reverb 25%". */
fun EffectPreset.summary(): String {
    fun pct(v: Float) = "${Math.round(v * 100)}%"
    val parts = buildList {
        if (speed != 1f) add(String.format(java.util.Locale.ROOT, "%.2f×", speed))
        if (pitchSemis != 0f) add("pitch ${if (pitchSemis > 0) "+" else ""}${Math.round(pitchSemis)}")
        if (boostDb > 0f) add("boost +${Math.round(boostDb)} dB")
        if (bassDb > 0f) add("bass +${Math.round(bassDb)} dB")
        if (reverbWet > 0f) add("reverb ${pct(reverbWet)}")
        if (muffle > 0f) add("muffle ${pct(muffle)}")
        if (pan8d > 0f) add("8D ${pct(pan8d)}")
    }
    return parts.joinToString(" · ").ifEmpty { "No changes" }
}
