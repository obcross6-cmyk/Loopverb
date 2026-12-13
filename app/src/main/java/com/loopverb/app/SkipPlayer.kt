package com.loopverb.app

import android.os.SystemClock
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * What the notification, lock screen and Samsung Now Bar control. Back and forward are always offered
 * (Android hides "next" when the queue has nothing after this song, and the loop button slid into its place):
 * forward on the last song wraps to the first; back restarts or goes to the previous song as usual.
 */
class SkipPlayer(player: Player) : ForwardingPlayer(player) {
    // When this song started (real time). "Back" within 3 s goes to the previous song even if a cut
    // at the start made the position jump straight to e.g. 0:39.
    private var startedAt = SystemClock.elapsedRealtime()

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { startedAt = SystemClock.elapsedRealtime() }
        })
    }

    private val skips = listOf(
        COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    )

    override fun getAvailableCommands(): Player.Commands {
        val base = super.getAvailableCommands()
        return if (mediaItemCount == 0) base else base.buildUpon().addAll(*skips.toIntArray()).build()
    }

    override fun isCommandAvailable(command: Int) =
        super.isCommandAvailable(command) || (command in skips && mediaItemCount > 0)

    override fun seekToNext() = next()
    override fun seekToNextMediaItem() = next()

    override fun seekToPrevious() {
        val justStarted = SystemClock.elapsedRealtime() - startedAt < 3_000 || currentPosition <= maxSeekToPreviousPosition
        if (justStarted && hasPreviousMediaItem()) super.seekToPreviousMediaItem()
        else { seekTo(0); startedAt = SystemClock.elapsedRealtime() }
    }

    override fun seekToPreviousMediaItem() {
        if (hasPreviousMediaItem()) super.seekToPreviousMediaItem() else if (mediaItemCount > 0) seekTo(0)
    }

    private fun next() {
        when {
            hasNextMediaItem() -> super.seekToNextMediaItem()
            mediaItemCount > 0 -> seekTo(0, 0) // last song: back to the first
        }
    }
}
