package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FadeTest {
    @Test fun fullVolumeInTheMiddle() = assertEquals(1f, fadeVolume(400, msToEnd = 10_000, msSinceRestart = 10_000), 0f)
    @Test fun fadesOutBeforeLoop() = assertEquals(0.25f, fadeVolume(400, msToEnd = 100, msSinceRestart = null), 1e-6f)
    @Test fun fadesInAfterRestart() = assertEquals(0.5f, fadeVolume(400, msToEnd = null, msSinceRestart = 200), 1e-6f)
    @Test fun silentAtTheJoin() = assertEquals(0f, fadeVolume(400, msToEnd = 0, msSinceRestart = 0), 0f)
    @Test fun offMeansNoFade() = assertEquals(1f, fadeVolume(0, msToEnd = 0, msSinceRestart = 0), 0f)
    @Test fun shortSongTakesTheQuieterOfBoth() = assertEquals(0.25f, fadeVolume(400, msToEnd = 100, msSinceRestart = 300), 1e-6f)
}
