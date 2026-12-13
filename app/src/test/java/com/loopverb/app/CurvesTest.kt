package com.loopverb.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurvesTest {
    private val pts = listOf(CurvePoint(0, 0f), CurvePoint(10_000, 1f), CurvePoint(20_000, 1f), CurvePoint(30_000, 0f))

    @Test fun linearInterpolatesAndClampsEnds() {
        val c = Curve(pts, smooth = false)
        assertEquals(0.5f, c.valueAt(5_000)!!, 1e-4f)
        assertEquals(0f, c.valueAt(-100)!!, 0f)
        assertEquals(0f, c.valueAt(99_000)!!, 0f)
        assertNull(Curve(emptyList()).valueAt(0))
    }

    @Test fun smoothPassesThroughPointsAndNeverOvershoots() {
        val c = Curve(pts, smooth = true)
        pts.forEach { assertEquals(it.value, c.valueAt(it.timeMs)!!, 1e-4f) }
        for (t in 0..30_000 step 100) {
            val v = c.valueAt(t.toLong())!!
            assertTrue("t=$t v=$v", v in -1e-4f..1.0001f) // monotone cubic: stays inside the points' range
        }
        // Flat section stays flat (no bump between two equal points).
        assertEquals(1f, c.valueAt(15_000)!!, 1e-4f)
    }

    @Test fun formatParseRoundTrip() {
        val set: CurveSet = mapOf(CurveTarget.REVERB to Curve(pts, true), CurveTarget.BOOST to Curve(listOf(CurvePoint(1000, 6f)), false))
        val back = parseCurves(formatCurves(set))
        assertEquals(set.keys, back.keys)
        assertEquals(false, back[CurveTarget.BOOST]!!.smooth)
        assertEquals(pts.map { it.timeMs }, back[CurveTarget.REVERB]!!.points.map { it.timeMs })
    }

    @Test fun parseIgnoresJunkAndClampsValues() {
        val c = parseCurves("reverb~1:0,0.2;5000,7|nonsense:1,2|bass~0:abc")
        assertEquals(setOf(CurveTarget.REVERB), c.keys)
        assertEquals(1f, c[CurveTarget.REVERB]!!.points.last().value, 0f) // reverb max is 1
        assertTrue(parseCurves("").isEmpty())
    }

    @Test fun shapesSpanTheSong() {
        val up = shapePoints(CurveShape.RAMP_UP, 200_000, 0f, 1f)
        assertEquals(0L, up.first().timeMs); assertEquals(200_000L, up.last().timeMs)
        assertEquals(1f, Curve(shapePoints(CurveShape.SWELL, 100_000, 0f, 1f)).valueAt(50_000)!!, 1e-3f)
    }

    @Test fun averageForExport() {
        assertEquals(0.5f, Curve(listOf(CurvePoint(0, 0f), CurvePoint(10_000, 1f)), false).average(10_000)!!, 0.01f)
    }

    @Test fun volumeCurveExportExpression() {
        val e = curveExpr(Curve(listOf(CurvePoint(0, 0f), CurvePoint(10_000, 12f)), false))
        assertTrue(e, e.startsWith("if(lt(t,0.000),0.000,"))
        assertTrue(e, e.contains("(t-0.000)/10.000"))
        val f = effectsFilter(Song(title = "t", sourceUrl = "u", filePath = "f", durationMs = 10_000,
            curves = "boost~0:0,0;10000,12|reverb~0:0,0;10000,1"))
        assertTrue(f, f.startsWith("volume=eval=frame:volume='pow(10,("))
        assertTrue(f, f.contains("aecho")) // reverb baked in at its average (0.5)
    }
}
