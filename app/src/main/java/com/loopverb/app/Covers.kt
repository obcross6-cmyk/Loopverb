package com.loopverb.app

/** Pixel box to keep: [left, top, right, bottom) in pixels. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Finds black letterbox bars (top/bottom, e.g. YouTube 4:3 thumbnails of 16:9 videos) and pillar bars (sides) in a
 * [w]×[h] image given as luminance 0..255. Returns the area to keep, or null if there's nothing worth cropping.
 */
fun letterboxCrop(lum: IntArray, w: Int, h: Int): Box? {
    fun rowBlack(y: Int): Boolean { var sum = 0; var max = 0; for (x in 0 until w) { val v = lum[y * w + x]; sum += v; if (v > max) max = v }; return sum / w < 18 && max < 48 }
    fun colBlack(x: Int, top: Int, bottom: Int): Boolean {
        var sum = 0; var max = 0
        for (y in top until bottom) { val v = lum[y * w + x]; sum += v; if (v > max) max = v }
        return sum / (bottom - top).coerceAtLeast(1) < 18 && max < 48
    }
    var top = 0; while (top < h && rowBlack(top)) top++
    var bottom = h; while (bottom > top && rowBlack(bottom - 1)) bottom--
    if (bottom - top < h * 0.3) return null // mostly black: leave it alone
    var left = 0; while (left < w && colBlack(left, top, bottom)) left++
    var right = w; while (right > left && colBlack(right - 1, top, bottom)) right--
    val cut = (top + (h - bottom)).toFloat() / h + (left + (w - right)).toFloat() / w
    return if (cut >= 0.06f && right - left >= w * 0.3) Box(left, top, right, bottom) else null
}
