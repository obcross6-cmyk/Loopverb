package com.loopverb.app

import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * A song shared as a link: where to get the audio (the original YouTube/TikTok link) plus the sender's name for it,
 * effects, cuts and curves. No audio in the link: the receiver's app downloads it, then applies everything.
 *
 * Link forms the app understands (pasted, shared to Loopverb, or tapped):
 *   loopverb://song/<token>            (opens the app directly where links are tappable)
 *   https://<any page>#lv=<token>      (a web page that forwards to the app; see docs/s in the repo)
 * <token> = key=value lines, deflated, base64url. Everything in it is treated as untrusted and checked.
 */
data class SharedSong(
    val source: String,
    val title: String,
    val artist: String = "",
    val origTitle: String = "",
    val origArtist: String = "",
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val pitchSemis: Float = 0f,
    val boostDb: Float = 0f,
    val bassDb: Float = 0f,
    val reverbWet: Float = 0f,
    val roomSize: Float = 0.5f,
    val muffle: Float = 0f,
    val pan8d: Float = 0f,
    val fadeMs: Int = 400,
    val cuts: String = "",
    val curves: String = "",
) {
    /** Short description for the "Shared song" dialog. */
    fun summary(): String {
        val fx = EffectPreset(name = "", speed = speed, pitchSemis = pitchSemis, boostDb = boostDb, bassDb = bassDb,
            reverbWet = reverbWet, roomSize = roomSize, muffle = muffle, pan8d = pan8d, fadeMs = fadeMs).summary()
        val extras = buildList {
            parseCuts(cuts).size.takeIf { it > 0 }?.let { add("$it cut${if (it == 1) "" else "s"}") }
            parseCurves(curves).keys.takeIf { it.isNotEmpty() }?.let { add("curves: " + it.joinToString { k -> k.label }) }
        }
        return (listOf(fx) + extras).filter { it != "No changes" || extras.isEmpty() }.joinToString(" · ")
    }
}

const val SHARE_SCHEME = "loopverb://song/"

/** Web page that forwards share links to the app (set once the GitHub Pages site exists; blank = scheme links only). */
const val SHARE_WEB_BASE = "https://obcross6-cmyk.github.io/Loopverb/s/"

fun Song.toShared() = SharedSong(
    source = sourceUrl, title = title, artist = artist, origTitle = origTitle, origArtist = origArtist, durationMs = durationMs,
    speed = speed, pitchSemis = pitchSemis, boostDb = boostDb, bassDb = bassDb, reverbWet = reverbWet, roomSize = roomSize,
    muffle = muffle, pan8d = pan8d, fadeMs = fadeMs, cuts = cuts, curves = curves,
)

/** The receiver's song after import: the sender's name, effects, cuts and curves on top of the downloaded file. */
fun Song.withShared(s: SharedSong) = copy(
    title = s.title.ifBlank { title }, artist = s.artist,
    origTitle = s.origTitle.ifBlank { origTitle }, origArtist = s.origArtist.ifBlank { origArtist },
    speed = s.speed, pitchSemis = s.pitchSemis, boostDb = s.boostDb, bassDb = s.bassDb, reverbWet = s.reverbWet,
    roomSize = s.roomSize, muffle = s.muffle, pan8d = s.pan8d, fadeMs = s.fadeMs, cuts = s.cuts, curves = s.curves,
)

fun shareLink(s: SharedSong): String = if (SHARE_WEB_BASE.isNotBlank()) "$SHARE_WEB_BASE#lv=${encodeShare(s)}" else SHARE_SCHEME + encodeShare(s)

/** Text for the share sheet. */
fun shareText(s: SharedSong) = "🎵 ${s.title} (with my Loopverb effects)\n${shareLink(s)}\n" +
    "Open it with Loopverb, or copy it into Loopverb's search box."

fun encodeShare(s: SharedSong): String {
    fun e(v: String) = URLEncoder.encode(v, "UTF-8")
    val text = listOf(
        "v" to "1", "s" to s.source, "t" to s.title, "a" to s.artist, "ot" to s.origTitle, "oa" to s.origArtist,
        "d" to s.durationMs.toString(), "sp" to s.speed.toString(), "pi" to s.pitchSemis.toString(), "bo" to s.boostDb.toString(),
        "ba" to s.bassDb.toString(), "re" to s.reverbWet.toString(), "ro" to s.roomSize.toString(), "mu" to s.muffle.toString(),
        "8d" to s.pan8d.toString(), "fa" to s.fadeMs.toString(), "cu" to s.cuts, "cv" to s.curves,
    ).filter { it.second.isNotEmpty() }.joinToString("\n") { "${it.first}=${e(it.second)}" }
    val deflater = Deflater(Deflater.BEST_COMPRESSION).apply { setInput(text.toByteArray()); finish() }
    val out = ByteArrayOutputStream(); val buf = ByteArray(1024)
    while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
    deflater.end()
    return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
}

/** Finds a share token in any text (a tapped link, a pasted message…). */
fun findShareToken(text: String?): String? {
    if (text == null) return null
    Regex("""loopverb://song/([A-Za-z0-9_-]{8,})""").find(text)?.let { return it.groupValues[1] }
    Regex("""https?://\S*#lv=([A-Za-z0-9_-]{8,})""").find(text)?.let { return it.groupValues[1] }
    return null
}

/** Decodes and checks a token. Null if it's broken, too big, or doesn't point at a web link. */
fun decodeShare(token: String): SharedSong? = runCatching {
    if (token.length > 20_000) return null
    val bytes = Base64.getUrlDecoder().decode(token)
    val inflater = Inflater().apply { setInput(bytes) }
    val out = ByteArrayOutputStream(); val buf = ByteArray(1024)
    while (!inflater.finished()) {
        val n = inflater.inflate(buf)
        if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
        out.write(buf, 0, n)
        if (out.size() > 64_000) return null // zip bomb guard
    }
    inflater.end()
    val m = out.toString("UTF-8").lines().mapNotNull { l ->
        val k = l.substringBefore('=', ""); if (k.isEmpty()) null else k to URLDecoder.decode(l.substringAfter('='), "UTF-8")
    }.toMap()
    if (m["v"] != "1") return null
    val source = m["s"]?.trim().orEmpty()
    if (!(source.startsWith("https://") || source.startsWith("http://")) || source.length > 500) return null
    fun f(k: String, def: Float, range: ClosedFloatingPointRange<Float>) = (m[k]?.toFloatOrNull() ?: def).coerceIn(range)
    SharedSong(
        source = source,
        title = m["t"].orEmpty().take(200),
        artist = m["a"].orEmpty().take(200),
        origTitle = m["ot"].orEmpty().take(200),
        origArtist = m["oa"].orEmpty().take(200),
        durationMs = (m["d"]?.toLongOrNull() ?: 0).coerceIn(0, 24 * 3600_000L),
        speed = f("sp", 1f, 0.5f..1.5f),
        pitchSemis = f("pi", 0f, -12f..12f),
        boostDb = f("bo", 0f, 0f..24f),
        bassDb = f("ba", 0f, 0f..24f),
        reverbWet = f("re", 0f, 0f..1f),
        roomSize = f("ro", 0.5f, 0f..1f),
        muffle = f("mu", 0f, 0f..1f),
        pan8d = f("8d", 0f, 0f..1f),
        fadeMs = (m["fa"]?.toIntOrNull() ?: 400).coerceIn(0, 3000),
        // Re-written through our own parsers, so anything malformed is dropped.
        cuts = formatCuts(parseCuts(m["cu"].orEmpty().take(4000))),
        curves = formatCurves(parseCurves(m["cv"].orEmpty().take(16_000))),
    )
}.getOrNull()
