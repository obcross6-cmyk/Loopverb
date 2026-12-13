package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareTest {
    @Test fun plainLink() = assertEquals("https://youtu.be/dQw4w9WgXcQ", extractLink("https://youtu.be/dQw4w9WgXcQ"))

    @Test fun tiktokShareText() = assertEquals(
        "https://vm.tiktok.com/ZNabc123/",
        extractLink("Check out this video! https://vm.tiktok.com/ZNabc123/ #fyp"),
    )

    @Test fun youtubeWithQueryAndTrailingDot() = assertEquals(
        "https://www.youtube.com/watch?v=abc&si=xyz",
        extractLink("Watch this: https://www.youtube.com/watch?v=abc&si=xyz."),
    )

    @Test fun firstLinkWins() = assertEquals("https://a.com/1", extractLink("https://a.com/1 and https://b.com/2"))

    @Test fun noLink() { assertNull(extractLink("just words")); assertNull(extractLink(null)) }
}
