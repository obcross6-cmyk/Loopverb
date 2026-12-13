package com.loopverb.app

import java.net.URI

/**
 * The same video written different ways → one key, for the duplicate check:
 * youtu.be/ID, youtube.com/watch?v=ID&si=…, /shorts/ID, music.youtube.com → "yt:ID"; tiktok.com/@x/video/ID → "tt:ID";
 * instagram.com/reel/ID, /reels/ID, /p/ID, /tv/ID (with or without @user/ in front) → "ig:ID".
 * TikTok short links (vm.tiktok.com/…) can't be expanded offline, so they only match themselves.
 */
private val IG = Regex("""/(reel|reels|p|tv)/([A-Za-z0-9_-]+)""")

/**
 * Instagram gives every post the title "Video by <user>"; the caption is the real name. Other sites: [title] as is.
 * Hashtags are dropped and long captions cut at a word, so the library stays readable.
 */
fun niceTitle(title: String, caption: String): String {
    if (!Regex("""^(Video|Post|Reel|Photo) by """).containsMatchIn(title)) return title
    val clean = caption.replace(Regex("""#\S+"""), " ").replace(Regex("""\s+"""), " ").trim().trimEnd('-', '|', '·', ':', ' ')
    if (clean.isEmpty()) return title
    if (clean.length <= 70) return clean
    val cut = clean.take(70).substringBeforeLast(' ').ifBlank { clean.take(70) }
    return cut.trimEnd(',', '.', '-', ' ') + "…"
}

fun linkKey(url: String): String {
    val u = runCatching { URI(url.trim()) }.getOrNull() ?: return url.trim()
    val host = (u.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
    val path = u.path.orEmpty()
    val query = u.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    return when {
        host == "youtu.be" -> path.trim('/').substringBefore('/').let { "yt:$it" }
        host.endsWith("youtube.com") -> when {
            query["v"]?.isNotBlank() == true -> "yt:${query["v"]}"
            Regex("""^/(shorts|embed|live|v)/([^/?#]+)""").find(path) != null ->
                "yt:" + Regex("""^/(shorts|embed|live|v)/([^/?#]+)""").find(path)!!.groupValues[2]
            else -> "$host$path"
        }
        host.endsWith("tiktok.com") && Regex("""/video/(\d+)""").containsMatchIn(path) ->
            "tt:" + Regex("""/video/(\d+)""").find(path)!!.groupValues[1]
        host.endsWith("instagram.com") && IG.containsMatchIn(path) -> "ig:" + IG.find(path)!!.groupValues[2]
        else -> "$host${path.trimEnd('/')}"
    }
}
