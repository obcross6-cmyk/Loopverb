package com.loopverb.app

import android.content.Context

/** App settings shared by the screens and the playback service (SharedPreferences "settings"). */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** What was playing (see encodeQueue), so Android Auto / Bluetooth "play" can carry on after the app was closed. */
    fun lastQueue(c: Context) = prefs(c).getString("lastQueue", "").orEmpty()
    fun setLastQueue(c: Context, q: String) = prefs(c).edit().putString("lastQueue", q).apply()

    /** "Even out volume" (loudness normalisation). */
    fun normalize(c: Context) = prefs(c).getBoolean("normalize", true)
    fun setNormalize(c: Context, on: Boolean) = prefs(c).edit().putBoolean("normalize", on).apply()

    /** Overlapping crossfade between songs, seconds (0 = off: songs fade out then in, one after the other). */
    fun crossfadeSec(c: Context) = prefs(c).getInt("crossfadeSec", 0)
    fun setCrossfadeSec(c: Context, sec: Int) = prefs(c).edit().putInt("crossfadeSec", sec).apply()

    fun pauseOnUnplug(c: Context) = prefs(c).getBoolean("pauseOnUnplug", true)
    fun setPauseOnUnplug(c: Context, on: Boolean) = prefs(c).edit().putBoolean("pauseOnUnplug", on).apply()

    /** Resume when headphones/Bluetooth audio come back within 30 min of an unplug pause. */
    fun resumeOnReconnect(c: Context) = prefs(c).getBoolean("resumeOnReconnect", false)
    fun setResumeOnReconnect(c: Context, on: Boolean) = prefs(c).edit().putBoolean("resumeOnReconnect", on).apply()

    /** "dark" (default), "light" or "system". */
    fun theme(c: Context) = prefs(c).getString("theme", "dark") ?: "dark"
    fun setTheme(c: Context, theme: String) = prefs(c).edit().putString("theme", theme).commit()

    /** Whether the app should draw dark, given the theme setting and the phone's own night mode. */
    fun isDark(c: Context, systemNight: Boolean) = when (theme(c)) { "light" -> false; "system" -> systemNight; else -> true }
}
