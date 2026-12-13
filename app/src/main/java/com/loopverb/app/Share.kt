package com.loopverb.app

// Share text from TikTok/YouTube often wraps the link in words ("Check this out! https://vm.tiktok.com/x/ #fyp").
private val linkRegex = Regex("""https?://[^\s"'<>]+""")

/** First web link in [text], with trailing punctuation dropped, or null. */
fun extractLink(text: String?): String? =
    text?.let { linkRegex.find(it)?.value?.trimEnd('.', ',', '!', '?', ')', ']') }
