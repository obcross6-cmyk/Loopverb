package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorsUpdatesTest {
    @Test fun exactSiteReasonIsShown() {
        val raw = "WARNING: something\nERROR: [TikTok] 7717948256365317394: TikTok is requiring login for access to this content"
        assertEquals("TikTok" to "TikTok is requiring login for access to this content", siteReason(raw))
        val m = friendlyImportError(raw)
        assertTrue(m.startsWith("TikTok won't share this video without a login"))
        assertTrue(m.endsWith("TikTok said: \"TikTok is requiring login for access to this content\""))
        assertEquals("YouTube" to "Video unavailable", siteReason("ERROR: [youtube] abc123: Video unavailable"))
        assertEquals(null to "Unsupported URL: https://example.com", siteReason("ERROR: Unsupported URL: https://example.com"))
        assertEquals(null, siteReason(null))
    }

    @Test fun ipBlockedIsExplained() {
        val m = friendlyImportError("ERROR: [TikTok] 7000000000000000001: Your IP address is blocked from accessing this post")
        assertTrue(m.startsWith("The site is blocking this post for your connection"))
        assertTrue(m.endsWith("TikTok said: \"Your IP address is blocked from accessing this post\""))
    }

    @Test fun friendlyErrors() {
        assertTrue(friendlyImportError("ERROR: [youtube] abc: Private video. Sign in if you've been granted access").contains("private"))
        assertTrue(friendlyImportError("ERROR: Sign in to confirm you’re not a bot").contains("bot check"))
        assertTrue(friendlyImportError("java.net.UnknownHostException: Unable to resolve host \"www.youtube.com\"").contains("No internet"))
        assertTrue(friendlyImportError("ERROR: Unsupported URL: https://example.com").contains("isn't a YouTube, TikTok or Instagram"))
        assertTrue(friendlyImportError("ERROR: [youtube] abc: Video unavailable").contains("isn't available"))
        assertTrue(friendlyImportError("something odd\nlast line").contains("Error said: \"last line\""))
        assertTrue(friendlyImportError(null).startsWith("Import failed"))
    }

    @Test fun versionCompare() {
        assertTrue(compareVersions("1.2.10", "1.2.9") > 0)
        assertTrue(compareVersions("v1.1.0", "1.0.1") > 0)
        assertEquals(0, compareVersions("1.1", "1.1.0"))
        assertTrue(compareVersions("1.0.1", "1.1.0") < 0)
    }
}
