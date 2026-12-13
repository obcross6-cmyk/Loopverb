package com.loopverb.app

/** Look and motion of a Make video style. Distances are in pixels of the 1080×1920 video. */
data class VideoStyle(
    val id: String,
    val label: String,
    /** How hard a kick throws the orb, and how quickly it springs back. */
    val bounce: Float, val stiffness: Float, val damping: Float,
    /** Slow drift around the centre when nothing is hitting. */
    val wander: Float,
    /** Outline wobble: depth (fraction of the radius), number of lobes, and 1 = round lobes … 3 = sharp spikes. */
    val wobble: Float, val lobes: Int, val sharpness: Float,
    val rings: Int,
    val particles: Int,
    val ribbons: Boolean,
    /** Outline boxes floating in the background, like the reference video. */
    val boxes: Boolean,
    val shake: Float,
    val flash: Float,
    val glow: Float,
    val orbScale: Float,
    /** Black and white instead of the cover's colours. */
    val mono: Boolean,
)

val VIDEO_STYLES = listOf(
    VideoStyle("aggressive", "Aggressive", bounce = 1500f, stiffness = 90f, damping = 9f, wander = 40f,
        wobble = 0.2f, lobes = 7, sharpness = 3f, rings = 3, particles = 70, ribbons = true, boxes = false,
        shake = 16f, flash = 0.18f, glow = 0.9f, orbScale = 1f, mono = false),
    VideoStyle("smooth", "Smooth", bounce = 600f, stiffness = 14f, damping = 4f, wander = 90f,
        wobble = 0.1f, lobes = 4, sharpness = 1f, rings = 2, particles = 40, ribbons = true, boxes = false,
        shake = 0f, flash = 0f, glow = 0.75f, orbScale = 1f, mono = false),
    VideoStyle("clean", "Clean", bounce = 250f, stiffness = 30f, damping = 8f, wander = 20f,
        wobble = 0.035f, lobes = 3, sharpness = 1f, rings = 1, particles = 0, ribbons = false, boxes = false,
        shake = 0f, flash = 0f, glow = 0.35f, orbScale = 0.82f, mono = false),
    VideoStyle("mystic", "Mystic", bounce = 900f, stiffness = 40f, damping = 6f, wander = 60f,
        wobble = 0.16f, lobes = 5, sharpness = 2f, rings = 4, particles = 90, ribbons = true, boxes = true,
        shake = 5f, flash = 0.12f, glow = 0.6f, orbScale = 1f, mono = true),
)

fun videoStyle(id: String?) = VIDEO_STYLES.firstOrNull { it.id == id } ?: VIDEO_STYLES[0]

/** A steady 120 bpm pulse, for the style preview before the real song has been measured. */
fun previewBeat(frame: Int, fps: Int): Triple<Float, Float, Float> {
    val phase = (frame % (fps / 2)).toFloat() / (fps / 2) // two beats a second
    val kick = (1f - phase * 4f).coerceAtLeast(0f)
    val bass = 0.35f + 0.65f * (1f - phase).let { it * it }
    return Triple(0.5f + 0.4f * bass, bass, kick)
}
