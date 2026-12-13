package com.loopverb.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.pow

/**
 * Owns playback so audio keeps going in other apps / screen off. Media3 adds the notification, lock screen,
 * Now Bar and Android Auto (it's a library service: Auto can browse Songs and Playlists).
 *
 * Two decks (players, each with its own effects chain) so songs can overlap for the crossfade setting.
 * The session always points at the active deck; at the end of a crossfade it switches to the other.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())

    /** One player + its effects and per-song state. */
    private val music = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    private inner class Deck(holdsFocus: Boolean) {
        val dsp = EffectsDsp()
        val player: ExoPlayer
        var fadeMs = 400
        var cuts: List<LongRange> = emptyList()
        var lufs: Float? = null
        var curves: CurveSet = emptyMap()
        var base = FloatArray(5) // slider values for boost, bass, reverb, muffle, 8D (used where there's no curve)
        var jumpedAt: Long? = null // last jump (new song, loop, cut, seek to start): fade in from here

        init {
            val renderers = object : DefaultRenderersFactory(this@PlaybackService) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                    DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(EffectsProcessor(dsp))).build()
            }
            player = ExoPlayer.Builder(this@PlaybackService, renderers)
                // Only the active deck holds audio focus (pauses when another app plays sound). If the incoming deck
                // asked for focus during a crossfade, Android would pause the outgoing one and cancel the crossfade.
                .setAudioAttributes(music, holdsFocus)
                .setHandleAudioBecomingNoisy(Settings.pauseOnUnplug(this@PlaybackService))
                .build()
            player.addListener(DeckListener(this))
        }

        fun applyEffects(fx: Bundle) {
            val speed = fx.getFloat("speed", 1f).coerceIn(0.25f, 2f)
            val semis = fx.getFloat("pitchSemis", 0f).coerceIn(-12f, 12f)
            // Pitch follows speed (the "slowed" sound), then the pitch slider shifts it in semitones.
            player.playbackParameters = PlaybackParameters(speed, speed * 2f.pow(semis / 12f))
            cuts = parseCuts(fx.getString("cuts").orEmpty())
            curves = parseCurves(fx.getString("curves"))
            base = floatArrayOf(
                fx.getFloat("boostDb", 0f).coerceIn(0f, 24f), fx.getFloat("bassDb", 0f).coerceIn(0f, 24f),
                fx.getFloat("reverbWet", 0f).coerceIn(0f, 1f), fx.getFloat("muffle", 0f).coerceIn(0f, 1f),
                fx.getFloat("pan8d", 0f).coerceIn(0f, 1f),
            )
            dsp.roomSize = fx.getFloat("roomSize", 0.5f).coerceIn(0f, 1f)
            if (fx.containsKey("loudnessLufs")) lufs = fx.getFloat("loudnessLufs")
            fadeMs = fx.getInt("fadeMs", 400).coerceIn(0, 5_000)
            applySettings()
            applyCurves(player.currentPosition)
        }

        fun applySettings() {
            dsp.normDb = if (Settings.normalize(this@PlaybackService)) normGainDb(lufs) else 0f
            player.setHandleAudioBecomingNoisy(Settings.pauseOnUnplug(this@PlaybackService))
        }

        /** Curve value at [pos] where a curve exists, else the slider value. */
        fun applyCurves(pos: Long) {
            fun v(t: CurveTarget, i: Int) = curves[t]?.valueAt(pos) ?: base[i]
            dsp.boostDb = v(CurveTarget.BOOST, 0); dsp.bassDb = v(CurveTarget.BASS, 1)
            dsp.reverbWet = v(CurveTarget.REVERB, 2); dsp.muffle = v(CurveTarget.MUFFLE, 3); dsp.pan8d = v(CurveTarget.PAN8D, 4)
        }

        /** Loads this deck's song (+ playlist preset) from the database and applies its effects. */
        fun loadSong(item: MediaItem?) {
            jumpedAt = SystemClock.elapsedRealtime()
            cuts = emptyList(); curves = emptyMap(); lufs = null // until this song's own settings load
            val id = item?.mediaId?.toLongOrNull() ?: return
            val presetId = item.mediaMetadata.extras?.getLong(PRESET_EXTRA, 0L) ?: 0L
            scope.launch {
                val db = LoopverbDb.get(this@PlaybackService)
                val song = db.songs().byId(id) ?: return@launch
                val preset = if (presetId > 0) db.presets().byId(presetId) else null
                applyEffects((preset?.applyTo(song) ?: song).effectsBundle())
            }
        }
    }

    private lateinit var a: Deck
    private lateinit var b: Deck
    private lateinit var active: Deck
    private val other get() = if (active === a) b else a

    // Crossfade in progress: the incoming deck and when it started.
    private var crossTo: Deck? = null
    private var crossStart = 0L
    private var crossDur = 0L

    // Sleep timer and A–B loop (this session only).
    private var sleepAt: Long? = null
    private var stopAtEnd = false
    private var ab: LongRange? = null

    // "Resume when headphones come back".
    private var pausedByUnplugAt = 0L

    private inner class DeckListener(val deck: Deck) : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            deck.loadSong(item)
            if (deck !== active) return
            saveQueue()
            ab = null
            if (crossTo != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) cancelCrossfade()
            // "Stop at the end of this song".
            if (stopAtEnd && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) { stopAtEnd = false; deck.player.pause() }
            updateWidget()
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val sameSong = old.mediaItemIndex == new.mediaItemIndex
            val looped = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && sameSong
            val seekedToStart = reason == Player.DISCONTINUITY_REASON_SEEK && sameSong && new.positionMs < 1_000 && old.positionMs > 1_000
            // Same song starting over (loop, or seeking back to the start): fade back in.
            if (looped || seekedToStart) deck.jumpedAt = SystemClock.elapsedRealtime()
            if (deck !== active) return
            if (looped && stopAtEnd) { stopAtEnd = false; deck.player.pause() }
            if (reason == Player.DISCONTINUITY_REASON_SEEK && crossTo != null) cancelCrossfade()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (deck !== active) return
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) pausedByUnplugAt = SystemClock.elapsedRealtime()
            if (!playWhenReady && crossTo != null) cancelCrossfade()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (deck === active) session?.setMediaButtonPreferences(listOf(loopButton(repeatMode)))
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(tick)
            if (a.player.isPlaying || b.player.isPlaying) handler.post(tick)
            if (deck === active) { updateWidget(); if (!isPlaying) saveQueue() }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) { if (deck === active) updateWidget() }
    }

    override fun onCreate() {
        super.onCreate()
        a = Deck(holdsFocus = true); b = Deck(holdsFocus = false); active = a

        // Tapping the notification / lock screen / Samsung Now Bar opens the app.
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, SkipPlayer(a.player), LibraryCallback())
            .setSessionActivity(openApp)
            .setMediaButtonPreferences(listOf(loopButton(a.player.repeatMode)))
            .build()
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(deviceCallback, handler)
        running = true
        updateWidget()
    }

    /**
     * Every 20 ms while anything plays: skip cut parts, follow curves, A–B loop, sleep timer,
     * fades around every jump, and the crossfade into the next song.
     */
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val sleepLeft = sleepAt?.let { it - now }
            if (sleepLeft != null && sleepLeft <= 0) {
                sleepAt = null
                // Ran out while playing: stop. Ran out while paused (well over a tick ago): just switch off.
                if (sleepLeft > -1_000) { cancelCrossfade(); active.player.pause() }
            }
            for (deck in listOf(a, b)) {
                val p = deck.player
                if (!p.isPlaying) continue
                val pos = p.currentPosition
                val duration = p.duration.takeIf { it != C.TIME_UNSET }
                cutAt(pos, deck.cuts)?.let { cut ->
                    deck.jumpedAt = now
                    if (duration == null || cut.last < duration - 250) p.seekTo(cut.last) else if (deck === active) finishSong(p)
                }
                if (deck === active) ab?.let { if (pos >= it.last) { deck.jumpedAt = now; p.seekTo(it.first) } }
                deck.applyCurves(pos)
                // Position is song time; at 0.8x speed the real fade is a bit longer. Fine.
                val boundary = listOfNotNull(nextCutStart(pos, deck.cuts), if (deck === active) ab?.last else null, duration).minOrNull()
                val msToBoundary = boundary?.let { it - pos }
                val msSinceJump = deck.jumpedAt?.let { now - it }
                var vol = fadeVolume(deck.fadeMs, msToBoundary, msSinceJump)
                if (deck === active && crossTo == null) maybeStartCrossfade(deck, msToBoundary)
                crossTo?.let { incoming ->
                    val (out, inn) = crossGains((now - crossStart).toFloat() / crossDur.coerceAtLeast(1))
                    vol = if (deck === incoming) inn else minOf(vol, out)
                }
                p.volume = vol * sleepGain(sleepLeft?.coerceAtLeast(0))
            }
            crossTo?.let { if (now - crossStart >= crossDur) finishCrossfade() }
            if (a.player.isPlaying || b.player.isPlaying) handler.postDelayed(this, 20)
        }
    }

    /** Starts the next song on the other deck, [Settings.crossfadeSec] before this one ends. */
    private fun maybeStartCrossfade(deck: Deck, msToEnd: Long?) {
        val cross = Settings.crossfadeSec(this) * 1000L
        val p = deck.player
        if (cross <= 0 || msToEnd == null || stopAtEnd || ab != null || p.repeatMode == Player.REPEAT_MODE_ONE) return
        val realMsToEnd = (msToEnd / p.playbackParameters.speed).toLong()
        if (realMsToEnd > cross || realMsToEnd < 500) return
        val next = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return
        val incoming = other
        val queue = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        incoming.player.repeatMode = p.repeatMode
        incoming.player.volume = 0f
        incoming.player.setMediaItems(queue, next, 0)
        incoming.player.prepare()
        incoming.player.play()
        crossTo = incoming
        crossStart = SystemClock.elapsedRealtime()
        crossDur = realMsToEnd
    }

    /** The incoming song takes over: the session (notification, Now Bar, app) now controls it. */
    private fun finishCrossfade() {
        val incoming = crossTo ?: return
        crossTo = null
        val outgoing = active
        active = incoming
        incoming.jumpedAt = null // it already faded in
        session?.player = SkipPlayer(incoming.player)
        session?.setMediaButtonPreferences(listOf(loopButton(incoming.player.repeatMode)))
        outgoing.player.stop()
        outgoing.player.clearMediaItems()
        // Hand audio focus over: the old deck lets go first, then the new one takes it.
        outgoing.player.setAudioAttributes(music, false)
        incoming.player.setAudioAttributes(music, true)
        updateWidget()
    }

    /** Skipped, seeked or paused mid-crossfade: drop the incoming song, keep the current one. */
    private fun cancelCrossfade() {
        val incoming = crossTo ?: return
        crossTo = null
        incoming.player.stop()
        incoming.player.clearMediaItems()
    }

    private fun finishSong(player: Player) {
        if (stopAtEnd) { stopAtEnd = false; player.pause(); return }
        when {
            player.repeatMode == Player.REPEAT_MODE_ONE -> player.seekTo(0)
            player.hasNextMediaItem() -> player.seekToNextMediaItem()
            else -> { player.pause(); player.seekTo(0) }
        }
    }

    /** Headphones / Bluetooth audio connected again soon after an unplug pause: resume if the user wants that. */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val headphones = added.any {
                it.isSink && it.type in setOf(
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* TYPE_BLE_HEADSET, Android 12+ */,
                )
            }
            val recent = SystemClock.elapsedRealtime() - pausedByUnplugAt < 30 * 60_000L
            if (headphones && recent && pausedByUnplugAt != 0L && Settings.resumeOnReconnect(this@PlaybackService) && !active.player.isPlaying) {
                pausedByUnplugAt = 0L
                active.player.play()
            }
        }
    }

    /** Remembers the queue and position for [LibraryCallback.onPlaybackResumption]. */
    private fun saveQueue() {
        val p = active.player
        if (p.mediaItemCount == 0) return
        val items = (0 until p.mediaItemCount).mapNotNull { i ->
            val m = p.getMediaItemAt(i)
            m.mediaId.toLongOrNull()?.let { it to (m.mediaMetadata.extras?.getLong(PRESET_EXTRA, 0L) ?: 0L) }
        }
        if (items.isNotEmpty()) Settings.setLastQueue(this, encodeQueue(items, p.currentMediaItemIndex, p.currentPosition))
    }

    private fun loopButton(mode: Int) = CommandButton.Builder(
        when (mode) { Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL; Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE; else -> CommandButton.ICON_REPEAT_OFF },
    ).setDisplayName(when (mode) { Player.REPEAT_MODE_ALL -> "Loop all"; Player.REPEAT_MODE_ONE -> "Loop 1"; else -> "Loop off" })
        .setSessionCommand(LOOP_COMMAND)
        .build()

    private fun updateWidget() {
        val p = active.player
        val item = p.currentMediaItem
        val song = item?.mediaId?.toLongOrNull()
        scope.launch {
            val s = song?.let { LoopverbDb.get(this@PlaybackService).songs().byId(it) }
            LoopverbWidget.push(this@PlaybackService, s?.title ?: item?.mediaMetadata?.title?.toString(), s?.artist, s?.coverPath, p.isPlaying, running)
        }
    }

    // ---------------- Session callback: app commands + Android Auto library ----------------

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo) =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                        .add(EFFECTS_COMMAND).add(LOOP_COMMAND).add(SLEEP_COMMAND).add(AB_COMMAND).add(SETTINGS_COMMAND).build()
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            val p = active.player
            when (customCommand.customAction) {
                EFFECTS_COMMAND.customAction -> active.applyEffects(args)
                LOOP_COMMAND.customAction -> p.repeatMode = when (p.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                SLEEP_COMMAND.customAction -> {
                    val min = args.getInt("minutes", 0)
                    stopAtEnd = min == -1
                    sleepAt = if (min > 0) SystemClock.elapsedRealtime() + min * 60_000L else null
                }
                AB_COMMAND.customAction -> ab = if (args.containsKey("a") && args.containsKey("b")) {
                    val x = args.getLong("a"); val y = args.getLong("b")
                    if (y - x >= 500) x..y else null
                } else null
                SETTINGS_COMMAND.customAction -> { a.applySettings(); b.applySettings() }
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
            Futures.immediateFuture(
                if (params?.isRecent == true) LibraryResult.ofItem(folder(AutoLibrary.RECENT, "Recent"), params)
                else LibraryResult.ofItem(folder(ROOT, "Loopverb"), params)
            )

        // Car / Bluetooth / Auto "play" with nothing loaded (e.g. the app was closed): carry on with the last queue.
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean) =
            scope.future { AutoLibrary.resumeQueue(this@PlaybackService) ?: throw UnsupportedOperationException("library is empty") }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String) =
            scope.future { LibraryResult.ofItem(AutoLibrary.item(this@PlaybackService, mediaId) ?: folder(mediaId, mediaId), null) }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?,
        ) = scope.future { LibraryResult.ofItemList(ImmutableList.copyOf(AutoLibrary.children(this@PlaybackService, parentId)), params) }

        // Items from Android Auto (and anything else that only sends IDs) get their file and metadata here.
        override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>) =
            scope.future { mediaItems.map { AutoLibrary.resolve(this@PlaybackService, it) } }

        override fun onSetMediaItems(
            session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long,
        ) = scope.future {
            // A single song picked in Auto plays its whole folder (all songs, or that playlist) from there.
            AutoLibrary.expand(this@PlaybackService, mediaItems, startIndex, startPositionMs)
        }
    }

    private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).build()).build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        saveQueue()
        running = false
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(deviceCallback)
        handler.removeCallbacks(tick)
        LoopverbWidget.push(this, null, null, null, false, false)
        scope.cancel()
        session?.run { release() }
        a.player.release(); b.player.release()
        session = null
        super.onDestroy()
    }

    companion object {
        const val ROOT = "root"
        /** True while the service exists; the widget's buttons talk to it, else they open the app. */
        @Volatile var running = false
    }
}
