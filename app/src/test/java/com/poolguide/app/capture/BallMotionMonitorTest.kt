package com.poolguide.app.capture

import org.junit.Assert.*
import org.junit.Test

class BallMotionMonitorTest {
    private fun tracked(id: Int, x: Float, y: Float) =
        TrackedBall(id, BallCandidate(x, y, 0.02f, 0.9f, BallKind.SOLID))

    @Test fun requiresSeveralStableFramesBeforeGuideIsAllowed() {
        val monitor = BallMotionMonitor(requiredStableFrames = 3)
        val frame = listOf(tracked(1, 0.2f, 0.3f))
        assertFalse(monitor.update(frame)) // first observation
        assertFalse(monitor.update(frame))
        assertFalse(monitor.update(frame))
        assertTrue(monitor.update(frame))
    }

    @Test fun movementResetsSettlingWindow() {
        val monitor = BallMotionMonitor(requiredStableFrames = 2)
        val first = listOf(tracked(1, 0.2f, 0.3f))
        assertFalse(monitor.update(first))
        assertFalse(monitor.update(first))
        assertTrue(monitor.update(first))
        assertFalse(monitor.update(listOf(tracked(1, 0.25f, 0.3f))))
        assertFalse(monitor.update(listOf(tracked(1, 0.25f, 0.3f))))
        assertTrue(monitor.update(listOf(tracked(1, 0.25f, 0.3f))))
    }

    @Test fun aPottedOrNewlyTrackedBallRestartsSettlingWindow() {
        val monitor = BallMotionMonitor(requiredStableFrames = 1)
        val one = listOf(tracked(1, 0.2f, 0.3f))
        assertFalse(monitor.update(one))
        assertTrue(monitor.update(one))
        assertFalse(monitor.update(listOf(tracked(1, 0.2f, 0.3f), tracked(2, 0.7f, 0.4f))))
    }
}
