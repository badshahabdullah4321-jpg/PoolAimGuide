package com.poolguide.app.vision

import org.junit.Assert.assertTrue
import org.junit.Test

class PoolPhysicsTest {
    @Test fun cueBallTransfersMotionToObjectBall() {
        val result = PoolPhysics.simulate(
            cue = ShotPoint(20.0, 50.0),
            objectBalls = listOf(ShotPoint(40.0, 50.0)),
            left = 0.0, top = 0.0, right = 100.0, bottom = 60.0,
            ballRadius = 3.0, initialVx = 5.0, initialVy = 0.0,
            maxSteps = 80
        )
        assertTrue(result.collisionCount > 0)
        val objectPath = result.paths.first { it.ballId == 1 }
        assertTrue(objectPath.points.last().x > 40.0)
    }

    @Test fun cueBallReflectsFromCushion() {
        val result = PoolPhysics.simulate(
            cue = ShotPoint(50.0, 20.0), objectBalls = emptyList(),
            left = 0.0, top = 0.0, right = 100.0, bottom = 60.0,
            ballRadius = 3.0, initialVx = 0.0, initialVy = -5.0,
            maxSteps = 20
        )
        assertTrue(result.cushionCount > 0)
        assertTrue(result.paths.first().points.last().y > 3.0)
    }
}
