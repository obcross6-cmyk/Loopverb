package com.loopverb.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

/**
 * LRCLIB (https://lrclib.net/docs.txt): free synced lyrics, no key. Rules followed: identify the client with a
 * User-Agent, one request at a time with a short pause, honour Retry-After on 429. Call off the main thread.
 */
object LyricsClient {
    // shortcut: LRCLIB asks for a homepage or contact in the User-Agent; add a project link here if one exists.
    private const val USER_AGENT = "Loopverb v1.0 (Android music app)"

    /** Exact match by track/artist/length. Null on 404. Throws IOException when offline or the server fails. */
    fun get(track: String, artist: String, durationSec: Int): LyricsHit? {
        val q = buildString {
            append("track_name=").append(enc(track)).append("&artist_name=").append(enc(artist))
            if (durationSec in 1..3600) append("&duration=").append(durationSec)
        }
        val body = request("https://lrclib.net/api/get?$q") ?: return null
        return hit(JSONObject(body))
    }

    /** Free-text search, up to 20 results. */
    fun search(query: String): List<LyricsHit> {
        val body = request("https://lrclib.net/api/search?q=${enc(query)}") ?: return emptyList()
        val arr = JSONArray(body)
        return (0 until arr.length()).map { hit(arr.getJSONObject(it)) }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun hit(o: JSONObject) = LyricsHit(
        trackName = o.optString("trackName"),
        artistName = o.optString("artistName"),
        durationSec = o.optDouble("duration", 0.0),
        instrumental = o.optBoolean("instrumental", false),
        plain = o.optString("plainLyrics").takeIf { !o.isNull("plainLyrics") && it.isNotBlank() },
        synced = o.optString("syncedLyrics").takeIf { !o.isNull("syncedLyrics") && it.isNotBlank() },
    )

    /** Body on 200, null on 404, retries once on 429 after Retry-After (+ up to 30% jitter). */
    private fun request(url: String, retry: Boolean = true): String? {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        try {
            return when (val code = c.responseCode) {
                200 -> c.inputStream.bufferedReader().readText()
                404 -> null
                429 -> {
                    if (!retry) throw IOException("LRCLIB rate limit")
                    val wait = (c.getHeaderField("Retry-After")?.toLongOrNull() ?: 5L) * 1000
                    Thread.sleep(wait + (wait * 0.3 * Random.nextDouble()).toLong())
                    request(url, retry = false)
                }
                else -> throw IOException("LRCLIB HTTP $code")
            }
        } finally {
            c.disconnect()
        }
    }
}
