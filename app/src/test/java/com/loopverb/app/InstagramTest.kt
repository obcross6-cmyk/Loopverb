package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramTest {
    @Test fun instagramLinksShareOneKey() {
        val k = "ig:C9xYz_12-ab"
        assertEquals(k, linkKey("https://www.instagram.com/reel/C9xYz_12-ab/?igsh=MWQ1ZGUxMzBkMA=="))
        assertEquals(k, linkKey("https://instagram.com/reels/C9xYz_12-ab"))
        assertEquals(k, linkKey("https://www.instagram.com/p/C9xYz_12-ab/"))
        assertEquals(k, linkKey("https://www.instagram.com/someone/reel/C9xYz_12-ab/"))
        assertEquals(k, linkKey("https://m.instagram.com/tv/C9xYz_12-ab"))
    }

    @Test fun captionBecomesTheTitle() {
        assertEquals("late night drive edit 🌙", niceTitle("Video by nova.lane", "late night drive edit 🌙 #slowed #reverb #fyp"))
        assertEquals("Video by nova.lane", niceTitle("Video by nova.lane", "#slowed #fyp"))   // caption is only hashtags
        assertEquals("Video by nova.lane", niceTitle("Video by nova.lane", ""))
        assertEquals("Midnight Drive (Official Video)", niceTitle("Midnight Drive (Official Video)", "anything"))  // YouTube untouched
        val long = niceTitle("Video by x", "this is a really long caption that just keeps going and going about the song and the vibe tonight")
        assertTrue(long.length <= 71 && long.endsWith("…") && !long.contains("  "))
    }

    @Test fun tiktokLoginErrorIsFriendly() {
        val m = friendlyImportError("ERROR: [TikTok] 7717948256365317394: TikTok is requiring login for access to this content")
        assertTrue(m.startsWith("TikTok won't share this video without a login"))
        assertTrue(friendlyImportError("ERROR: [vimeo] 1: login required").startsWith("That site only shares"))
    }

    @Test fun instagramLoginErrorIsFriendly() {
        val m = friendlyImportError("ERROR: [Instagram] C9xYz: Requested content is not available, rate-limit reached or login required")
        assertTrue(m.startsWith("Instagram only lets Loopverb get public posts"))
    }
}
