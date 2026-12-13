package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinksTest {
    private val song = Song(
        id = 5, title = "Miss The Rage (my edit)", artist = "Mario Judah", sourceUrl = "https://youtu.be/AC979eEzzUE?si=x",
        filePath = "/data/x.m4a", origTitle = "I Miss the Rage", origArtist = "Mario Judah", durationMs = 175_000,
        speed = 0.85f, pitchSemis = -1f, boostDb = 5f, bassDb = 15f, reverbWet = 0.3f, roomSize = 0.7f, muffle = 0.1f, pan8d = 0.5f,
        fadeMs = 1200, cuts = "0-23000;30000-43000", curves = "reverb~1:0,0.000;90000,0.600;175000,0.000",
    )

    @Test fun roundTripKeepsEverything() {
        val link = SHARE_SCHEME + encodeShare(song.toShared())
        val back = decodeShare(findShareToken("Listen 🎵 $link enjoy")!!)!!
        assertEquals(song.toShared(), back)
    }

    @Test fun receiverGetsSendersSettingsOnTheirFile() {
        val mine = Song(id = 9, title = "video title", sourceUrl = "https://youtu.be/AC979eEzzUE", filePath = "/mine.m4a", coverPath = "/c.jpg")
        val n = mine.withShared(song.toShared())
        assertEquals("/mine.m4a", n.filePath); assertEquals("/c.jpg", n.coverPath); assertEquals(9L, n.id)
        assertEquals("Miss The Rage (my edit)", n.title); assertEquals(0.85f, n.speed); assertEquals(song.cuts, n.cuts); assertEquals(song.curves, n.curves)
    }

    @Test fun linksAreShortEnoughToSend() {
        assertTrue(shareLink(song.toShared()).length < 600)
    }

    @Test fun webFormIsRecognisedToo() {
        val token = encodeShare(song.toShared())
        assertEquals(token, findShareToken("https://someone.github.io/Loopverb/s/#lv=$token"))
        assertNull(findShareToken("https://youtu.be/AC979eEzzUE"))
    }

    @Test fun rejectsBrokenOrHostileLinks() {
        assertNull(decodeShare("not-a-real-token-at-all"))
        // A source that isn't a web link (could reach yt-dlp as an option) is refused.
        assertNull(decodeShare(encodeShare(song.toShared().copy(source = "--exec rm"))))
        // Out-of-range values are clamped, junk cuts/curves dropped.
        val wild = decodeShare(encodeShare(song.toShared().copy(boostDb = 500f, speed = 9f, cuts = "x;5-1;100-200", curves = "evil:1")))
        assertNotNull(wild); wild!!
        assertEquals(24f, wild.boostDb); assertEquals(1.5f, wild.speed); assertEquals("100-200", wild.cuts); assertEquals("", wild.curves)
    }

    @Test fun summaryDescribesWhatComesWithIt() {
        val s = song.toShared().summary()
        assertTrue(s, s.contains("0.85×") && s.contains("2 cuts") && s.contains("curves: Reverb"))
    }
}
