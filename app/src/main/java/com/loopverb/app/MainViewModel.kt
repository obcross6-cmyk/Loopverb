package com.loopverb.app

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// The player lives in PlaybackService; the screen drives it through a MediaController.
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = LoopverbDb.get(app)
    private val dao = db.songs()
    private val playlistDao = db.playlists()
    private val presetDao = db.presets()
    val songs = dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val playlists = playlistDao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** True once the database has answered; until then an empty list means "not loaded", not "no songs". */
    var songsLoaded by mutableStateOf(false); private set
    /** First-launch tips card on the Library tab. */
    var welcomeSeen by mutableStateOf(app.getSharedPreferences("settings", 0).getBoolean("welcomeSeen", false)); private set
    fun dismissWelcome() { welcomeSeen = true; getApplication<Application>().getSharedPreferences("settings", 0).edit().putBoolean("welcomeSeen", true).apply() }
    fun showWelcomeAgain() { welcomeSeen = false; getApplication<Application>().getSharedPreferences("settings", 0).edit().putBoolean("welcomeSeen", false).apply() }

    /** "38 MB for 10 songs", for Settings. */
    suspend fun storageUsed(): String = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val bytes = listOf("audio", "covers").sumOf { d -> File(app.filesDir, d).listFiles()?.sumOf { it.length() } ?: 0L }
        val n = dao.allNow().size
        "%.0f MB for %d song%s".format(java.util.Locale.ROOT, bytes / 1_048_576.0, n, if (n == 1) "" else "s")
    }
    var playlistsLoaded by mutableStateOf(false); private set

    private val controllerFuture =
        MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null

    var url by mutableStateOf("")
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    /** True while an import runs: the status strip shows Cancel. */
    var importing by mutableStateOf(false); private set

    fun cancelImport() { Importer.cancel(); status = "Cancelling…" }
    var playing by mutableStateOf(false)
    var nowTitle by mutableStateOf<String?>(null)
    var currentId by mutableStateOf<String?>(null)
    /** Preset the current queue item plays with (from its playlist), or null. */
    var currentPresetId by mutableStateOf<Long?>(null)
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
    /** "Even out volume" (loudness normalisation), on by default. */
    var normalize by mutableStateOf(Settings.normalize(app))
        private set
    var crossfadeSec by mutableIntStateOf(Settings.crossfadeSec(app)); private set
    var pauseOnUnplug by mutableStateOf(Settings.pauseOnUnplug(app)); private set
    var resumeOnReconnect by mutableStateOf(Settings.resumeOnReconnect(app)); private set
    var theme by mutableStateOf(Settings.theme(app)); private set

    /** Sleep timer as shown in the player: wall-clock end, or "end of this song". */
    var sleepEndsAt by mutableStateOf<Long?>(null); private set
    var sleepEndOfSong by mutableStateOf(false); private set

    /** A–B loop on the current song (song ms). A set, B not yet = waiting for the second tap. */
    var abA by mutableStateOf<Long?>(null); private set
    var abB by mutableStateOf<Long?>(null); private set

    /** The play queue as song ids (+ playlist preset), and where we are in it. */
    var queue by mutableStateOf<List<Pair<Long, Long?>>>(emptyList()); private set
    var queueIndex by mutableIntStateOf(0); private set

    /** Import of a link that's already in the library: a second tap on Import adds it anyway. */
    private var duplicateOk: String? = null

    /** Set while lyrics are on screen: position updates every 60 ms instead of 250 ms. */
    var fastPosition by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)

    /** Lyrics, loudness, original names: worked out in the background and stored for offline use. */
    val library = LibraryJobs(app, dao, viewModelScope, onLoudness = { id -> if (currentId == id.toString()) reapplyCurrent() })

    init {
        viewModelScope.launch { dao.all().first(); songsLoaded = true }
        viewModelScope.launch { playlistDao.all().first(); playlistsLoaded = true }
        library.process() // catch up on songs imported before these features, and retry missing lyrics
        controllerFuture.addListener({
            val c = controllerFuture.get()
            controller = c
            // Reopening the app while music plays in the background: show what's playing.
            playing = c.isPlaying
            nowTitle = c.mediaMetadata.title?.toString()
            currentId = c.currentMediaItem?.mediaId
            currentPresetId = c.currentMediaItem.presetId()
            repeatMode = c.repeatMode
            refreshQueue(c)
            c.addListener(object : Player.Listener {
                override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = refreshQueue(c)
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onMediaMetadataChanged(metadata: MediaMetadata) { nowTitle = metadata.title?.toString() }
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    currentId = item?.mediaId; currentPresetId = item.presetId()
                    abA = null; abB = null // the A–B loop belongs to one song
                    queueIndex = c.currentMediaItemIndex
                    if (sleepEndOfSong && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) sleepEndOfSong = false
                }
                override fun onRepeatModeChanged(mode: Int) { repeatMode = mode }
            })
        }, ContextCompat.getMainExecutor(app))

        // Seek bar position, 4x a second.
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    positionMs = c.currentPosition
                    durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                }
                delay(if (fastPosition) 60 else 250)
            }
        }
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        positionMs = ms
    }

    private fun refreshQueue(c: MediaController) {
        queue = (0 until c.mediaItemCount).mapNotNull { i ->
            val item = c.getMediaItemAt(i)
            item.mediaId.toLongOrNull()?.let { it to item.presetId() }
        }
        queueIndex = c.currentMediaItemIndex
    }

    // --- Settings ---
    private fun settingsChanged() { controller?.sendCustomCommand(SETTINGS_COMMAND, Bundle.EMPTY) }
    fun setCrossfade(sec: Int) { crossfadeSec = sec; Settings.setCrossfadeSec(getApplication(), sec); settingsChanged() }
    fun changePauseOnUnplug(on: Boolean) { pauseOnUnplug = on; Settings.setPauseOnUnplug(getApplication(), on); settingsChanged() }
    fun changeResumeOnReconnect(on: Boolean) { resumeOnReconnect = on; Settings.setResumeOnReconnect(getApplication(), on); settingsChanged() }
    /** The screen recreates itself afterwards so the new colours apply everywhere. */
    fun setThemeChoice(t: String) { theme = t; Settings.setTheme(getApplication(), t) }

    // --- Sleep timer: minutes > 0, -1 = end of this song, 0 = off ---
    fun setSleep(minutes: Int) {
        controller?.sendCustomCommand(SLEEP_COMMAND, Bundle().apply { putInt("minutes", minutes) })
        sleepEndOfSong = minutes == -1
        sleepEndsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else null
    }

    /** Called by the timer display when it reaches zero. */
    fun sleepFinished() { sleepEndsAt = null }

    // --- A–B loop: 1st tap sets A, 2nd sets B (and starts looping), 3rd clears ---
    fun abTap() {
        val pos = positionMs
        when {
            abA == null -> abA = pos
            abB == null -> {
                val a = abA!!
                if (pos - a < 500) { abA = null; status = "Set B at least half a second after A"; return }
                abB = pos
                controller?.sendCustomCommand(AB_COMMAND, Bundle().apply { putLong("a", a); putLong("b", pos) })
            }
            else -> clearAb()
        }
    }

    fun clearAb() {
        abA = null; abB = null
        controller?.sendCustomCommand(AB_COMMAND, Bundle.EMPTY)
    }

    // --- Queue ---
    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(listOf(song), 0); return }
        c.addMediaItem(c.currentMediaItemIndex + 1, toMediaItem(song))
        status = "Playing next: ${song.title}"
    }

    fun addToQueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(listOf(song), 0); return }
        c.addMediaItem(toMediaItem(song))
        status = "Added to queue: ${song.title}"
    }

    fun jumpTo(index: Int) { controller?.let { it.seekTo(index, 0); it.play() } }
    fun removeFromQueue(index: Int) { controller?.let { if (index != it.currentMediaItemIndex) it.removeMediaItem(index) } }

    // --- Effect curves ---
    fun saveCurves(song: Song, curves: CurveSet) = viewModelScope.launch {
        val text = formatCurves(curves)
        dao.setCurves(song.id, text)
        if (currentId == song.id.toString()) reapplyCurrent()
    }

    // --- Backup / restore / crash log ---
    fun backup() {
        if (busy) return
        busy = true; status = "Backing up your library…"
        viewModelScope.launch {
            status = try { "Backup saved to " + withContext(Dispatchers.IO) { Backup.export(getApplication()) } }
            catch (e: Exception) { "Backup failed: ${e.message?.take(200)}" }
            busy = false
        }
    }

    /** Replaces the library with [uri]'s backup, then [restart]s the app. */
    fun restore(uri: Uri, restart: () -> Unit) {
        if (busy) return
        busy = true; status = "Restoring…"
        controller?.stop(); controller?.clearMediaItems()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { Backup.restore(getApplication(), uri) }
                restart()
            } catch (e: Exception) {
                status = "Restore failed: ${e.message?.take(200)}"; busy = false
            }
        }
    }

    fun checkForUpdates() {
        busy = true; status = "Checking for updates…"
        viewModelScope.launch {
            val app = getApplication<Application>()
            val mine = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
            val latest = withContext(Dispatchers.IO) { latestRelease() }
            busy = false
            status = when {
                latest == null -> "Couldn't reach GitHub. Are you online?"
                compareVersions(latest.first, mine) > 0 -> {
                    // Open the release page: the new APK is there.
                    app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(latest.second))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Loopverb ${latest.first} is out (you have $mine). Download the APK from the page that opened."
                }
                else -> "You're up to date ($mine)."
            }
        }
    }

    fun exportCrashLog() = viewModelScope.launch {
        val app = getApplication<Application>()
        val f = CrashLog.file(app)
        status = if (!f.exists()) "No crashes recorded. Nice."
        else try { "Crash log saved to " + withContext(Dispatchers.IO) { Backup.saveToDownloads(app, f, "Loopverb-crash-log.txt", "text/plain") } }
        catch (e: Exception) { "Couldn't save the crash log: ${e.message}" }
    }

    fun toggleNormalize() {
        normalize = !normalize
        Settings.setNormalize(getApplication(), normalize)
        settingsChanged()
        reapplyCurrent()
    }

    /** Re-sends the playing song's effects (fresh from the database, with its playlist preset if any). */
    private fun reapplyCurrent() = viewModelScope.launch {
        val id = currentId?.toLongOrNull() ?: return@launch
        val song = dao.byId(id) ?: return@launch
        val fx = currentPresetId?.let { presetDao.byId(it) }?.applyTo(song) ?: song
        controller?.sendCustomCommand(EFFECTS_COMMAND, fx.effectsBundle())
    }

    /** Lyrics search with the user's own words (blank = use the stored original name). */
    fun findLyrics(song: Song, track: String, artist: String) {
        status = "Looking for lyrics…"
        viewModelScope.launch {
            library.searchNow(song.id, track, artist).join()
            status = when (dao.byId(song.id)?.lyricsState) {
                LyricsState.FOUND -> "Lyrics found"
                LyricsState.INSTRUMENTAL -> "That song is instrumental"
                LyricsState.NONE -> "No lyrics found for that. Try other words."
                else -> "Couldn't reach the lyrics service. Are you online?"
            }
        }
    }

    /** Nudges the stored synced lyrics later (+) or earlier (−). */
    fun shiftLyrics(song: Song, deltaMs: Long) = viewModelScope.launch {
        val fresh = dao.byId(song.id) ?: return@launch
        dao.setLyrics(fresh.id, shiftLrc(fresh.lyricsSynced, deltaMs), fresh.lyricsPlain, fresh.lyricsState, fresh.lyricsCheckedAt)
    }

    // --- Presets ---
    fun presetsFor(songId: Long) = presetDao.forSong(songId)
    fun allPresets() = presetDao.all()

    /** Saves [song]'s current effects as a preset. [onlyThisSong] = only offered for that song. */
    fun savePreset(song: Song, name: String, category: String, onlyThisSong: Boolean) = viewModelScope.launch {
        presetDao.insert(song.toPreset(name, category, if (onlyThisSong) song.id else null))
    }

    fun updatePreset(preset: EffectPreset) = viewModelScope.launch { presetDao.update(preset) }
    fun deletePreset(preset: EffectPreset) = viewModelScope.launch { presetDao.delete(preset) }

    // --- MP3 downloads ---
    /** Saves each song to Downloads/Loopverb. [fx] lines up with [songs]: null = original, else the effects to bake in. */
    fun download(songs: List<Song>, fx: List<Song?>) {
        if (busy || songs.isEmpty()) return
        busy = true
        viewModelScope.launch {
            var saved = 0
            val failed = mutableListOf<String>()
            songs.forEachIndexed { i, song ->
                status = "Saving MP3 ${i + 1} of ${songs.size}: ${song.title}"
                try {
                    val bake = fx.getOrNull(i)
                    // Baked downloads get the same "even out volume" gain you hear; originals stay untouched.
                    val norm = if (bake != null && normalize) normGainDb(song.loudnessLufs ?: dao.byId(song.id)?.loudnessLufs) else 0f
                    withContext(Dispatchers.IO) { Exporter.export(getApplication(), song, bake, norm) }
                    saved++
                } catch (e: Exception) {
                    android.util.Log.w("Exporter", "export failed: ${song.title}", e)
                    failed += song.title
                }
            }
            status = buildString {
                append("Saved $saved MP3${if (saved == 1) "" else "s"} to Downloads/Loopverb")
                if (failed.isNotEmpty()) append(". Failed: ${failed.joinToString().take(200)}")
            }
            busy = false
        }
    }

    /** "Download all" for a playlist, using its original / with-effects setting and each entry's preset. */
    fun downloadPlaylist(p: Playlist, entries: List<PlaylistEntry>) = viewModelScope.launch {
        val fx = entries.map { e ->
            if (!p.downloadWithEffects) null
            else e.presetId?.let { presetDao.byId(it) }?.applyTo(e.song) ?: e.song
        }
        download(entries.map { it.song }, fx)
    }

    fun setDownloadWithEffects(p: Playlist, on: Boolean) = viewModelScope.launch { playlistDao.update(p.copy(downloadWithEffects = on)) }

    // --- Playlists ---
    fun playlistEntries(playlistId: Long) = playlistDao.entries(playlistId)
    fun setPlaylistPreset(p: Playlist, song: Song, preset: EffectPreset?) =
        viewModelScope.launch { playlistDao.setPreset(p.id, song.id, preset?.id) }
    fun createPlaylist(name: String) = viewModelScope.launch { playlistDao.insert(Playlist(name = name)) }
    fun renamePlaylist(p: Playlist, name: String) = viewModelScope.launch { playlistDao.update(p.copy(name = name)) }
    fun deletePlaylist(p: Playlist) = viewModelScope.launch { playlistDao.delete(p) }
    fun removeFromPlaylist(p: Playlist, song: Song) = viewModelScope.launch { playlistDao.removeSong(p.id, song.id) }

    fun addToPlaylist(p: Playlist, songIds: List<Long>) = viewModelScope.launch {
        var position = playlistDao.nextPosition(p.id)
        songIds.forEach { playlistDao.addSong(PlaylistSong(p.id, it, position++)) }
    }

    fun movePlaylistSong(p: Playlist, order: List<Song>, from: Int, to: Int) = viewModelScope.launch {
        val ids = order.map { it.id }.toMutableList()
        ids.add(to, ids.removeAt(from))
        playlistDao.reorder(p.id, ids)
    }

    /** A link shared from another app: fill the box and import straight away. */
    fun importShared(text: String?) {
        if (findShareToken(text) != null) { openShare(text); return } // a Loopverb song link, not a video link
        val link = extractLink(text)
        if (link == null) { status = "No link found in what was shared"; return }
        url = link
        if (busy) { status = "Finishing the current job. Tap Import after it's done."; return }
        import()
    }

    fun updateDownloader() {
        if (busy) return
        busy = true
        status = "Updating downloader…"
        viewModelScope.launch {
            status = try {
                withContext(Dispatchers.IO) { Importer.update(getApplication()) }
            } catch (e: Exception) {
                "Update failed (are you online?): ${e.message?.take(200)}"
            } finally {
                busy = false
            }
        }
    }

    fun import() {
        val link = url.trim()
        if (findShareToken(link) != null) { openShare(link); url = ""; return }
        // Must be a web link: anything else (e.g. "-x") would reach yt-dlp as an option.
        if (!link.startsWith("https://") && !link.startsWith("http://")) {
            status = "Paste a YouTube, TikTok or Instagram link"
            return
        }
        busy = true
        viewModelScope.launch {
            // Already imported (same video, however the link is written)? Second tap on Import adds it anyway.
            val key = linkKey(link)
            val existing = dao.allNow().find { linkKey(it.sourceUrl) == key }
            if (existing != null && duplicateOk != key) {
                duplicateOk = key
                status = "Already in your library: ${existing.title}. Tap Import again to add another copy."
                busy = false
                return@launch
            }
            duplicateOk = null
            downloadAndAdd(link, shared = null)
        }
    }

    /** Downloads [link], adds it (with a shared song's settings if given), plays it. Caller set [busy]. */
    private suspend fun downloadAndAdd(link: String, shared: SharedSong?) {
        status = "Getting ready… (first time takes a while)"
        importing = true
        try {
            val r = withContext(Dispatchers.IO) {
                Importer.download(getApplication(), link) { p -> status = "Downloading ${p.coerceAtLeast(0f).toInt()}%" }
            }
            var song = Song(
                title = r.title, artist = r.artist, sourceUrl = link, filePath = r.audio.path, coverPath = r.thumbnail?.path,
                // Music metadata names the real song/artist (better lyrics matches); else the video title/uploader.
                origTitle = r.track.ifBlank { r.title }, origArtist = r.musicArtist.ifBlank { r.artist }, durationMs = r.durationMs,
            )
            if (shared != null) song = song.withShared(shared)
            val id = dao.insert(song)
            url = ""
            status = if (shared != null) "Added \"${song.title}\" with the shared effects" else ""
            // Queue the whole library (newest first) so next/back work straight after an import.
            val queue = dao.allNow().sortedByDescending { it.addedAt }
            play(queue, queue.indexOfFirst { it.id == id }.coerceAtLeast(0))
            library.process(listOf(id)) // lyrics + loudness in the background
        } catch (e: com.yausername.youtubedl_android.YoutubeDL.CanceledException) {
            status = "Import cancelled."
        } catch (e: Exception) {
            android.util.Log.w("Importer", "import failed: ${e.message}") // full yt-dlp output, for adb logcat
            status = friendlyImportError(e.message)
        } finally {
            busy = false; importing = false
        }
    }

    // --- Share links ---
    /** A song link someone sent, waiting for "Add" in the dialog. */
    var pendingShare by mutableStateOf<SharedSong?>(null); private set
    /** The song already in the library that [pendingShare] points at, if any. */
    var pendingShareExisting by mutableStateOf<Song?>(null); private set

    fun openShare(text: String?) {
        val s = findShareToken(text)?.let(::decodeShare)
        if (s == null) { status = "That Loopverb link is broken or incomplete."; return }
        viewModelScope.launch {
            val key = linkKey(s.source)
            pendingShareExisting = dao.allNow().find { linkKey(it.sourceUrl) == key }
            pendingShare = s
        }
    }

    fun dismissShare() { pendingShare = null; pendingShareExisting = null }

    /** [updateExisting]: put the shared effects on the copy already in the library instead of downloading again. */
    fun acceptShare(updateExisting: Boolean) {
        val s = pendingShare ?: return
        val existing = pendingShareExisting
        dismissShare()
        if (updateExisting && existing != null) {
            viewModelScope.launch {
                val n = existing.withShared(s)
                dao.setInfo(n.id, n.title, n.artist, n.coverPath, n.origTitle, n.origArtist)
                with(n) { dao.setEffects(id, speed, pitchSemis, boostDb, bassDb, reverbWet, roomSize, muffle, pan8d, fadeMs, cuts) }
                dao.setCurves(n.id, n.curves)
                if (currentId == n.id.toString()) reapplyCurrent()
                status = "Updated \"${n.title}\" with the shared effects"
            }
            return
        }
        if (busy) { status = "Finishing the current job. Open the link again after it's done."; return }
        busy = true
        viewModelScope.launch { downloadAndAdd(s.source, s) }
    }

    // --- Make video ---
    /** The song whose Make video sheet is open. */
    var videoSong by mutableStateOf<Song?>(null)
    /** 0..1 while a video renders, else null. */
    var videoProgress by mutableStateOf<Float?>(null); private set
    /** The last finished video, for its Share button. */
    var lastVideo by mutableStateOf<Uri?>(null); private set
    @Volatile private var videoCancel = false

    fun openVideo(song: Song) { if (videoProgress == null) lastVideo = null; videoSong = song }

    fun makeVideo(song: Song, style: VideoStyle) {
        if (busy) return
        busy = true; videoCancel = false; videoProgress = 0f; lastVideo = null
        status = "Making video…"
        viewModelScope.launch {
            try {
                val fresh = dao.byId(song.id) ?: song
                // Same loudness you hear when "even out volume" is on, like MP3 downloads with effects.
                val norm = if (normalize) normGainDb(fresh.loudnessLufs) else 0f
                val where = withContext(Dispatchers.IO) {
                    VideoMaker.make(getApplication(), fresh, style, norm, { p ->
                        videoProgress = p; if (!videoCancel) status = "Making video ${(p * 100).toInt()}%"
                    }, { videoCancel })
                }
                lastVideo = Exporter.lastSavedUri
                status = "Video saved to $where"
            } catch (e: VideoMaker.Cancelled) {
                status = "Video cancelled."
            } catch (e: Exception) {
                android.util.Log.w("VideoMaker", "make video failed", e)
                status = "Couldn't make the video: ${e.message?.take(300)}"
            } finally {
                busy = false; videoProgress = null
            }
        }
    }

    fun cancelVideo() { videoCancel = true; status = "Cancelling…" }

    fun shareVideo() {
        val uri = lastVideo ?: return
        val app = getApplication<Application>()
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("video/mp4")
            .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.startActivity(android.content.Intent.createChooser(send, "Share video").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Opens the share sheet with a link to [song] and all its settings. */
    fun shareSong(song: Song) = viewModelScope.launch {
        val fresh = dao.byId(song.id) ?: song
        val app = getApplication<Application>()
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, shareText(fresh.toShared()))
        app.startActivity(android.content.Intent.createChooser(send, "Share ${fresh.title}").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Plays [queue] starting at [index]; next/previous move through the queue. [presetIds] line up with [queue] (playlists). */
    fun play(queue: List<Song>, index: Int, presetIds: List<Long?> = emptyList()) {
        val player = controller ?: return
        player.setMediaItems(queue.mapIndexed { i, s -> toMediaItem(s, presetIds.getOrNull(i)) }, index, 0)
        player.prepare()
        player.play()
    }

    /** Off → loop all → loop this song → off. */
    fun cycleRepeat() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun skipNext() { controller?.seekToNext() }
    fun skipPrevious() { controller?.seekToPrevious() }

    fun togglePlay() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun save(song: Song) = viewModelScope.launch {
        // Renaming keeps the name it was imported with, for lyrics lookups.
        val old = dao.byId(song.id) ?: return@launch
        dao.setInfo(song.id, song.title, song.artist, song.coverPath,
            old.origTitle.ifBlank { old.title }, old.origArtist.ifBlank { old.artist })
        // Refresh the notification/lock screen if this song is queued.
        controller?.let { c ->
            for (i in 0 until c.mediaItemCount) {
                val item = c.getMediaItemAt(i)
                if (item.mediaId == song.id.toString()) c.replaceMediaItem(i, toMediaItem(song, item.presetId()))
            }
        }
    }

    /** Live change while a slider moves; not saved. */
    fun previewEffects(song: Song) {
        controller?.sendCustomCommand(EFFECTS_COMMAND, song.effectsBundle())
    }

    fun saveEffects(song: Song) {
        previewEffects(song)
        viewModelScope.launch {
            with(song) { dao.setEffects(id, speed, pitchSemis, boostDb, bassDb, reverbWet, roomSize, muffle, pan8d, fadeMs, cuts) }
        }
    }

    fun setCover(song: Song, picked: Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        // New file name each time so image caches don't show the old picture.
        val dest = File(File(app.filesDir, "covers").apply { mkdirs() }, "${song.id}-${System.currentTimeMillis()}.img")
        val copied = withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(picked)?.use { input -> dest.outputStream().use { input.copyTo(it) } } != null
        }
        if (!copied) { status = "Couldn't read that photo"; return@launch }
        song.coverPath?.let { withContext(Dispatchers.IO) { File(it).delete() } }
        save(song.copy(coverPath = dest.path))
    }

    fun delete(song: Song) = viewModelScope.launch {
        controller?.let { c ->
            for (i in c.mediaItemCount - 1 downTo 0) {
                if (c.getMediaItemAt(i).mediaId == song.id.toString()) c.removeMediaItem(i)
            }
        }
        dao.delete(song)
        withContext(Dispatchers.IO) {
            File(song.filePath).delete()
            song.coverPath?.let { File(it).delete() }
        }
    }

    private fun MediaItem?.presetId() = this?.mediaMetadata?.extras?.getLong(PRESET_EXTRA, 0L)?.takeIf { it > 0 }

    private fun toMediaItem(song: Song, presetId: Long? = null) = song.toMediaItem(presetId)

    override fun onCleared() = MediaController.releaseFuture(controllerFuture)
}
