package com.loopverb.app

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession
import java.io.File

/** Queue item for a song. mediaId = song id; a playlist's preset travels in the metadata extras. */
fun Song.toMediaItem(presetId: Long? = null, browseId: String? = null): MediaItem = MediaItem.Builder()
    .setMediaId(browseId ?: id.toString())
    .setUri(Uri.fromFile(File(filePath)))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifBlank { null })
            .setArtworkUri(coverPath?.let { CoverProvider.uri(it) }) // content://, so Android Auto (another app) can load it
            .setIsBrowsable(false).setIsPlayable(true)
            .setExtras(presetId?.let { Bundle().apply { putLong(PRESET_EXTRA, it) } })
            .build()
    )
    .build()

/** Saved queue: "index|positionMs|song:preset,song:preset,..." (preset 0 = none). */
fun encodeQueue(items: List<Pair<Long, Long>>, index: Int, positionMs: Long) =
    "$index|${positionMs.coerceAtLeast(0)}|" + items.joinToString(",") { "${it.first}:${it.second}" }

data class SavedQueue(val items: List<Pair<Long, Long>>, val index: Int, val positionMs: Long)

fun decodeQueue(s: String): SavedQueue? {
    val parts = s.split('|')
    if (parts.size != 3) return null
    val items = parts[2].split(',').mapNotNull { e ->
        val (a, b) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val id = a.toLongOrNull() ?: return@mapNotNull null
        id to (b.toLongOrNull() ?: 0L)
    }
    if (items.isEmpty()) return null
    val index = parts[0].toIntOrNull()?.coerceIn(0, items.lastIndex) ?: 0
    return SavedQueue(items, index, parts[1].toLongOrNull()?.coerceAtLeast(0) ?: 0L)
}

/**
 * Android Auto's view of the library: Songs and Playlists. Browse IDs: "s:<song>", "p:<playlist>",
 * "pe:<playlist>:<song>". Queue items always use the plain song id, like the app does.
 */
object AutoLibrary {
    const val SONGS = "songs"
    const val PLAYLISTS = "playlists"
    /** Auto asks for "recently played" when the car starts; its one child resumes the last queue. */
    const val RECENT = "recent"
    private const val RESUME = "resume"

    private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).build()).build()

    private suspend fun songsNewestFirst(c: Context) = LoopverbDb.get(c).songs().allNow().sortedByDescending { it.addedAt }

    suspend fun children(c: Context, parent: String): List<MediaItem> {
        val db = LoopverbDb.get(c)
        return when {
            parent == PlaybackService.ROOT -> listOf(folder(SONGS, "Songs"), folder(PLAYLISTS, "Playlists"))
            parent == RECENT -> resumeQueue(c)?.let { q ->
                val cur = q.mediaItems[q.startIndex]
                listOf(cur.buildUpon().setMediaId(RESUME).build())
            }.orEmpty()
            parent == SONGS -> songsNewestFirst(c).map { it.toMediaItem(browseId = "s:${it.id}") }
            parent == PLAYLISTS -> db.playlists().allNow().map { folder("p:${it.id}", it.name) }
            parent.startsWith("p:") -> {
                val pid = parent.removePrefix("p:").toLongOrNull() ?: return emptyList()
                db.playlists().entriesNow(pid).map { it.song.toMediaItem(it.presetId, browseId = "pe:$pid:${it.song.id}") }
            }
            else -> emptyList()
        }
    }

    suspend fun item(c: Context, id: String): MediaItem? = when (id) {
        SONGS -> folder(SONGS, "Songs")
        PLAYLISTS -> folder(PLAYLISTS, "Playlists")
        else -> resolveOrNull(c, MediaItem.Builder().setMediaId(id).build())
    }

    /** A queue-ready item (with its file) for any of our IDs; unknown ones are returned unchanged. */
    suspend fun resolve(c: Context, item: MediaItem): MediaItem = resolveOrNull(c, item) ?: item

    private suspend fun resolveOrNull(c: Context, item: MediaItem): MediaItem? {
        if (item.localConfiguration != null) return item // already complete (sent by the app)
        val db = LoopverbDb.get(c)
        val id = item.mediaId
        return when {
            id.startsWith("s:") -> id.removePrefix("s:").toLongOrNull()?.let { db.songs().byId(it) }?.toMediaItem()
            id.startsWith("pe:") -> {
                val (pid, sid) = id.removePrefix("pe:").split(':').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return null
                db.playlists().entriesNow(pid).find { it.song.id == sid }?.let { it.song.toMediaItem(it.presetId) }
            }
            else -> id.toLongOrNull()?.let { db.songs().byId(it) }?.toMediaItem(item.mediaMetadata.extras?.getLong(PRESET_EXTRA, 0L)?.takeIf { it > 0 })
        }
    }

    /**
     * The last queue (songs that still exist), or else every song from the newest, so "play" in the car always
     * starts something. Null only when the library is empty.
     */
    suspend fun resumeQueue(c: Context): MediaSession.MediaItemsWithStartPosition? {
        val db = LoopverbDb.get(c)
        decodeQueue(Settings.lastQueue(c))?.let { q ->
            val cur = q.items[q.index].first
            val items = q.items.mapNotNull { (id, preset) -> db.songs().byId(id)?.toMediaItem(preset.takeIf { it > 0 }) }
            val at = items.indexOfFirst { it.mediaId == cur.toString() }
            if (items.isNotEmpty()) return MediaSession.MediaItemsWithStartPosition(items, at.coerceAtLeast(0), if (at >= 0) q.positionMs else 0L)
        }
        val songs = songsNewestFirst(c).takeIf { it.isNotEmpty() } ?: return null
        return MediaSession.MediaItemsWithStartPosition(songs.map { it.toMediaItem() }, 0, 0L)
    }

    /** One song picked in Auto → its whole folder queued from that song. Anything else: resolved as given. */
    suspend fun expand(c: Context, items: List<MediaItem>, startIndex: Int, startPositionMs: Long): MediaSession.MediaItemsWithStartPosition {
        val single = items.singleOrNull()?.mediaId
        if (single == RESUME) resumeQueue(c)?.let { return it }
        if (single != null && single.startsWith("s:")) {
            val songs = songsNewestFirst(c)
            val at = songs.indexOfFirst { "s:${it.id}" == single }.coerceAtLeast(0)
            return MediaSession.MediaItemsWithStartPosition(songs.map { it.toMediaItem() }, at, startPositionMs)
        }
        if (single != null && single.startsWith("pe:")) {
            val pid = single.removePrefix("pe:").substringBefore(':').toLongOrNull()
            if (pid != null) {
                val entries = LoopverbDb.get(c).playlists().entriesNow(pid)
                val at = entries.indexOfFirst { "pe:$pid:${it.song.id}" == single }.coerceAtLeast(0)
                return MediaSession.MediaItemsWithStartPosition(entries.map { it.song.toMediaItem(it.presetId) }, at, startPositionMs)
            }
        }
        return MediaSession.MediaItemsWithStartPosition(items.map { resolve(c, it) }, startIndex, startPositionMs)
    }
}
