package com.loopverb.app

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.pow

/** Saves songs as MP3 into Downloads/Loopverb, as-is or with their effects baked in. Call off the main thread. */
object Exporter {
    /** Where the last [save] put its file (Android 10+), for sharing it. */
    @Volatile var lastSavedUri: android.net.Uri? = null

    private var ready = false

    /** Unpacks ffmpeg's libraries (also needed by yt-dlp once the ffmpeg module is in the app). */
    @Synchronized
    fun ensureFfmpeg(context: Context) {
        if (ready) return
        // ffmpeg links against libc++_shared.so from the python package, which only YoutubeDL.init unpacks
        // (a fresh install that hasn't imported anything yet failed with "libc++_shared.so not found").
        com.yausername.youtubedl_android.YoutubeDL.getInstance().init(context)
        FFmpeg.getInstance().init(context)
        ready = true
    }

    /**
     * Exports [song]. [fx] null = original audio; otherwise the song with the effects to bake in
     * (its own, or a playlist preset applied with [EffectPreset.applyTo]). Returns where it was saved.
     */
    fun export(context: Context, song: Song, fx: Song?, normDb: Float = 0f): String {
        ensureFfmpeg(context)
        val tmp = File(context.cacheDir, "export-${System.nanoTime()}.mp3")
        try {
            val cover = song.coverPath?.let(::File)?.takeIf { it.exists() }
            // A cover that ffmpeg can't read must not lose the song: retry without it.
            var result = run(context, ffmpegArgs(song, fx, cover, tmp, normDb))
            if (!result.first && cover != null) result = run(context, ffmpegArgs(song, fx, null, tmp, normDb))
            if (!result.first) throw IOException(result.second.takeLast(400))
            val name = fileName(song.title, withEffects = fx != null)
            return save(context, tmp, name)
        } finally {
            tmp.delete()
        }
    }

    /** Integrated loudness of [path] in LUFS (ffmpeg ebur128), or null if it couldn't be measured. */
    fun measureLufs(context: Context, path: String): Float? {
        ensureFfmpeg(context)
        val (ok, log) = run(context, listOf("-hide_banner", "-nostats", "-i", path, "-map", "0:a:0", "-af", "ebur128=framelog=quiet", "-f", "null", "-"))
        return if (ok) parseIntegratedLufs(log) else null
    }

    /** (exit code was 0, combined output). */
    internal fun run(context: Context, args: List<String>): Pair<Boolean, String> {
        val bin = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val process = ProcessBuilder(listOf(bin.absolutePath) + args).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = listOf("ffmpeg", "python").joinToString(":") { File(packages, "$it/usr/lib").absolutePath }
        }.start()
        val log = process.inputStream.bufferedReader().readText()
        return (process.waitFor() == 0) to log
    }

    private fun ffmpegArgs(song: Song, fx: Song?, cover: File?, out: File, normDb: Float) = buildList {
        addAll(listOf("-y", "-hide_banner", "-nostats", "-i", song.filePath))
        if (cover != null) addAll(listOf("-i", cover.absolutePath))
        addAll(listOf("-map", "0:a:0"))
        if (cover != null) addAll(listOf("-map", "1:0", "-c:v", "mjpeg", "-disposition:v", "attached_pic"))
        if (fx != null) addAll(listOf("-af", effectsFilter(fx, normDb)))
        addAll(listOf("-c:a", "libmp3lame", "-q:a", "2", "-id3v2_version", "3"))
        addAll(listOf("-metadata", "title=${song.title}"))
        if (song.artist.isNotBlank()) addAll(listOf("-metadata", "artist=${song.artist}"))
        add(out.absolutePath)
    }

    /** Copies [file] to Downloads/Loopverb (or Movies/Loopverb for videos). Returns where it went. */
    internal fun save(context: Context, file: File, name: String, video: Boolean = false): String {
        val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS
        if (Build.VERSION.SDK_INT < 29) {
            // shortcut: Android 8–9 would need a storage permission for the public folder; save in the app's own folder instead.
            val dest = File(context.getExternalFilesDir(folder), name)
            file.copyTo(dest, overwrite = true)
            return dest.absolutePath
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Loopverb")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw IOException("Couldn't create the file in $folder")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: throw IOException("Couldn't write to Downloads")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        lastSavedUri = uri
        return "$folder/Loopverb/$name"
    }
}

/** Safe file name: "Title.mp3" or "Title (effects).mp3". Android adds " (1)" if it already exists. */
fun fileName(title: String, withEffects: Boolean): String {
    val clean = title.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().take(100).ifBlank { "Song" }
    return clean + (if (withEffects) " (effects)" else "") + ".mp3"
}

/**
 * ffmpeg version of the live effects. Close, not identical: ffmpeg has no Freeverb (echoes stand in),
 * and 8D uses apulsator. Order matches playback: cuts, then the DSP chain, then speed/pitch.
 */
fun effectsFilter(fxIn: Song, normDb: Float = 0f): String {
    fun f(v: Double) = String.format(Locale.ROOT, "%.3f", v)
    val chain = mutableListOf<String>()
    val curves = parseCurves(fxIn.curves)
    val dur = fxIn.durationMs
    // Curves other than volume can't follow time in ffmpeg here: bake them in at their average.
    val fx = fxIn.copy(
        bassDb = curves[CurveTarget.BASS]?.average(dur) ?: fxIn.bassDb,
        reverbWet = curves[CurveTarget.REVERB]?.average(dur) ?: fxIn.reverbWet,
        muffle = curves[CurveTarget.MUFFLE]?.average(dur) ?: fxIn.muffle,
        pan8d = curves[CurveTarget.PAN8D]?.average(dur) ?: fxIn.pan8d,
    )
    // Volume curve: first in the chain, where t is still song time (before cuts re-time the audio).
    val volumeCurve = curves[CurveTarget.BOOST]
    if (volumeCurve != null) chain += "volume=eval=frame:volume='pow(10,(${curveExpr(volumeCurve)}+${f(normDb.toDouble())})/20)'"
    val cuts = parseCuts(fx.cuts)
    if (cuts.isNotEmpty()) {
        // shortcut: parts are dropped with a hard join, no fade at the join like live playback.
        chain += "aselect='not(" + cuts.joinToString("+") { "between(t,${f(it.first / 1000.0)},${f(it.last / 1000.0)})" } + ")'"
        chain += "asetpts=N/SR/TB"
    }
    chain += "aresample=44100" // known rate for asetrate below
    if (fx.bassDb > 0f) chain += "bass=g=${f(fx.bassDb.toDouble())}:f=100"
    if (fx.muffle > 0f) chain += "lowpass=f=${f(20000.0 * (250.0 / 20000.0).pow(fx.muffle.toDouble()))}"
    if (fx.pan8d > 0f) chain += "apulsator=hz=0.125:amount=${f(fx.pan8d.toDouble())}"
    if (fx.reverbWet > 0f) {
        val room = 0.5 + fx.roomSize
        val delays = listOf(50, 83, 121, 167).joinToString("|") { f(it * room) }
        val decays = listOf(0.5, 0.4, 0.3, 0.25).joinToString("|") { f((it * fx.reverbWet * (0.6 + 0.6 * fx.roomSize)).coerceAtMost(0.9)) }
        chain += "aecho=1:${f(1.0 - fx.reverbWet * 0.4)}:$delays:$decays"
    }
    val gainDb = if (volumeCurve != null) 0f else fx.boostDb + normDb
    if (gainDb != 0f) chain += "volume=${f(gainDb.toDouble())}dB"
    if (fx.boostDb > 0f || fx.bassDb > 0f || fx.reverbWet > 0f) chain += "asoftclip=type=tanh"
    val speed = fx.speed.toDouble().coerceIn(0.25, 2.0)
    val pitch = speed * 2.0.pow(fx.pitchSemis.toDouble().coerceIn(-12.0, 12.0) / 12.0)
    if (pitch != 1.0) chain += listOf("asetrate=${f(44100 * pitch)}", "aresample=44100")
    val tempo = speed / pitch // pitch semitones only: 0.5..2, inside atempo's range
    if (tempo != 1.0) chain += "atempo=${f(tempo)}"
    return chain.joinToString(",")
}

/** The "I: -9.3 LUFS" figure from ffmpeg's ebur128 summary (the last one printed). */
fun parseIntegratedLufs(log: String): Float? =
    Regex("""I:\s+(-?\d+(?:\.\d+)?)\s+LUFS""").findAll(log).lastOrNull()?.groupValues?.get(1)?.toFloatOrNull()

/** Loudness target for "even out volume" (what streaming apps use). */
const val TARGET_LUFS = -14f

/** Gain that brings a song measured at [lufs] to [TARGET_LUFS]. Boosting is capped at +6 dB (soft clip handles the rest). */
fun normGainDb(lufs: Float?): Float = if (lufs == null || lufs.isNaN() || lufs < -70f) 0f else (TARGET_LUFS - lufs).coerceIn(-12f, 6f)

/** ffmpeg expression for a curve over t (seconds): straight lines between points (smooth curves are approximated). */
fun curveExpr(c: Curve): String {
    fun f(v: Double) = String.format(Locale.ROOT, "%.3f", v)
    val p = c.points
    if (p.size == 1) return f(p[0].value.toDouble())
    var expr = f(p.last().value.toDouble())
    for (k in p.size - 2 downTo 0) {
        val t0 = p[k].timeMs / 1000.0; val t1 = p[k + 1].timeMs / 1000.0
        val v0 = p[k].value.toDouble(); val v1 = p[k + 1].value.toDouble()
        val seg = if (t1 > t0) "${f(v0)}+(${f(v1 - v0)})*(t-${f(t0)})/${f(t1 - t0)}" else f(v1)
        expr = "if(lt(t,${f(t1)}),$seg,$expr)"
    }
    return "if(lt(t,${f(p[0].timeMs / 1000.0)}),${f(p[0].value.toDouble())},$expr)"
}
