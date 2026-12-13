package com.poolguide.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureSizeCalculatorTest {
    @Test
    fun landscapeScreenIsScaledWithoutChangingAspectRatioMaterially() {
        val size = CaptureSizeCalculator.scaledDimensions(2400, 1080)
        assertEquals(1280, size[0])
        assertEquals(576, size[1])
    }

    @Test
    fun portraitScreenIsScaledAndEvenSized() {
        val size = CaptureSizeCalculator.scaledDimensions(1080, 2400)
        assertEquals(576, size[0])
        assertEquals(1280, size[1])
        assertEquals(0, size[0] % 2)
        assertEquals(0, size[1] % 2)
    }

    @Test
    fun smallerScreensAreNotUpscaled() {
        val size = CaptureSizeCalculator.scaledDimensions(800, 600)
        assertEquals(800, size[0])
        assertEquals(600, size[1])
    }
}
