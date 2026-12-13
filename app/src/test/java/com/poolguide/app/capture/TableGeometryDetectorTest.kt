package com.poolguide.app.capture

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableGeometryDetectorTest {
    @Test fun findsGreenTableCandidate() {
        val width = 200
        val height = 120
        val pixels = IntArray(width * height) { 0xff202020.toInt() }
        for (y in 25 until 95) for (x in 20 until 180) pixels[y * width + x] = 0xff287a38.toInt()
        val result = TableGeometryDetector.detect(width, height, pixels)
        assertNotNull(result)
        assertTrue(result!!.left in 0.08f..0.12f)
        assertTrue(result.top in 0.19f..0.23f)
        assertTrue(result.right in 0.88f..0.92f)
        assertTrue(result.bottom in 0.78f..0.82f)
    }

    @Test fun rejectsFrameWithoutGreenFelt() {
        assertNull(TableGeometryDetector.detect(200, 120, IntArray(200 * 120) { 0xff303030.toInt() }))
    }
}
