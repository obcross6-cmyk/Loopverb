package com.loopverb.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** "owner/repo" on GitHub once Loopverb is published there. Blank = the Check for updates button is hidden. */
const val GITHUB_REPO = "obcross6-cmyk/Loopverb"

/** Newest release: (version, page to open), or null if GitHub can't be reached. Call off the main thread. */
fun latestRelease(): Pair<String, String>? = runCatching {
    val c = (URL("https://api.github.com/repos/$GITHUB_REPO/releases/latest").openConnection() as HttpURLConnection).apply {
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "Loopverb")
        connectTimeout = 10_000; readTimeout = 15_000
    }
    try {
        if (c.responseCode != 200) return null
        val o = JSONObject(c.inputStream.bufferedReader().readText())
        o.getString("tag_name").removePrefix("v") to o.getString("html_url")
    } finally { c.disconnect() }
}.getOrNull()

/** Compares "1.2.10" with "1.2.9" number by number. Positive = [a] is newer. */
fun compareVersions(a: String, b: String): Int {
    val x = a.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val y = b.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d
    }
    return 0
}
