package com.poolguide.app.vision

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Temporal gate and smoother for the classical cue-stick line estimate.
 * Requires repeated, direction-consistent evidence before exposing a line.
 */
class CueStickTracker(
    private val confirmationFrames: Int = 3,
    private val maxGapMs: Long = 180L,
    private val maxAngleChangeRadians: Double = Math.toRadians(22.0),
    private val smoothing: Double = 0.38
) {
    private var previous: GuideLine? = null
    private var previousAt = 0L
    private var stableFrames = 0

    @Synchronized
    fun update(candidate: GuideLine?, nowMs: Long): GuideLine? {
        if (candidate == null || !valid(candidate)) {
            if (nowMs < previousAt || nowMs - previousAt > maxGapMs) reset()
            return null
        }
        val old = previous
        val continuous = old != null &&
            nowMs >= previousAt &&
            nowMs - previousAt <= maxGapMs &&
            angleDifference(angle(old), angle(candidate)) <= maxAngleChangeRadians &&
            endpointDistance(old, candidate) <= maxOf(24.0, length(old) * 0.45)

        if (!continuous) {
            previous = candidate
            stableFrames = 1
        } else {
            previous = blend(old!!, candidate)
            stableFrames++
        }
        previousAt = nowMs
        return if (stableFrames >= confirmationFrames) previous else null
    }

    @Synchronized
    fun reset() {
        previous = null
        previousAt = 0L
        stableFrames = 0
    }

    private fun valid(line: GuideLine): Boolean {
        return line.x1.isFinite() && line.y1.isFinite() &&
            line.x2.isFinite() && line.y2.isFinite() &&
            length(line) >= 1.0
    }

    private fun length(line: GuideLine) =
        hypot((line.x2 - line.x1).toDouble(), (line.y2 - line.y1).toDouble())

    private fun angle(line: GuideLine) =
        atan2((line.y2 - line.y1).toDouble(), (line.x2 - line.x1).toDouble())

    private fun angleDifference(a: Double, b: Double): Double {
        val delta = atan2(sin(b - a), cos(b - a))
        return kotlin.math.abs(delta)
    }

    private fun endpointDistance(a: GuideLine, b: GuideLine): Double =
        hypot((a.x1 - b.x1).toDouble(), (a.y1 - b.y1).toDouble())

    private fun blend(a: GuideLine, b: GuideLine): GuideLine {
        val keep = 1.0 - smoothing
        return GuideLine(
            (a.x1 * keep + b.x1 * smoothing).toFloat(),
            (a.y1 * keep + b.y1 * smoothing).toFloat(),
            (a.x2 * keep + b.x2 * smoothing).toFloat(),
            (a.y2 * keep + b.y2 * smoothing).toFloat(),
            b.color,
            b.width
        )
    }
}
