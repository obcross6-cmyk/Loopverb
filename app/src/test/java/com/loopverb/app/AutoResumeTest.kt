package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AutoResumeTest {
    @Test fun queueRoundTrips() {
        val q = decodeQueue(encodeQueue(listOf(5L to 0L, 9L to 3L, 2L to 0L), 1, 42_000))!!
        assertEquals(listOf(5L to 0L, 9L to 3L, 2L to 0L), q.items)
        assertEquals(1, q.index); assertEquals(42_000L, q.positionMs)
    }

    @Test fun badQueuesAreIgnoredOrClamped() {
        assertNull(decodeQueue("")); assertNull(decodeQueue("0|0|")); assertNull(decodeQueue("junk"))
        val q = decodeQueue("7|-5|3:0,x:1,4:2")!!
        assertEquals(listOf(3L to 0L, 4L to 2L), q.items) // the bad entry is dropped
        assertEquals(1, q.index); assertEquals(0L, q.positionMs)
    }

    @Test fun coverProviderOnlyServesFilesInsideCovers() {
        val root = Files.createTempDirectory("lv").toFile()
        val covers = File(root, "covers").apply { mkdirs() }
        File(covers, "12-1.img").writeText("x")
        File(root, "secret.db").writeText("y")
        assertNotNull(CoverProvider.coverFile(covers, "12-1.img"))
        assertNull(CoverProvider.coverFile(covers, "../secret.db"))
        assertNull(CoverProvider.coverFile(covers, "missing.img"))
        assertNull(CoverProvider.coverFile(covers, ""))
        assertNull(CoverProvider.coverFile(covers, null))
        root.deleteRecursively()
    }
}
