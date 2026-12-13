package com.loopverb.app

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException

/** Downloads the audio of a YouTube/TikTok/Instagram link into filesDir/audio using yt-dlp. Call off the main thread. */
object Importer {
    private var ready = false

    private var initDone = false

    @Synchronized
    private fun ensureInit(context: Context) {
        if (initDone) return
        YoutubeDL.getInstance().init(context)
        // With the ffmpeg module in the app yt-dlp calls ffmpeg (e.g. m4a fixups), so its libraries must be unpacked.
        Exporter.ensureFfmpeg(context)
        initDone = true
    }

    @Synchronized
    private fun ensureReady(context: Context) {
        if (ready) return
        ensureInit(context)
        syncVersion(context)
        // The yt-dlp bundled in the library is usually too old for YouTube; an offline update failure is fine.
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(context) }.onFailure { Log.w("Importer", "yt-dlp update failed", it) }
        ready = true
    }

    /**
     * The library only updates when GitHub's newest tag differs from the version it saved, but the file it runs can be
     * older than that (seen on a phone: saved 2026.12.12, running 2025.11.12, so every update said "up to date" and
     * YouTube answered 403). Save the version that really runs so the next update fetches the new one.
     */
    private fun syncVersion(context: Context) {
        val real = runCatching { YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).apply { addOption("--version") }).out.trim() }
            .onFailure { Log.w("Importer", "yt-dlp --version failed", it) }.getOrNull()
        if (!real.isNullOrBlank() && real != YoutubeDL.getInstance().version(context))
            // The library's own prefs file and key (youtubedl_common.SharedPrefsHelper, not on our classpath).
            context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE).edit().putString("dlpVersion", real).commit()
    }

    /** Updates yt-dlp now (the "Update downloader" button). Returns a message for the user. Throws if offline. */
    @Synchronized
    fun update(context: Context): String {
        ensureInit(context)
        syncVersion(context)
        val result = YoutubeDL.getInstance().updateYoutubeDL(context)
        ready = true
        val version = YoutubeDL.getInstance().version(context).orEmpty()
        return when (result) {
            YoutubeDL.UpdateStatus.DONE -> "Downloader updated to $version"
            else -> "Downloader is up to date ($version)"
        }
    }

    /** [track]/[musicArtist] come from YouTube Music metadata when the video has it (best for lyrics), else blank. */
    class Result(
        val title: String, val artist: String, val audio: File, val thumbnail: File?,
        val track: String, val musicArtist: String, val durationMs: Long,
    )

    /** The yt-dlp run in progress, so [cancel] can stop it. */
    @Volatile private var running: String? = null

    /** Stops the import in progress; its [download] then throws [YoutubeDL.CanceledException]. */
    fun cancel() { running?.let { runCatching { YoutubeDL.getInstance().destroyProcessById(it) } } }

    fun download(context: Context, url: String, onProgress: (Float) -> Unit): Result {
        ensureReady(context)
        val dir = File(context.filesDir, "audio").apply { mkdirs() }
        val covers = File(context.filesDir, "covers").apply { mkdirs() }
        val name = System.currentTimeMillis().toString()
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--socket-timeout", "30") // a stalled connection fails with a reason instead of hanging forever
            // shortcut: no ffmpeg, so TikTok (no audio-only stream) saves the mp4; ExoPlayer plays its audio. Add the ffmpeg module if files must be pure audio.
            addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
            addOption("-o", "${dir.absolutePath}/$name.%(ext)s")
            addOption("--write-thumbnail") // default cover; saved as-is (webp/jpg), Coil shows both
            addOption("-o", "thumbnail:${covers.absolutePath}/$name.%(ext)s")
            // One tab-separated line: title, uploader, music track, music artist, length in seconds ("NA" when missing), and the
            // caption as a JSON string (one line, tabs escaped; Instagram titles are just "Video by <user>", niceTitle uses it).
            addOption("--print", "after_move:%(title)s\t%(uploader)s\t%(track)s\t%(artist)s\t%(duration)s\t%(description)j")
            addOption("--no-simulate")
        }
        running = name
        val response = try { YoutubeDL.getInstance().execute(request, name) { progress, _, _ -> onProgress(progress) } } finally { running = null }
        val file = dir.listFiles { f -> f.name.startsWith("$name.") && !f.name.endsWith(".part") }?.firstOrNull()
            ?: throw IOException("No audio file was saved. ${response.err.takeLast(300)}")
        val thumbnail = covers.listFiles { f -> f.name.startsWith("$name.") }?.firstOrNull()
        val f = response.out.trim().lines().lastOrNull().orEmpty().split('\t').map { it.trim().takeUnless { v -> v == "NA" }.orEmpty() }
        val caption = f.getOrNull(5)?.let { runCatching { org.json.JSONArray("[$it]").optString(0) }.getOrNull() }.orEmpty().take(500)
        val title = niceTitle(f.getOrNull(0).orEmpty(), caption).ifBlank { url }
        val durationMs = ((f.getOrNull(4)?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        return Result(title, f.getOrNull(1).orEmpty(), file, thumbnail, f.getOrNull(2).orEmpty(), f.getOrNull(3).orEmpty(), durationMs)
    }
}
