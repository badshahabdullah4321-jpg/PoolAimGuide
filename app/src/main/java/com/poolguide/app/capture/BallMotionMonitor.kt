package com.poolguide.app.capture

import kotlin.math.hypot

/**
 * Conservative shot-state detector. A new guide is permitted only after tracked
 * ball positions remain stable for several consecutive samples. A changed track
 * set (for example a newly potted ball) also restarts the settling window.
 */
class BallMotionMonitor(
    private val movementThreshold: Float = 0.004f,
    private val requiredStableFrames: Int = 4
) {
    private var previous: Map<Int, Pair<Float, Float>>? = null
    private var stableFrames = 0

    init {
        require(movementThreshold > 0f)
        require(requiredStableFrames > 0)
    }

    fun update(balls: List<TrackedBall>): Boolean {
        if (balls.isEmpty()) {
            previous = emptyMap()
            stableFrames = 0
            return false
        }
        val current = balls.associate { it.id to (it.ball.centerX to it.ball.centerY) }
        val prior = previous
        previous = current
        if (prior == null || prior.keys != current.keys) {
            stableFrames = 0
            return false
        }

        val moved = current.any { (id, point) ->
            val old = prior[id] ?: return@any true
            hypot(point.first - old.first, point.second - old.second) > movementThreshold
        }
        stableFrames = if (moved) 0 else stableFrames + 1
        return stableFrames >= requiredStableFrames
    }

    fun reset() {
        previous = null
        stableFrames = 0
    }
}
