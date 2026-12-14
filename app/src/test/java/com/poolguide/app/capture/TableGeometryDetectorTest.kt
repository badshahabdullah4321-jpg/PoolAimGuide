package com.poolguide.app.capture

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableGeometryDetectorTest {
    private fun frameWithTable(tableColour: Int): IntArray {
        val width = 240
        val height = 140
        val pixels = IntArray(width * height) { 0xff181818.toInt() }
        for (y in 19..119) for (x in 18..221) pixels[y * width + x] = 0xffb0b0b0.toInt()
        for (y in 25..113) for (x in 25..214) pixels[y * width + x] = tableColour
        return pixels
    }

    @Test fun detectsTableGeometryAcrossDifferentFeltColours() {
        val colours = intArrayOf(
            0xff287a38.toInt(),
            0xffb52b32.toInt(),
            0xff171717.toInt(),
            0xff244f9a.toInt()
        )
        for (colour in colours) {
            val result = TableGeometryDetector.detect(240, 140, frameWithTable(colour))
            assertNotNull("Expected table candidate for colour $colour", result)
            assertTrue(result!!.left in 0.04f..0.12f)
            assertTrue(result.top in 0.10f..0.22f)
            assertTrue(result.right in 0.88f..0.96f)
            assertTrue(result.bottom in 0.78f..0.90f)
        }
    }

    @Test fun detectsSoftAndInterruptedRailEdges() {
        val width = 480
        val height = 260
        val pixels = IntArray(width * height) { 0xff252525.toInt() }
        for (y in 24..235) for (x in 22..457) pixels[y * width + x] = 0xff777777.toInt()
        for (y in 32..227) for (x in 31..448) pixels[y * width + x] = 0xff397047.toInt()

        // Small breaks and a one/two-pixel edge displacement mimic pocket cuts,
        // anti-aliasing, and partially occluded rails in a live game frame.
        for (y in 45..215 step 31) {
            for (x in 20..24) pixels[y * width + x] = 0xff252525.toInt()
            for (x in 455..459) pixels[y * width + x] = 0xff252525.toInt()
        }
        for (x in 55..425 step 47) {
            for (y in 20..25) pixels[y * width + x] = 0xff252525.toInt()
            for (y in 234..239) pixels[y * width + x] = 0xff252525.toInt()
        }

        val result = TableGeometryDetector.detect(width, height, pixels)
        assertNotNull("Expected geometry despite small rail gaps", result)
        assertTrue(result!!.left in 0.02f..0.10f)
        assertTrue(result.top in 0.04f..0.16f)
        assertTrue(result.right in 0.90f..0.98f)
        assertTrue(result.bottom in 0.84f..0.96f)
    }

    @Test fun diagnosticsReportUsableEdgeEvidence() {
        val scan = TableGeometryDetector.diagnose(240, 140, frameWithTable(0xff287a38.toInt()))
        assertNotNull(scan.detection)
        assertTrue("Expected measurable horizontal and vertical edge evidence", scan.edgePercent > 0.1f)
        assertTrue("Confidence must remain normalized", scan.detection!!.confidence in 0f..1f)
        assertTrue(scan.reason.startsWith("GEOMETRY CANDIDATE"))
    }

    @Test fun rejectsFlatFrameWithoutRectangleEdges() {
        assertNull(TableGeometryDetector.detect(240, 140, IntArray(240 * 140) { 0xff303030.toInt() }))
    }
}
