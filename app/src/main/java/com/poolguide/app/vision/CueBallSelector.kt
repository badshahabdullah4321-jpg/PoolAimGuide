package com.poolguide.app.vision

import kotlin.math.hypot

data class CueCandidate(val center: ShotPoint, val score: Double)

/**
 * Fail-closed cue-ball selector. Requires a confident unique candidate and
 * two spatially consistent frames before allowing shot guidance.
 */
class CueBallSelector(
    private val minimumScore: Double = 0.62,
    private val minimumMargin: Double = 0.08,
    private val continuityRadiusMultiplier: Double = 3.5,
    private val confirmationFrames: Int = 2,
    private val maxGapMs: Long = 500L
) {
    private var previous: ShotPoint? = null
    private var previousAt: Long = 0L
    private var stableFrames = 0

    @Synchronized
    fun select(candidates: List<CueCandidate>, ballRadius: Double, nowMs: Long): ShotPoint? {
        if (ballRadius <= 0.0 || candidates.isEmpty()) {
            resetIfExpired(nowMs)
            return null
        }
        val ranked = candidates.sortedByDescending { it.score }
        val best = ranked.first()
        val runnerUp = ranked.getOrNull(1)?.score ?: 0.0
        if (!best.score.isFinite() || best.score < minimumScore ||
            best.score - runnerUp < minimumMargin) {
            resetIfExpired(nowMs)
            return null
        }

        val old = previous
        val continuous = old != null && nowMs >= previousAt &&
            nowMs - previousAt <= maxGapMs &&
            hypot(best.center.x - old.x, best.center.y - old.y) <= ballRadius * continuityRadiusMultiplier
        stableFrames = if (continuous) stableFrames + 1 else 1
        previous = best.center
        previousAt = nowMs
        return if (stableFrames >= confirmationFrames) best.center else null
    }

    @Synchronized
    fun reset() {
        previous = null
        previousAt = 0L
        stableFrames = 0
    }

    private fun resetIfExpired(nowMs: Long) {
        if (nowMs < previousAt || nowMs - previousAt > maxGapMs) reset()
    }
}
