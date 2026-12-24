package com.poolguide.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalBallTrackerTest {
    @Test fun dampsSmallCentreJitter() {
        val tracker = TemporalBallTracker(smoothing = 0.5)
        tracker.update(listOf(ShotPoint(20.0, 20.0)), 100L, 10.0)
        val next = tracker.update(listOf(ShotPoint(22.0, 20.0)), 150L, 10.0).single()
        assertEquals(21.0, next.x, 0.0001)
    }

    @Test fun estimatesVelocityFromMatchedFramesInPixelsPerSecond() {
        val tracker = TemporalBallTracker(smoothing = 0.0)
        tracker.update(listOf(ShotPoint(20.0, 20.0)), 100L, 10.0)
        tracker.update(listOf(ShotPoint(26.0, 23.0)), 200L, 10.0)
        val velocity = tracker.lastVelocities.single()
        assertEquals(60.0, velocity.xPerSecond, 0.0001)
        assertEquals(30.0, velocity.yPerSecond, 0.0001)
        assertEquals(kotlin.math.hypot(60.0, 30.0), velocity.speed, 0.0001)
    }

    @Test fun unmatchedDetectionHasNoInventedVelocity() {
        val tracker = TemporalBallTracker(smoothing = 0.0)
        tracker.update(listOf(ShotPoint(10.0, 10.0)), 100L, 5.0)
        tracker.update(listOf(ShotPoint(80.0, 80.0)), 150L, 5.0)
        assertEquals(0.0, tracker.lastVelocities.single().speed, 0.0001)
    }

    @Test fun velocityResetsAfterLongGap() {
        val tracker = TemporalBallTracker(smoothing = 0.0, maxGapMs = 200L)
        tracker.update(listOf(ShotPoint(20.0, 20.0)), 100L, 10.0)
        tracker.update(listOf(ShotPoint(22.0, 20.0)), 400L, 10.0)
        assertEquals(0.0, tracker.lastVelocities.single().speed, 0.0001)
    }

    @Test fun doesNotReuseStaleTrackAfterLongGap() {
        val tracker = TemporalBallTracker(smoothing = 0.5, maxGapMs = 200L)
        tracker.update(listOf(ShotPoint(20.0, 20.0)), 100L, 10.0)
        val next = tracker.update(listOf(ShotPoint(22.0, 20.0)), 400L, 10.0).single()
        assertEquals(22.0, next.x, 0.0001)
    }

    @Test fun keepsDetectionOrderAndDoesNotInventMissingBalls() {
        val tracker = TemporalBallTracker()
        tracker.update(listOf(ShotPoint(10.0, 10.0), ShotPoint(80.0, 80.0)), 100L, 20.0)
        val next = tracker.update(listOf(ShotPoint(12.0, 10.0)), 120L, 20.0)
        assertEquals(1, next.size)
        assertTrue(next.single().x < 12.0)
        assertEquals(1, tracker.lastVelocities.size)
    }
}
