package com.loopverb.app

/** Look of a Make video style: what floats in the background, and colour or black and white. */
data class VideoStyle(
    val id: String,
    val label: String,
    val particles: Int,
    val ribbons: Boolean,
    /** Outline boxes floating in the background, like the reference video. */
    val boxes: Boolean,
    /** Black and white instead of the cover's colours. */
    val mono: Boolean,
)

val VIDEO_STYLES = listOf(
    VideoStyle("aggressive", "Aggressive", particles = 70, ribbons = true, boxes = false, mono = false),
    VideoStyle("smooth", "Smooth", particles = 40, ribbons = true, boxes = false, mono = false),
    VideoStyle("clean", "Clean", particles = 0, ribbons = false, boxes = false, mono = false),
    VideoStyle("mystic", "Mystic", particles = 90, ribbons = true, boxes = true, mono = true),
)

fun videoStyle(id: String?) = VIDEO_STYLES.firstOrNull { it.id == id } ?: VIDEO_STYLES[0]

/** A steady 120 bpm pulse, for the style preview before the real song has been measured. */
fun previewBeat(frame: Int, fps: Int): Triple<Float, Float, Float> {
    val phase = (frame % (fps / 2)).toFloat() / (fps / 2) // two beats a second
    val kick = (1f - phase * 4f).coerceAtLeast(0f)
    val bass = 0.35f + 0.65f * (1f - phase).let { it * it }
    return Triple(0.5f + 0.4f * bass, bass, kick)
}
