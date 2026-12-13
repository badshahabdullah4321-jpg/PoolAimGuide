package com.poolguide.app.vision

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic 2-D shot geometry. Coordinates are screen pixels in the captured frame.
 * This planner assumes the caller has supplied correctly detected ball centres and table rails.
 */
data class ShotPoint(val x: Double, val y: Double)

object ShotPlanner {
    private const val EPS = 1e-6

    fun plan(
        cue: ShotPoint,
        objectBalls: List<ShotPoint>,
        allBalls: List<ShotPoint>,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        ballRadius: Double,
        palette: IntArray
    ): List<GuideLine> {
        if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite() ||
            right <= left || bottom <= top || !ballRadius.isFinite() || ballRadius <= 0.0 || palette.isEmpty()) return emptyList()
        if (!cue.x.isFinite() || !cue.y.isFinite() || !inside(cue, left, top, right, bottom, ballRadius)) return emptyList()
        if (objectBalls.any { !it.x.isFinite() || !it.y.isFinite() } ||
            allBalls.any { !it.x.isFinite() || !it.y.isFinite() }) return emptyList()
        val validObjects = objectBalls.filter { inside(it, left, top, right, bottom, ballRadius) }
        if (validObjects.isEmpty()) return emptyList()
        val pockets = listOf(
            ShotPoint(left, top), ShotPoint((left + right) / 2.0, top), ShotPoint(right, top),
            ShotPoint(left, bottom), ShotPoint((left + right) / 2.0, bottom), ShotPoint(right, bottom)
        )
        val output = ArrayList<GuideLine>()
        val blockers = allBalls.filter { inside(it, left, top, right, bottom, ballRadius) && distance(it, cue) > ballRadius * 1.4 }
        var colorIndex = 0
        var directOptions = 0
        var bankOptions = 0

        // Prefer nearby targets and pockets, then cap the displayed choices.
        // Drawing every target-to-pocket permutation creates hundreds of overlapping
        // lines and makes the overlay unusable on a phone screen.
        for (target in validObjects.sortedBy { distance(cue, it) }.take(12)) {
            val color = palette[colorIndex++ % palette.size]
            var directAddedForTarget = false
            for (pocket in pockets.sortedBy { distance(target, it) }) {
                if (directOptions >= 4 || directAddedForTarget) break
                val objectDirection = unit(pocket.x - target.x, pocket.y - target.y) ?: continue
                val ghost = ShotPoint(target.x - objectDirection.x * ballRadius * 2.0,
                    target.y - objectDirection.y * ballRadius * 2.0)
                if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                if (isBlocked(target, pocket, blockers, ballRadius * 1.8, target)) continue

                // Cue-ball approach to the ghost-ball contact point.
                output.add(line(cue, ghost, color, 3.2f))
                // Object-ball path to the selected pocket.
                output.add(line(target, pocket, color, 3.0f))
                directAddedForTarget = true
                directOptions++

                // First-order tangent path of the cue ball after an ideal full-ball collision.
                val approach = unit(ghost.x - cue.x, ghost.y - cue.y)
                if (approach != null) {
                    val dot = approach.x * objectDirection.x + approach.y * objectDirection.y
                    val tangentX = approach.x - dot * objectDirection.x
                    val tangentY = approach.y - dot * objectDirection.y
                    val tangent = unit(tangentX, tangentY)
                    if (tangent != null) {
                        val length = max(ballRadius * 3.0, min(distance(cue, ghost) * 0.65, ballRadius * 10.0))
                        val end = ShotPoint(ghost.x + tangent.x * length, ghost.y + tangent.y * length)
                        output.add(line(ghost, end, color, 1.8f))
                    }
                }
            }

            // Keep at most two one-cushion alternatives across the full overlay.
            // These are lower-priority than clear direct shots.
            for (pocket in pockets.sortedBy { distance(target, it) }) {
                if (bankOptions >= 2) break
                val reflectedTargets = listOf(
                    ShotPoint(pocket.x, 2.0 * top - pocket.y),
                    ShotPoint(pocket.x, 2.0 * bottom - pocket.y),
                    ShotPoint(2.0 * left - pocket.x, pocket.y),
                    ShotPoint(2.0 * right - pocket.x, pocket.y)
                )
                for (reflected in reflectedTargets) {
                    if (bankOptions >= 2) break
                    val bounce = segmentRailIntersection(target, reflected, left, top, right, bottom) ?: continue
                    if (distance(bounce, target) < ballRadius * 2.0 || distance(bounce, pocket) < ballRadius * 2.0) continue
                    if (isBlocked(target, bounce, blockers, ballRadius * 1.8, target)) continue
                    if (isBlocked(bounce, pocket, blockers, ballRadius * 1.8, target)) continue
                    val direction = unit(pocket.x - bounce.x, pocket.y - bounce.y) ?: continue
                    val ghost = ShotPoint(target.x - direction.x * ballRadius * 2.0,
                        target.y - direction.y * ballRadius * 2.0)
                    if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                    if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                    output.add(line(cue, ghost, color, 2.4f))
                    output.add(line(target, bounce, color, 2.5f))
                    output.add(line(bounce, pocket, color, 2.5f))
                    bankOptions++
                }
            }
        }
        return output
    }

    private fun segmentRailIntersection(a: ShotPoint, b: ShotPoint, l: Double, t: Double, r: Double, bot: Double): ShotPoint? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val candidates = ArrayList<Pair<Double, ShotPoint>>()
        if (abs(dx) > EPS) {
            val xTs = listOf(l, r)
            for (x in xTs) {
                val q = (x - a.x) / dx
                val y = a.y + q * dy
                if (q > EPS && q < 1.0 - EPS && y >= t - EPS && y <= bot + EPS) candidates.add(q to ShotPoint(x, y))
            }
        }
        if (abs(dy) > EPS) {
            for (y in listOf(t, bot)) {
                val q = (y - a.y) / dy
                val x = a.x + q * dx
                if (q > EPS && q < 1.0 - EPS && x >= l - EPS && x <= r + EPS) candidates.add(q to ShotPoint(x, y))
            }
        }
        return candidates.minByOrNull { it.first }?.second
    }

    private fun isBlocked(a: ShotPoint, b: ShotPoint, balls: List<ShotPoint>, clearance: Double, excluded: ShotPoint): Boolean {
        return balls.any { ball ->
            if (distance(ball, excluded) < EPS) false
            else distanceToSegment(ball, a, b) < clearance
        }
    }

    private fun distanceToSegment(p: ShotPoint, a: ShotPoint, b: ShotPoint): Double {
        val dx = b.x - a.x; val dy = b.y - a.y
        val denom = dx * dx + dy * dy
        if (denom < EPS) return distance(p, a)
        val q = (((p.x - a.x) * dx + (p.y - a.y) * dy) / denom).coerceIn(0.0, 1.0)
        return distance(p, ShotPoint(a.x + q * dx, a.y + q * dy))
    }

    private fun inside(p: ShotPoint, l: Double, t: Double, r: Double, b: Double, margin: Double) =
        p.x >= l + margin && p.x <= r - margin && p.y >= t + margin && p.y <= b - margin

    private fun unit(x: Double, y: Double): ShotPoint? {
        val length = hypot(x, y)
        return if (length < EPS) null else ShotPoint(x / length, y / length)
    }

    private fun distance(a: ShotPoint, b: ShotPoint) = hypot(a.x - b.x, a.y - b.y)

    private fun line(a: ShotPoint, b: ShotPoint, color: Int, width: Float) =
        GuideLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), color, width)
}
