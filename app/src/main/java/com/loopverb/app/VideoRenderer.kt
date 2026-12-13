package com.loopverb.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

const val VIDEO_W = 1080
const val VIDEO_H = 1920
const val VIDEO_FPS = 30

/**
 * Draws Make video frames: blurred cover background, the orb that bounces on the beat, glass cards with the song,
 * lyrics (only when there are timed ones) and the time bar. Frames must be drawn in order: the orb has momentum.
 * Used for the finished video and, scaled down, for the live preview.
 */
class VideoRenderer(
    cover: Bitmap?,
    private val title: String,
    private val artist: String,
    private val lyrics: List<LrcLine>,
    private val totalMs: Long,
    private val style: VideoStyle,
) {
    private val hasLyrics = lyrics.any { it.text.isNotBlank() }
    private val accent: Int = if (style.mono || cover == null) Color.WHITE else vividColor(cover)
    private val coverSquare: Bitmap? = cover?.let(::centerSquare)
    private val bg: Bitmap = background(cover, style.mono, blurSteps = 70, dim = 0.55f)
    /** Glass shows a softer, lighter copy of what's behind it. */
    private val glassBg: Bitmap = background(cover, style.mono, blurSteps = 140, dim = 0.85f)
    private val rnd = Random(7)
    private val particles = List(style.particles) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.4f + rnd.nextFloat(), rnd.nextFloat()) }
    private val boxes = List(if (style.boxes) 7 else 0) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 60f + rnd.nextFloat() * 110f, rnd.nextFloat()) }

    // Orb physics: offset from its home point and velocity, in px and px/s.
    private var ox = 0f; private var oy = 0f; private var vx = 0f; private var vy = 0f
    private var lastKick = 0f; private var lastFrame = -1

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()
    private val rect = RectF()

    private val orbHomeY = if (hasLyrics) 840f else 960f
    private val orbRadius = (if (hasLyrics) 230f else 290f) * style.orbScale

    /** Draws frame [frame] (at [VIDEO_FPS]) onto [c], which must be [VIDEO_W]×[VIDEO_H] (scale it first for previews). */
    fun draw(c: Canvas, frame: Int, level: Float, bass: Float, kick: Float) {
        val t = frame.toFloat() / VIDEO_FPS
        step(frame, kick)
        c.drawBitmap(bg, 0f, 0f, null)
        c.save()
        if (style.shake > 0f && kick > 0.05f) {
            val r = Random(frame)
            c.translate((r.nextFloat() - 0.5f) * 2 * style.shake * kick, (r.nextFloat() - 0.5f) * 2 * style.shake * kick)
        }
        if (style.mono) topLight(c, level)
        drawBoxes(c, t, level)
        drawParticles(c, t, level, bass)
        if (style.ribbons) drawRibbons(c, t, bass)
        drawOrb(c, t, level, bass, kick)
        c.restore()
        // Only the hardest kicks flash, briefly, so the picture never sits washed out.
        if (style.flash > 0f && kick > 0.7f) c.drawColor(Color.argb((255 * style.flash * (kick - 0.7f) / 0.3f).toInt(), 255, 255, 255))
        val nowMs = frame * 1000L / VIDEO_FPS
        drawTitleCard(c)
        if (hasLyrics) drawLyrics(c, nowMs)
        drawTimeBar(c, nowMs)
    }

    /** Spring pulls the orb home (plus a slow drift); each new kick throws it in a new direction. */
    private fun step(frame: Int, kick: Float) {
        val frames = if (lastFrame < 0) 1 else (frame - lastFrame).coerceIn(1, 4)
        lastFrame = frame
        val dt = 1f / VIDEO_FPS
        repeat(frames) {
            val t = frame.toFloat() / VIDEO_FPS
            val tx = sin(t * 0.37f) * style.wander; val ty = cos(t * 0.29f) * style.wander * 0.6f
            vx += (style.stiffness * (tx - ox) - style.damping * vx) * dt
            vy += (style.stiffness * (ty - oy) - style.damping * vy) * dt
            ox += vx * dt; oy += vy * dt
        }
        if (kick > 0.5f && lastKick <= 0.5f) {
            val a = Random(frame).nextFloat() * 2 * PI.toFloat()
            vx += cos(a) * style.bounce * kick; vy += sin(a) * style.bounce * kick * 0.7f
        }
        lastKick = kick
        // Keep it on screen and clear of the cards.
        ox = ox.coerceIn(-330f, 330f); oy = oy.coerceIn(-260f, 260f)
    }

    private fun drawOrb(c: Canvas, t: Float, level: Float, bass: Float, kick: Float) {
        val cx = VIDEO_W / 2f + ox; val cy = orbHomeY + oy
        val r = orbRadius * (1f + 0.1f * bass + 0.12f * kick)
        // Glow behind it.
        val glowR = r * (1.9f + 0.4f * bass)
        p.color = Color.WHITE; p.shader = RadialGradient(cx, cy, glowR, intArrayOf(withAlpha(accent, (110 * style.glow * (0.6f + 0.4f * level)).toInt()), withAlpha(accent, 0)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, glowR, p); p.shader = null
        // Rings: copies of the outline further out, fainter, a little out of phase.
        for (i in style.rings downTo 1) {
            blobPath(cx, cy, r * (1f + 0.07f * i), t + i * 0.35f, level, kick)
            stroke.strokeWidth = 3f; stroke.color = withAlpha(Color.WHITE, (150 / (i + 1f)).toInt())
            c.drawPath(path, stroke)
        }
        // Body: glossy dark glass, the cover inside, a bright rim and a highlight.
        blobPath(cx, cy, r, t, level, kick)
        p.color = Color.WHITE; p.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f, intArrayOf(blend(accent, Color.BLACK, 0.55f), Color.argb(255, 8, 6, 12)), null, Shader.TileMode.CLAMP)
        c.drawPath(path, p); p.shader = null
        coverSquare?.let {
            val ir = r * 0.62f
            c.save(); path.reset(); path.addCircle(cx, cy, ir, Path.Direction.CW); c.clipPath(path)
            rect.set(cx - ir, cy - ir, cx + ir, cy + ir); p.alpha = 235
            c.drawBitmap(it, null, rect, p); p.alpha = 255
            c.restore()
            blobPath(cx, cy, r, t, level, kick)
        }
        stroke.strokeWidth = 5f; stroke.color = withAlpha(Color.WHITE, 210); c.drawPath(path, stroke)
        p.color = Color.WHITE; p.shader = RadialGradient(cx - r * 0.38f, cy - r * 0.48f, r * 0.55f, intArrayOf(Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
        c.drawPath(path, p); p.shader = null
    }

    /** The orb outline: a circle pushed in and out by a few sine waves that speed up and deepen with the music. */
    private fun blobPath(cx: Float, cy: Float, r: Float, t: Float, level: Float, kick: Float) {
        path.reset()
        val depth = style.wobble * (0.35f + 0.65f * level + 0.5f * kick)
        val n = 144
        for (i in 0..n) {
            val a = i * 2 * PI.toFloat() / n
            var w = 0.6f * sin(style.lobes * a + t * 1.7f) + 0.4f * sin((style.lobes + 2) * a - t * 2.3f + 1f)
            // Sharper styles: narrow pointed spikes outward, shallow dips inward (not flat-topped teeth).
            if (style.sharpness > 1f) w = if (w > 0) w.pow(style.sharpness) * 1.4f else w * 0.3f
            val rr = r * (1f + depth * w)
            val x = cx + cos(a) * rr; val y = cy + sin(a) * rr
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    private fun drawParticles(c: Canvas, t: Float, level: Float, bass: Float) {
        for (pt in particles) {
            val y = ((pt[1] - t * 0.012f * pt[2]) % 1f + 1f) % 1f * VIDEO_H
            val x = pt[0] * VIDEO_W + sin(t * 0.5f + pt[3] * 6f) * 20f
            val a = (60 + 160 * level * pt[3]).toInt().coerceAtMost(255)
            if (style.mono && pt[3] > 0.75f) {
                // Little "+" sparkles, like the reference.
                stroke.strokeWidth = 2.5f; stroke.color = withAlpha(Color.WHITE, a); val s = 9f + 5f * bass
                c.drawLine(x - s, y, x + s, y, stroke); c.drawLine(x, y - s, x, y + s, stroke)
            } else {
                p.color = withAlpha(if (pt[3] > 0.5f) accent else Color.WHITE, a)
                c.drawCircle(x, y, 2f + 3.5f * pt[2] * (0.6f + bass), p)
            }
        }
    }

    private fun drawRibbons(c: Canvas, t: Float, bass: Float) {
        for (k in 0 until 3) {
            path.reset()
            val baseY = 520f + k * 470f
            for (i in 0..60) {
                val x = i * VIDEO_W / 60f
                val y = baseY + sin(x / 210f + t * (0.6f + k * 0.25f) + k) * (40f + 130f * bass) + sin(x / 97f - t * 1.3f) * 18f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke.strokeWidth = 3f + 2f * bass; stroke.color = withAlpha(if (k == 1) accent else Color.WHITE, (40 + 70 * bass).toInt())
            c.drawPath(path, stroke)
        }
    }

    private fun drawBoxes(c: Canvas, t: Float, level: Float) {
        for (b in boxes) {
            val x = b[0] * (VIDEO_W - b[2]); val y = 300f + b[1] * (VIDEO_H - 900f) + sin(t * 0.4f + b[3] * 5f) * 25f
            stroke.strokeWidth = 2f; stroke.color = withAlpha(Color.WHITE, (35 + 60 * level).toInt())
            c.drawRect(x, y, x + b[2], y + b[2] * 0.8f, stroke)
        }
    }

    private fun topLight(c: Canvas, level: Float) {
        p.color = Color.WHITE; p.shader = RadialGradient(VIDEO_W / 2f, -120f, 900f, intArrayOf(Color.argb((70 + 60 * level).toInt(), 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, VIDEO_W.toFloat(), 1000f, p); p.shader = null
    }

    // --- Glass cards ---

    /** Frosted panel: the softer background clipped to a rounded rectangle, a faint white wash, rim and top sheen. */
    private fun glass(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float) {
        rect.set(l, t, r, b)
        c.save(); path.reset(); path.addRoundRect(rect, radius, radius, Path.Direction.CW); c.clipPath(path)
        c.drawBitmap(glassBg, Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt()), rect, null)
        c.drawColor(Color.argb(28, 255, 255, 255))
        p.color = Color.WHITE; p.shader = LinearGradient(0f, t, 0f, t + (b - t) * 0.5f, Color.argb(40, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRect(rect, p); p.shader = null
        c.restore()
        stroke.strokeWidth = 2.5f; stroke.color = Color.argb(70, 255, 255, 255)
        c.drawRoundRect(rect, radius, radius, stroke)
    }

    private fun drawTitleCard(c: Canvas) {
        val l = 70f; val top = 150f; val r = VIDEO_W - 70f; val b = 370f
        glass(c, l, top, r, b, 56f)
        var textLeft = l + 48f
        coverSquare?.let {
            rect.set(l + 30f, top + 30f, l + 190f, top + 190f)
            c.save(); path.reset(); path.addRoundRect(rect, 30f, 30f, Path.Direction.CW); c.clipPath(path)
            c.drawBitmap(it, null, rect, null); c.restore()
            textLeft = l + 225f
        }
        val width = r - 40f - textLeft
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); text.textSize = 54f; text.color = Color.WHITE
        val t1 = TextUtils.ellipsize(title, text, width, TextUtils.TruncateAt.END).toString()
        c.drawText(t1, textLeft, top + (if (artist.isBlank()) 128f else 108f), text)
        if (artist.isNotBlank()) {
            text.typeface = Typeface.DEFAULT; text.textSize = 38f; text.color = Color.argb(185, 255, 255, 255)
            c.drawText(TextUtils.ellipsize(artist, text, width, TextUtils.TruncateAt.END).toString(), textLeft, top + 162f, text)
        }
    }

    private fun drawLyrics(c: Canvas, nowMs: Long) {
        val l = 70f; val top = 1250f; val r = VIDEO_W - 70f; val b = 1600f
        glass(c, l, top, r, b, 56f)
        val i = currentLine(lyrics, nowMs)
        val line = lyrics.getOrNull(i)?.text.orEmpty()
        val next = lyrics.getOrNull(i + 1)?.text.orEmpty()
        // New line fades and rises in over a quarter of a second.
        val since = if (i >= 0) nowMs - lyrics[i].timeMs else 1000L
        val k = (since / 250f).coerceIn(0f, 1f)
        val w = (r - l - 100f).toInt()
        c.save(); c.clipRect(l, top, r, b)
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); text.textSize = 60f; text.color = withAlpha(Color.WHITE, (255 * k).toInt())
        val cur = layout(line.ifBlank { "♪" }, w, 2)
        c.save(); c.translate(l + 50f, top + 60f + (1 - k) * 30f); cur.draw(c); c.restore()
        if (next.isNotBlank()) {
            text.typeface = Typeface.DEFAULT; text.textSize = 42f; text.color = Color.argb((110 * k).toInt(), 255, 255, 255)
            val nl = layout(next, w, 1)
            c.save(); c.translate(l + 50f, top + 80f + cur.height); nl.draw(c); c.restore()
        }
        c.restore()
    }

    private fun layout(s: String, width: Int, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, text, width).setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).build()

    private fun drawTimeBar(c: Canvas, nowMs: Long) {
        val l = 70f; val top = 1680f; val r = VIDEO_W - 70f; val b = 1800f
        glass(c, l, top, r, b, 60f)
        val frac = if (totalMs > 0) (nowMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); text.textSize = 36f; text.color = Color.WHITE
        val now = formatTime(nowMs); val total = formatTime(totalMs)
        val y = (top + b) / 2f
        c.drawText(now, l + 42f, y + 13f, text)
        val tw = text.measureText(total); c.drawText(total, r - 42f - tw, y + 13f, text)
        val x0 = l + 70f + text.measureText("00:00"); val x1 = r - 70f - tw
        p.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(x0, y - 6f, x1, y + 6f, 6f, 6f, p)
        val xf = x0 + (x1 - x0) * frac
        p.color = accent; c.drawRoundRect(x0, y - 6f, max(x0 + 12f, xf), y + 6f, 6f, 6f, p)
        p.color = Color.WHITE; c.drawCircle(xf, y, 15f, p)
    }
}

private fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

private fun blend(a: Int, b: Int, k: Float) = Color.rgb(
    (Color.red(a) * (1 - k) + Color.red(b) * k).toInt(), (Color.green(a) * (1 - k) + Color.green(b) * k).toInt(),
    (Color.blue(a) * (1 - k) + Color.blue(b) * k).toInt(),
)

private fun centerSquare(b: Bitmap): Bitmap {
    val s = min(b.width, b.height)
    return Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s)
}

/** The cover's most colourful common colour (a tiny copy is enough), made bright enough to read on dark glass. */
private fun vividColor(b: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(b, 24, 24, true)
    var best = Color.WHITE; var bestScore = 0f
    val hsv = FloatArray(3)
    for (y in 0 until 24) for (x in 0 until 24) {
        Color.colorToHSV(small.getPixel(x, y), hsv)
        val score = hsv[1] * hsv[2]
        if (score > bestScore) { bestScore = score; best = small.getPixel(x, y) }
    }
    if (bestScore < 0.15f) return Color.WHITE
    Color.colorToHSV(best, hsv); hsv[1] = hsv[1].coerceAtMost(0.75f); hsv[2] = max(hsv[2], 0.92f)
    return Color.HSVToColor(hsv)
}

/**
 * Full-frame background: the cover scaled to fill 9:16, blurred by shrinking to a few pixels and stretching back
 * (smaller [blurSteps] = blurrier), then darkened. No cover: a dark gradient.
 */
private fun background(cover: Bitmap?, mono: Boolean, blurSteps: Int, dim: Float): Bitmap {
    val out = Bitmap.createBitmap(VIDEO_W, VIDEO_H, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    if (cover == null) {
        val p = Paint().apply { shader = LinearGradient(0f, 0f, 0f, VIDEO_H.toFloat(), Color.rgb(34, 24, 52), Color.rgb(8, 6, 14), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, VIDEO_W.toFloat(), VIDEO_H.toFloat(), p)
        return out
    }
    // Shrink to a few pixels, then grow back in doubling steps: each step smooths the last, so no blocks show.
    // Crop the middle of the cover to 9:16 first, so it isn't stretched.
    val cw = min(cover.width, cover.height * VIDEO_W / VIDEO_H); val ch = min(cover.height, cover.width * VIDEO_H / VIDEO_W)
    val tall = Bitmap.createBitmap(cover, (cover.width - cw) / 2, (cover.height - ch) / 2, max(1, cw), max(1, ch))
    var img = Bitmap.createScaledBitmap(tall, max(2, VIDEO_W / blurSteps), max(2, VIDEO_H / blurSteps), true)
    while (img.width * 2 <= VIDEO_W / 2) img = Bitmap.createScaledBitmap(img, img.width * 2, img.height * 2, true)
    val cm = ColorMatrix().apply { setSaturation(if (mono) 0f else 1.15f) }
    cm.postConcat(ColorMatrix(floatArrayOf(dim, 0f, 0f, 0f, 0f, 0f, dim, 0f, 0f, 0f, 0f, 0f, dim, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
    val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
    // Fill: scale the small copy to cover the whole frame.
    val fill = BitmapShader(img, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val s = max(VIDEO_W.toFloat() / img.width, VIDEO_H.toFloat() / img.height)
    fill.setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate((VIDEO_W - img.width * s) / 2f, (VIDEO_H - img.height * s) / 2f) })
    p.shader = fill
    c.drawRect(0f, 0f, VIDEO_W.toFloat(), VIDEO_H.toFloat(), p)
    // Vignette so the edges fall off to black.
    val v = Paint().apply { shader = RadialGradient(VIDEO_W / 2f, VIDEO_H / 2f, VIDEO_H * 0.75f, intArrayOf(Color.TRANSPARENT, Color.argb(200, 0, 0, 0)), floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP) }
    c.drawRect(0f, 0f, VIDEO_W.toFloat(), VIDEO_H.toFloat(), v)
    return out
}
