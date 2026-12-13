package com.loopverb.app

private val SITE_NAMES = mapOf("youtube" to "YouTube", "tiktok" to "TikTok", "instagram" to "Instagram", "generic" to "The site")

/**
 * What the site itself said, from yt-dlp's last "ERROR: [Site] id: reason" line: ("TikTok", "TikTok is requiring login…").
 * Site is null when the error didn't come from a site (network, storage…).
 */
fun siteReason(raw: String?): Pair<String?, String>? {
    val line = raw.orEmpty().lines().lastOrNull { it.contains("ERROR:") } ?: raw.orEmpty().lines().lastOrNull { it.isNotBlank() } ?: return null
    val body = line.substringAfter("ERROR:").trim()
    val m = Regex("""^\[([^\]]+)\]\s*(?:[^\s:]+:\s+)?(.*)$""").find(body)
    val site = m?.groupValues?.get(1)?.substringBefore(':')?.let { s -> SITE_NAMES[s.lowercase()] ?: s.replaceFirstChar { it.uppercase() } }
    val reason = (m?.groupValues?.get(2) ?: body).trim().take(400)
    return if (reason.isBlank()) null else site to reason
}

/** Plain-English explanation plus the site's exact words, so it's clear why an import failed. */
fun friendlyImportError(raw: String?): String {
    val said = siteReason(raw)?.let { (site, reason) -> "\n\n${site ?: "Error"} said: \"$reason\"" }.orEmpty()
    return friendlyReason(raw) + said
}

private fun friendlyReason(raw: String?): String {
    val m = raw.orEmpty()
    fun has(vararg s: String) = s.any { m.contains(it, ignoreCase = true) }
    return when {
        has("instagram") && has("login required", "rate-limit", "empty media response", "Requested content is not available", "private") ->
            "Instagram only lets Loopverb get public posts. This one is private, needs a login, or Instagram is busy: try again in a bit."
        has("IP address is blocked", "blocked from accessing") ->
            "The site is blocking this post for your connection, usually because of your country or network. It may not exist any more either. Try another link, or this one on a different network."
        has("tiktok") && has("requiring login", "login required", "log in") ->
            "TikTok won't share this video without a login, and doesn't say why. Usually it's not available in your country (often music rights), age-restricted, private or friends-only, or TikTok is blocking downloads for a while. Try another video, or this one later."
        has("requiring login", "login required", "Sign in to view", "log in to view") ->
            "That site only shares this video with logged-in users, so Loopverb can't get it. Try another link."
        has("Private video") -> "That video is private, so it can't be downloaded."
        has("confirm you", "not a bot") -> "YouTube asked for a bot check. Try Settings → Update downloader, or try again later."
        has("age", "inappropriate for some users") && has("sign in", "confirm your age") -> "That video is age-restricted, so it can't be downloaded without signing in."
        has("not available in your country", "geo restrict", "geo-restricted") -> "That video is blocked in your country."
        has("Video unavailable", "has been removed", "This video is no longer available", "account associated with this video has been terminated") ->
            "That video isn't available any more."
        has("Unable to resolve host", "Failed to resolve", "UnknownHost", "Network is unreachable", "timed out", "No address associated") ->
            "No internet connection. Check Wi-Fi or mobile data and try again."
        has("Unsupported URL", "is not a valid URL") -> "That link isn't a YouTube, TikTok or Instagram video."
        has("HTTP Error 429", "Too Many Requests") -> "YouTube is limiting downloads right now. Try again in a few minutes."
        has("HTTP Error 403") -> "The download was refused. Try Settings → Update downloader."
        has("No space left") -> "Your phone is out of storage."
        else -> "Import failed. Try Settings → Update downloader, or another link."
    }
}
