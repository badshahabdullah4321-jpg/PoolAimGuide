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
        // A contrasting outer rail and a differently coloured playing surface.
        for (y in 19..119) for (x in 18..221) pixels[y * width + x] = 0xffb0b0b0.toInt()
        for (y in 25..113) for (x in 25..214) pixels[y * width + x] = tableColour
        return pixels
    }

    @Test fun detectsTableGeometryAcrossDifferentFeltColours() {
        val colours = intArrayOf(
            0xff287a38.toInt(), // green
            0xffb52b32.toInt(), // red
            0xff171717.toInt(), // black
            0xff244f9a.toInt()  // blue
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

    @Test fun rejectsFlatFrameWithoutRectangleEdges() {
        assertNull(TableGeometryDetector.detect(240, 140, IntArray(240 * 140) { 0xff303030.toInt() }))
    }
}
