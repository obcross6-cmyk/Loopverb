package com.loopverb.app

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity
data class Song(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val artist: String = "",
    val sourceUrl: String,
    val filePath: String,
    val coverPath: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    // Effect settings, saved per song.
    val speed: Float = 1f,
    val boostDb: Float = 0f,
    val bassDb: Float = 0f,
    val reverbWet: Float = 0f,
    val roomSize: Float = 0.5f,
    val fadeMs: Int = 400,
    // Added in schema v2 (defaults let the auto-migration fill old rows).
    @ColumnInfo(defaultValue = "0") val pitchSemis: Float = 0f,
    @ColumnInfo(defaultValue = "0") val muffle: Float = 0f,
    @ColumnInfo(defaultValue = "0") val pan8d: Float = 0f,
    /** Parts to skip, "startMs-endMs;startMs-endMs". See Cuts.kt. */
    @ColumnInfo(defaultValue = "") val cuts: String = "",
    // v5: what the song was called when imported (kept when renamed), so lyrics lookups still work.
    @ColumnInfo(defaultValue = "") val origTitle: String = "",
    @ColumnInfo(defaultValue = "") val origArtist: String = "",
    /** Length of the audio file (not affected by speed). 0 = not known yet. */
    @ColumnInfo(defaultValue = "0") val durationMs: Long = 0,
    // v5 lyrics cache, so lyrics work offline. Written only via SongDao.setLyrics.
    @ColumnInfo(defaultValue = "NULL") val lyricsSynced: String? = null,
    @ColumnInfo(defaultValue = "NULL") val lyricsPlain: String? = null,
    /** See LyricsState. */
    @ColumnInfo(defaultValue = "0") val lyricsState: Int = LyricsState.NOT_TRIED,
    @ColumnInfo(defaultValue = "0") val lyricsCheckedAt: Long = 0,
    /** v5: measured loudness (LUFS) for "even out volume"; null = not measured yet. Written only via SongDao.setLoudness. */
    @ColumnInfo(defaultValue = "NULL") val loudnessLufs: Float? = null,
    /** v6: effect curves over the song's timeline (Curves.kt format). Written only via SongDao.setCurves. */
    @ColumnInfo(defaultValue = "") val curves: String = "",
    /** v6: 1 = the imported cover was checked for letterbox bars (and cropped if it had them). */
    @ColumnInfo(defaultValue = "0") val coverChecked: Int = 0,
)

object LyricsState {
    const val NOT_TRIED = 0
    const val FOUND = 1
    const val NONE = 2
    const val INSTRUMENTAL = 3
}

@Entity
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** v4: "Download all" saves songs with their effects (entry preset or song's own) instead of the original audio. */
    @ColumnInfo(defaultValue = "0") val downloadWithEffects: Boolean = false,
)

/** A song's place in a playlist. Deleting the song or the playlist removes the row. */
@Entity(
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(entity = Playlist::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("songId")],
)
data class PlaylistSong(
    val playlistId: Long,
    val songId: Long,
    val position: Int,
    /** v3: preset this playlist plays the song with; null = the song's own effects. A deleted preset is cleared in PresetDao. */
    @ColumnInfo(defaultValue = "NULL") val presetId: Long? = null,
)

/** v3: a saved set of effects. songId null = for every song; set = only shown for that song (deleted with it). Cuts are never part of a preset. */
@Entity(
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("songId")],
)
data class EffectPreset(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String = "",
    val songId: Long? = null,
    val speed: Float = 1f,
    val pitchSemis: Float = 0f,
    val boostDb: Float = 0f,
    val bassDb: Float = 0f,
    val reverbWet: Float = 0f,
    val roomSize: Float = 0.5f,
    val muffle: Float = 0f,
    val pan8d: Float = 0f,
    val fadeMs: Int = 400,
)

/** A song as it sits in a playlist, with the preset chosen for it there. */
data class PlaylistEntry(@Embedded val song: Song, val presetId: Long?)

@Dao
interface SongDao {
    @Query("SELECT * FROM Song ORDER BY addedAt DESC")
    fun all(): Flow<List<Song>>

    @Query("SELECT * FROM Song WHERE id = :id")
    suspend fun byId(id: Long): Song?

    @Query("SELECT * FROM Song")
    suspend fun allNow(): List<Song>

    @Insert suspend fun insert(song: Song): Long
    @Delete suspend fun delete(song: Song)

    // Each screen writes only its own columns, so a stale copy (e.g. an open Effects sheet)
    // can't overwrite lyrics or loudness fetched in the background, or vice versa.
    @Query("UPDATE Song SET title = :title, artist = :artist, coverPath = :coverPath, origTitle = :origTitle, origArtist = :origArtist WHERE id = :id")
    suspend fun setInfo(id: Long, title: String, artist: String, coverPath: String?, origTitle: String, origArtist: String)

    @Query(
        "UPDATE Song SET speed = :speed, pitchSemis = :pitchSemis, boostDb = :boostDb, bassDb = :bassDb, reverbWet = :reverbWet, " +
            "roomSize = :roomSize, muffle = :muffle, pan8d = :pan8d, fadeMs = :fadeMs, cuts = :cuts WHERE id = :id"
    )
    suspend fun setEffects(
        id: Long, speed: Float, pitchSemis: Float, boostDb: Float, bassDb: Float, reverbWet: Float,
        roomSize: Float, muffle: Float, pan8d: Float, fadeMs: Int, cuts: String,
    )

    @Query("UPDATE Song SET lyricsSynced = :synced, lyricsPlain = :plain, lyricsState = :state, lyricsCheckedAt = :checkedAt WHERE id = :id")
    suspend fun setLyrics(id: Long, synced: String?, plain: String?, state: Int, checkedAt: Long)

    @Query("UPDATE Song SET curves = :curves WHERE id = :id")
    suspend fun setCurves(id: Long, curves: String)

    @Query("UPDATE Song SET coverPath = :coverPath, coverChecked = 1 WHERE id = :id")
    suspend fun setCheckedCover(id: Long, coverPath: String?)

    @Query("SELECT * FROM Song WHERE sourceUrl = :url LIMIT 1")
    suspend fun bySource(url: String): Song?

    @Query("UPDATE Song SET loudnessLufs = :lufs WHERE id = :id")
    suspend fun setLoudness(id: Long, lufs: Float)

    /** Fills original title/artist/length for songs imported before v5 (only where still blank). */
    @Query("UPDATE Song SET origTitle = CASE WHEN origTitle = '' THEN :title ELSE origTitle END, origArtist = CASE WHEN origArtist = '' THEN :artist ELSE origArtist END, durationMs = CASE WHEN durationMs = 0 THEN :durationMs ELSE durationMs END WHERE id = :id")
    suspend fun backfillOriginal(id: Long, title: String, artist: String, durationMs: Long)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM Playlist ORDER BY createdAt DESC")
    fun all(): Flow<List<Playlist>>

    @Query(
        "SELECT Song.* FROM Song JOIN PlaylistSong ON Song.id = PlaylistSong.songId " +
            "WHERE PlaylistSong.playlistId = :playlistId ORDER BY PlaylistSong.position"
    )
    fun songs(playlistId: Long): Flow<List<Song>>

    @Query(
        "SELECT Song.*, PlaylistSong.presetId AS presetId FROM Song JOIN PlaylistSong ON Song.id = PlaylistSong.songId " +
            "WHERE PlaylistSong.playlistId = :playlistId ORDER BY PlaylistSong.position"
    )
    fun entries(playlistId: Long): Flow<List<PlaylistEntry>>

    @Query(
        "SELECT Song.*, PlaylistSong.presetId AS presetId FROM Song JOIN PlaylistSong ON Song.id = PlaylistSong.songId " +
            "WHERE PlaylistSong.playlistId = :playlistId ORDER BY PlaylistSong.position"
    )
    suspend fun entriesNow(playlistId: Long): List<PlaylistEntry>

    @Query("SELECT * FROM Playlist ORDER BY createdAt DESC")
    suspend fun allNow(): List<Playlist>

    @Query("UPDATE PlaylistSong SET presetId = :presetId WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun setPreset(playlistId: Long, songId: Long, presetId: Long?)

    @Insert suspend fun insert(playlist: Playlist): Long
    @Update suspend fun update(playlist: Playlist)
    @Delete suspend fun delete(playlist: Playlist)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM PlaylistSong WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE) // already in the playlist: leave it
    suspend fun addSong(entry: PlaylistSong)

    @Query("DELETE FROM PlaylistSong WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSong(playlistId: Long, songId: Long)

    @Query("UPDATE PlaylistSong SET position = :position WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun setPosition(playlistId: Long, songId: Long, position: Int)

    @Transaction
    suspend fun reorder(playlistId: Long, songIds: List<Long>) {
        songIds.forEachIndexed { i, id -> setPosition(playlistId, id, i) }
    }
}

@Dao
interface PresetDao {
    /** Presets offered for [songId]: every global one plus that song's own, grouped by category. */
    @Query("SELECT * FROM EffectPreset WHERE songId IS NULL OR songId = :songId ORDER BY category COLLATE NOCASE, name COLLATE NOCASE")
    fun forSong(songId: Long): Flow<List<EffectPreset>>

    @Query("SELECT * FROM EffectPreset ORDER BY category COLLATE NOCASE, name COLLATE NOCASE")
    fun all(): Flow<List<EffectPreset>>

    @Query("SELECT * FROM EffectPreset WHERE id = :id")
    suspend fun byId(id: Long): EffectPreset?

    @Insert suspend fun insert(preset: EffectPreset): Long
    @Update suspend fun update(preset: EffectPreset)
    @Delete suspend fun deleteRow(preset: EffectPreset)

    @Query("UPDATE PlaylistSong SET presetId = NULL WHERE presetId = :presetId")
    suspend fun clearFromPlaylists(presetId: Long)

    /** Playlists using it fall back to the song's own effects. */
    @Transaction
    suspend fun delete(preset: EffectPreset) {
        clearFromPlaylists(preset.id)
        deleteRow(preset)
    }
}

@Database(
    entities = [Song::class, Playlist::class, PlaylistSong::class, EffectPreset::class],
    version = 6,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
    ],
)
abstract class LoopverbDb : RoomDatabase() {
    abstract fun songs(): SongDao
    abstract fun playlists(): PlaylistDao
    abstract fun presets(): PresetDao

    /** Writes the write-ahead log into the main database file (before copying it for a backup). */
    fun checkpoint() { openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() } }

    companion object {
        @Volatile private var instance: LoopverbDb? = null

        /** Backup restore: close the database so its file can be replaced (the app restarts right after). */
        fun closeForRestore() = synchronized(this) { instance?.close(); instance = null }

        fun get(context: Context): LoopverbDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LoopverbDb::class.java, "loopverb.db")
                .build().also { instance = it }
        }
    }
}
