package com.poolguide.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CueBallSelectorTest {
    @Test fun requiresTwoConsistentFrames() {
        val selector = CueBallSelector()
        val point = ShotPoint(100.0, 100.0)
        assertNull(selector.select(listOf(CueCandidate(point, 0.95)), 5.0, 1000L))
        // On confirmation, the selector returns the current frame's measured center.
        val confirmed = ShotPoint(101.0, 100.0)
        assertEquals(confirmed, selector.select(listOf(CueCandidate(confirmed, 0.94)), 5.0, 1033L))
    }

    @Test fun rejectsAmbiguousCueCandidates() {
        val selector = CueBallSelector()
        val candidates = listOf(
            CueCandidate(ShotPoint(100.0, 100.0), 0.88),
            CueCandidate(ShotPoint(120.0, 100.0), 0.84)
        )
        assertNull(selector.select(candidates, 5.0, 1000L))
    }

    @Test fun rejectsLargeFrameToFrameJump() {
        val selector = CueBallSelector()
        selector.select(listOf(CueCandidate(ShotPoint(100.0, 100.0), 0.95)), 5.0, 1000L)
        assertNull(selector.select(listOf(CueCandidate(ShotPoint(140.0, 100.0), 0.95)), 5.0, 1033L))
    }

    @Test fun expiredGapRequiresFreshConfirmation() {
        val selector = CueBallSelector()
        selector.select(listOf(CueCandidate(ShotPoint(100.0, 100.0), 0.95)), 5.0, 1000L)
        assertNull(selector.select(listOf(CueCandidate(ShotPoint(100.0, 100.0), 0.95)), 5.0, 1700L))
    }
}
