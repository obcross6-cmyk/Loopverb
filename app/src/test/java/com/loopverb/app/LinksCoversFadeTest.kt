package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinksCoversFadeTest {
    @Test fun youtubeLinksMatchHoweverWritten() {
        val k = "yt:dQw4w9WgXcQ"
        listOf(
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=x",
            "https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com/shorts/dQw4w9WgXcQ?feature=share",
        ).forEach { assertEquals(it, k, linkKey(it)) }
        assertNotEquals(k, linkKey("https://youtu.be/other"))
    }

    @Test fun tiktokLinks() {
        assertEquals("tt:7300000000000000000", linkKey("https://www.tiktok.com/@someone/video/7300000000000000000?lang=en"))
        assertEquals("vm.tiktok.com/ZNabc", linkKey("https://vm.tiktok.com/ZNabc/"))
    }

    private fun img(w: Int, h: Int, bars: Int, pillars: Int = 0) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        if (y < bars || y >= h - bars || x < pillars || x >= w - pillars) 5 else 140
    }

    @Test fun findsLetterboxBars() {
        val box = letterboxCrop(img(120, 90, 12), 120, 90)!!
        assertEquals(Box(0, 12, 120, 78), box)
    }

    @Test fun findsPillarBars() {
        assertEquals(Box(20, 0, 100, 90), letterboxCrop(img(120, 90, 0, 20), 120, 90))
    }

    @Test fun leavesNormalAndDarkImagesAlone() {
        assertNull(letterboxCrop(img(120, 90, 0), 120, 90))       // no bars
        assertNull(letterboxCrop(img(120, 90, 1), 120, 90))       // a hairline isn't worth cropping
        assertNull(letterboxCrop(IntArray(120 * 90) { 3 }, 120, 90)) // all black (e.g. a dark cover)
    }

    @Test fun crossfadeIsEqualPower() {
        val (o, i) = crossGains(0.5f)
        assertEquals(1f, o * o + i * i, 1e-4f)
        assertEquals(1f to 0f, crossGains(0f).let { Math.round(it.first * 1000) / 1000f to Math.round(it.second * 1000) / 1000f })
        assertEquals(0f, crossGains(1f).first, 1e-4f)
    }

    @Test fun sleepFadesOverTheLastSeconds() {
        assertEquals(1f, sleepGain(null), 0f)
        assertEquals(1f, sleepGain(60_000), 0f)
        assertEquals(0.5f, sleepGain(4_000), 1e-4f)
        assertEquals(0f, sleepGain(0), 0f)
    }
}
