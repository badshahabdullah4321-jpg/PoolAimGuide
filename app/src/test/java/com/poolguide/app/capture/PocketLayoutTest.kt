package com.poolguide.app.capture

import org.junit.Assert.*
import org.junit.Test

class PocketLayoutTest {
    @Test fun requiresExactlySixNormalizedPocketAnchors() {
        assertEquals(6, PocketLayout.DEFAULT.anchors.size)
        assertTrue(PocketLayout.DEFAULT.anchors.all { it.x in 0f..1f && it.y in 0f..1f })
    }

    @Test fun supportsIndividuallyCalibratedPocketMouths() {
        val calibrated = PocketLayout(listOf(
            PocketAnchor(0.03f, 0.04f), PocketAnchor(0.50f, 0.035f), PocketAnchor(0.97f, 0.04f),
            PocketAnchor(0.03f, 0.96f), PocketAnchor(0.50f, 0.965f), PocketAnchor(0.97f, 0.96f)
        ))
        assertTrue(calibrated.nearestPocketDistance(0.03f, 0.04f) < 0.001f)
        assertTrue(calibrated.nearestPocketDistance(0.50f, 0.50f) > 0.2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfBoundsPocketAnchor() {
        PocketLayout(listOf(
            PocketAnchor(-0.1f, 0f), PocketAnchor(0.5f, 0f), PocketAnchor(1f, 0f),
            PocketAnchor(0f, 1f), PocketAnchor(0.5f, 1f), PocketAnchor(1f, 1f)
        ))
    }
}
