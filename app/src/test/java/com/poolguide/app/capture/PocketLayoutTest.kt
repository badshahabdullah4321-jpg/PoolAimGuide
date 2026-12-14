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


    @Test fun restoresAllSixPocketAnchorsFromSavedValues() {
        val saved = "0.02,0.03,0.49,0.04,0.98,0.03,0.02,0.97,0.50,0.96,0.98,0.97"
        val layout = PocketLayout.parseSerialized(saved)
        assertEquals(6, layout.anchors.size)
        assertEquals(0.49f, layout.anchors[1].x, 0.0001f)
        assertEquals(0.96f, layout.anchors[4].y, 0.0001f)
    }

    @Test fun malformedPocketCalibrationFallsBackAsAWhole() {
        val partial = PocketLayout.parseSerialized("0.1,0.2,broken,0.4,0.5,0.6,0.7,0.8,0.9,0.1,0.2,0.3")
        assertEquals(PocketLayout.DEFAULT, partial)
    }

    @Test fun outOfRangePocketCalibrationFallsBackAsAWhole() {
        val invalid = PocketLayout.parseSerialized("0.1,0.2,0.3,0.4,0.5,0.6,0.7,0.8,1.2,0.1,0.2,0.3")
        assertEquals(PocketLayout.DEFAULT, invalid)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfBoundsPocketAnchor() {
        PocketLayout(listOf(
            PocketAnchor(-0.1f, 0f), PocketAnchor(0.5f, 0f), PocketAnchor(1f, 0f),
            PocketAnchor(0f, 1f), PocketAnchor(0.5f, 1f), PocketAnchor(1f, 1f)
        ))
    }
}
