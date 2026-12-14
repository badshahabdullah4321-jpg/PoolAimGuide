package com.poolguide.app.capture

import kotlin.math.hypot

enum class ShotOutcomeKind { NONE, POT_CONFIRMED_CANDIDATE, CUE_SCRATCH_CANDIDATE, SHOT_WITHOUT_POT, STATE_UNCERTAIN }

data class ShotOutcome(
    val kind: ShotOutcomeKind,
    val disappearedBallIds: Set<Int> = emptySet(),
    val movedBallIds: Set<Int> = emptySet(),
    val confidence: Float = 0f
)

/**
 * Compares stable pre-shot and post-shot snapshots. Disappearance is reported as
 * a candidate only after the tracker has dropped an ID and the remaining table
 * has settled; it is not treated as absolute proof of a pot.
 */
class ShotOutcomeTracker(
    private val movementThreshold: Float = 0.006f,
    private val requiredSettledFrames: Int = 3
) {
    private var baseline: Map<Int, BallCandidate>? = null
    private var previousFrame: Map<Int, BallCandidate>? = null
    private var movedIds = emptySet<Int>()
    private val lastSeenBeforeDisappearance = mutableMapOf<Int, BallCandidate>()
    private var moving = false
    private var settledFrames = 0

    fun update(
        balls: List<TrackedBall>,
        settled: Boolean,
        pocketLayout: PocketLayout = PocketLayout.DEFAULT
    ): ShotOutcome {
        val current = balls.associate { it.id to it.ball }
        val priorFrame = previousFrame
        if (priorFrame == null) {
            baseline = current
            previousFrame = current
            return ShotOutcome(ShotOutcomeKind.NONE)
        }

        val changed = current.keys != priorFrame.keys || current.any { (id, ball) ->
            val old = priorFrame[id] ?: return@any true
            hypot(ball.centerX - old.centerX, ball.centerY - old.centerY) > movementThreshold
        }
        if (changed) {
            (priorFrame.keys - current.keys).forEach { id -> priorFrame[id]?.let { lastSeenBeforeDisappearance[id] = it } }
            moving = true
            settledFrames = 0
            current.forEach { (id, fresh) ->
                val old = priorFrame[id] ?: return@forEach
                if (hypot(fresh.centerX - old.centerX, fresh.centerY - old.centerY) > movementThreshold) {
                    movedIds = movedIds + id
                }
            }
        } else if (moving && settled) {
            settledFrames++
        } else if (moving) {
            settledFrames = 0
        }
        previousFrame = current

        if (moving && settledFrames >= requiredSettledFrames) {
            val original = baseline.orEmpty()
            val disappeared = original.keys - current.keys
            val nearPocket = disappeared.filterTo(mutableSetOf()) { id ->
                val lastSeen = lastSeenBeforeDisappearance[id] ?: priorFrame[id] ?: original[id] ?: return@filterTo false
                isNearPocket(lastSeen.centerX, lastSeen.centerY, lastSeen.radius, pocketLayout)
            }
            val cueDisappeared = nearPocket.any { original[it]?.kind == BallKind.CUE }
            val objectDisappeared = nearPocket.any { original[it]?.kind != BallKind.CUE }
            val outcome = when {
                nearPocket.size > 1 -> ShotOutcome(ShotOutcomeKind.STATE_UNCERTAIN, nearPocket, movedIds, 0.35f)
                cueDisappeared -> ShotOutcome(ShotOutcomeKind.CUE_SCRATCH_CANDIDATE, nearPocket, movedIds, 0.78f)
                objectDisappeared -> ShotOutcome(ShotOutcomeKind.POT_CONFIRMED_CANDIDATE, nearPocket, movedIds, 0.74f)
                disappeared.isNotEmpty() -> ShotOutcome(ShotOutcomeKind.STATE_UNCERTAIN, disappeared, movedIds, 0.30f)
                movedIds.isNotEmpty() -> ShotOutcome(ShotOutcomeKind.SHOT_WITHOUT_POT, emptySet(), movedIds, 0.65f)
                else -> ShotOutcome(ShotOutcomeKind.STATE_UNCERTAIN)
            }
            baseline = current
            moving = false
            settledFrames = 0
            movedIds = emptySet()
            lastSeenBeforeDisappearance.clear()
            return outcome
        }

        if (!moving) baseline = current
        return ShotOutcome(ShotOutcomeKind.NONE)
    }

    private fun isNearPocket(x: Float, y: Float, radius: Float, layout: PocketLayout): Boolean =
        layout.nearestPocketDistance(x, y) <= maxOf(0.06f, radius * 2.8f)

    fun reset() {
        baseline = null
        previousFrame = null
        movedIds = emptySet()
        lastSeenBeforeDisappearance.clear()
        moving = false
        settledFrames = 0
    }
}
