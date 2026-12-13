package com.loopverb.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * Background work per song, one song at a time: fill in original name/length for old imports, measure loudness,
 * fetch lyrics. Everything is stored in the database, so it all works offline afterwards.
 */
class LibraryJobs(
    private val context: Context,
    private val dao: SongDao,
    private val scope: CoroutineScope,
    /** Called after a song's loudness is measured (to re-apply it if that song is playing). */
    private val onLoudness: (Long) -> Unit,
) {
    private val mutex = Mutex()

    /** Process [ids], or every song when null. Only does what each song still needs. */
    fun process(ids: List<Long>? = null) = scope.launch(Dispatchers.IO) {
        mutex.withLock {
            var online = true
            val songs = dao.allNow().filter { ids == null || it.id in ids }
            for (s in songs) {
                val song = backfill(s)
                if (song.coverChecked == 0) cropCover(song)
                if (song.loudnessLufs == null) measure(song)
                if (online && needsLyrics(song)) online = fetchAndStore(song, null, null)
            }
        }
    }

    /** "Find lyrics" with the user's own track/artist (or the stored ones when blank). */
    fun searchNow(songId: Long, track: String?, artist: String?) = scope.launch(Dispatchers.IO) {
        mutex.withLock { dao.byId(songId)?.let { fetchAndStore(backfill(it), track, artist) } }
    }

    private fun needsLyrics(s: Song) = when (s.lyricsState) {
        LyricsState.NOT_TRIED -> true
        // LRCLIB adds missing lyrics over time: try again after a week.
        LyricsState.NONE -> System.currentTimeMillis() - s.lyricsCheckedAt > 7L * 24 * 3600 * 1000
        else -> false
    }

    /** Songs imported before v5 have no original name/length: take today's name and read the file's length. */
    private suspend fun backfill(s: Song): Song {
        if (s.origTitle.isNotBlank() && s.durationMs > 0) return s
        val dur = if (s.durationMs > 0) s.durationMs else runCatching {
            val r = MediaMetadataRetriever() // not AutoCloseable before Android 10
            try {
                r.setDataSource(s.filePath)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally { r.release() }
        }.getOrDefault(0L)
        dao.backfillOriginal(s.id, s.title, s.artist, dur)
        return dao.byId(s.id) ?: s
    }

    /**
     * Imported thumbnails often have black bars baked in (4:3 frame around a 16:9 video). Crop them once.
     * Covers the user picked themselves ("<id>-<time>.img") are left as they are.
     */
    private suspend fun cropCover(s: Song) {
        val path = s.coverPath
        val file = path?.let(::File)
        val imported = file != null && Regex("""^\d+\.\w+$""").matches(file.name)
        if (file == null || !imported || !file.isFile) { dao.setCheckedCover(s.id, path); return }
        val out = runCatching {
            val bmp = BitmapFactory.decodeFile(file.path) ?: return@runCatching null
            val w = bmp.width; val h = bmp.height
            val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            val lum = IntArray(w * h) { val c = px[it]; ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000 }
            val box = letterboxCrop(lum, w, h) ?: return@runCatching null
            val cropped = Bitmap.createBitmap(bmp, box.left, box.top, box.width, box.height)
            val dest = File(file.parentFile, file.nameWithoutExtension + "-c.jpg")
            dest.outputStream().use { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            dest
        }.getOrNull()
        if (out != null) { dao.setCheckedCover(s.id, out.path); file.delete() } else dao.setCheckedCover(s.id, path)
    }

    private suspend fun measure(s: Song) {
        val lufs = runCatching { Exporter.measureLufs(context, s.filePath) }.getOrNull() ?: return
        dao.setLoudness(s.id, lufs)
        onLoudness(s.id)
    }

    /** Returns false if the network failed (caller stops asking for more lyrics this round). */
    private suspend fun fetchAndStore(s: Song, track: String?, artist: String?): Boolean {
        val durationSec = (s.durationMs / 1000.0)
        val queries = if (!track.isNullOrBlank()) listOf(track.trim() to artist.orEmpty().trim())
        else (lyricQueries(s.origTitle, s.origArtist) + lyricQueries(s.title, s.artist)).distinct()
        try {
            var hit: LyricsHit? = null
            // 1. Exact lookups (LRCLIB matches length within ±2 s).
            for ((t, a) in queries) {
                if (a.isBlank()) continue // /api/get needs an artist
                hit = LyricsClient.get(t, a, Math.round(durationSec).toInt())
                if (hit != null) break
                delay(350)
            }
            // 2. Free search, keep the closest length.
            if (hit == null) {
                for ((t, a) in queries.take(2)) {
                    hit = pickBest(LyricsClient.search("$a $t".trim()), durationSec)
                    if (hit != null) break
                    delay(350)
                }
            }
            // 3. Slowed / sped-up edits, or the user's own words: accept the original song and stretch its timing.
            var stretch = 1.0
            if (hit == null && (isEdit(s.origTitle) || isEdit(s.title) || !track.isNullOrBlank())) {
                for ((t, a) in queries.take(3)) {
                    hit = pickForEdit(LyricsClient.search("$a $t".trim()), durationSec)
                    if (hit != null) break
                    delay(350)
                }
                if (hit != null && hit.durationSec > 0 && durationSec > 0 && kotlin.math.abs(hit.durationSec - durationSec) > 3) {
                    stretch = durationSec / hit.durationSec
                }
            }
            val now = System.currentTimeMillis()
            when {
                hit == null -> dao.setLyrics(s.id, null, null, LyricsState.NONE, now)
                hit.instrumental -> dao.setLyrics(s.id, null, null, LyricsState.INSTRUMENTAL, now)
                else -> dao.setLyrics(s.id, if (stretch != 1.0) stretchLrc(hit.synced, stretch) else hit.synced, hit.plain, LyricsState.FOUND, now)
            }
            delay(350)
            return true
        } catch (e: IOException) {
            Log.i("LibraryJobs", "lyrics offline/failed for ${s.id}: ${e.message}")
            return false // offline: leave it NOT_TRIED, retried next time
        } catch (e: Exception) {
            Log.w("LibraryJobs", "lyrics error for ${s.id}", e)
            return true
        }
    }
}
