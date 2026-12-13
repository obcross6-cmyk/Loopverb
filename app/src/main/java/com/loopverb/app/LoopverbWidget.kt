package com.loopverb.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.view.KeyEvent
import android.widget.RemoteViews

/**
 * Home-screen player: cover, title, artist, back / play-pause / forward. While the playback service runs, the buttons
 * send media keys to it (like the notification does); otherwise every button opens the app (Android won't let a
 * widget start background playback from nothing).
 */
class LoopverbWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, PlaybackService.running)

    companion object {
        private const val PREFS = "widget"

        /** Called by the playback service whenever the song or play state changes. */
        fun push(c: Context, title: String?, artist: String?, cover: String?, playing: Boolean, running: Boolean) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("title", title).putString("artist", artist).putString("cover", cover).putBoolean("playing", playing).apply()
            render(c, running)
        }

        private fun render(c: Context, running: Boolean) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, LoopverbWidget::class.java))
            if (ids.isEmpty()) return
            val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val playing = running && prefs.getBoolean("playing", false)
            val v = RemoteViews(c.packageName, R.layout.widget_player)
            v.setTextViewText(R.id.w_title, if (running) prefs.getString("title", null) ?: "Loopverb" else "Loopverb")
            v.setTextViewText(R.id.w_artist, if (running) prefs.getString("artist", null).orEmpty() else "Tap to open")
            val cover = if (running) prefs.getString("cover", null) else null
            val bmp = cover?.let { runCatching { decodeSmall(it) }.getOrNull() }
            if (bmp != null) v.setImageViewBitmap(R.id.w_cover, bmp) else v.setImageViewResource(R.id.w_cover, R.drawable.ic_launcher_foreground)
            v.setImageViewResource(R.id.w_play, if (playing) R.drawable.w_pause else R.drawable.w_play)
            val open = PendingIntent.getActivity(c, 10, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, open)
            if (running) {
                v.setOnClickPendingIntent(R.id.w_prev, key(c, 11, KeyEvent.KEYCODE_MEDIA_PREVIOUS, foreground = false))
                v.setOnClickPendingIntent(R.id.w_play, key(c, 12, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, foreground = !playing))
                v.setOnClickPendingIntent(R.id.w_next, key(c, 13, KeyEvent.KEYCODE_MEDIA_NEXT, foreground = false))
            } else {
                listOf(R.id.w_prev, R.id.w_play, R.id.w_next).forEach { v.setOnClickPendingIntent(it, open) }
            }
            manager.updateAppWidget(ids, v)
        }

        /** A media key for the playback service, the same way Media3's own notification buttons work. */
        private fun key(c: Context, code: Int, keyCode: Int, foreground: Boolean): PendingIntent {
            val i = Intent(Intent.ACTION_MEDIA_BUTTON).setClass(c, PlaybackService::class.java)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            return if (foreground && android.os.Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, code, i, flags)
            else PendingIntent.getService(c, code, i, flags)
        }

        private fun decodeSmall(path: String) = BitmapFactory.Options().run {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, this)
            inSampleSize = 1
            while (outWidth / inSampleSize > 256 || outHeight / inSampleSize > 256) inSampleSize *= 2
            inJustDecodeBounds = false
            BitmapFactory.decodeFile(path, this)
        }
    }
}
