package com.poolguide.app.capture

import org.junit.Assert.*
import org.junit.Test

class ShotOutcomeTrackerTest {
    private fun ball(id: Int, x: Float, kind: BallKind) =
        TrackedBall(id, BallCandidate(x, 0.5f, 0.02f, 0.95f, kind))

    @Test fun reportsObjectDisappearanceOnlyAfterSettling() {
        val tracker = ShotOutcomeTracker(requiredSettledFrames = 2)
        val before = listOf(ball(1, 0.2f, BallKind.CUE), ball(2, 0.95f, BallKind.SOLID))
        assertEquals(ShotOutcomeKind.NONE, tracker.update(before, false).kind)
        val moved = listOf(ball(1, 0.3f, BallKind.CUE))
        assertEquals(ShotOutcomeKind.NONE, tracker.update(moved, false).kind)
        assertEquals(ShotOutcomeKind.NONE, tracker.update(moved, true).kind)
        val result = tracker.update(moved, true)
        assertEquals(ShotOutcomeKind.POT_CONFIRMED_CANDIDATE, result.kind)
        assertTrue(result.disappearedBallIds.contains(2))
    }

    @Test fun distinguishesCueScratchCandidate() {
        val tracker = ShotOutcomeTracker(requiredSettledFrames = 1)
        val before = listOf(ball(1, 0.02f, BallKind.CUE), ball(2, 0.5f, BallKind.STRIPED))
        tracker.update(before, false)
        val after = listOf(ball(2, 0.55f, BallKind.STRIPED))
        tracker.update(after, false)
        assertEquals(ShotOutcomeKind.CUE_SCRATCH_CANDIDATE, tracker.update(after, true).kind)
    }

    @Test fun noDisappearanceReportsShotWithoutPot() {
        val tracker = ShotOutcomeTracker(requiredSettledFrames = 1)
        val before = listOf(ball(1, 0.2f, BallKind.CUE), ball(2, 0.5f, BallKind.SOLID))
        tracker.update(before, false)
        val after = listOf(ball(1, 0.25f, BallKind.CUE), ball(2, 0.55f, BallKind.SOLID))
        tracker.update(after, false)
        assertEquals(ShotOutcomeKind.SHOT_WITHOUT_POT, tracker.update(after, true).kind)
    }
}
