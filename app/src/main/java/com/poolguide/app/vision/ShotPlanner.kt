package com.poolguide.app.vision

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic 2-D shot geometry. Coordinates are screen pixels in the captured frame.
 *
 * Candidate selection follows the graph/shortest-valid-path approach used by the
 * MIT-licensed Brandon Abela 8-Ball-Pool-Analysis project, adapted independently
 * for this Android overlay. It is geometry, not a trained AI model.
 */
data class ShotPoint(val x: Double, val y: Double)

object ShotPlanner {
    private const val EPS = 1e-6

    private data class Candidate(val score: Double, val lines: List<GuideLine>)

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
        if (right <= left || bottom <= top || ballRadius <= 0.0 || palette.isEmpty()) return emptyList()
        val pockets = listOf(
            ShotPoint(left, top), ShotPoint((left + right) / 2.0, top), ShotPoint(right, top),
            ShotPoint(left, bottom), ShotPoint((left + right) / 2.0, bottom), ShotPoint(right, bottom)
        )
        val blockers = allBalls.filter { distance(it, cue) > ballRadius * 1.4 }
        val output = ArrayList<GuideLine>()

        // Select the lowest-cost clear route per object ball rather than drawing
        // every mathematically possible pocket route over the live game.
        for ((targetIndex, target) in objectBalls.take(12).withIndex()) {
            val color = palette[targetIndex % palette.size]
            val candidates = ArrayList<Candidate>()

            for (pocket in pockets) {
                val objectDirection = unit(pocket.x - target.x, pocket.y - target.y) ?: continue
                val ghost = ShotPoint(
                    target.x - objectDirection.x * ballRadius * 2.0,
                    target.y - objectDirection.y * ballRadius * 2.0
                )
                if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                if (isBlocked(target, pocket, blockers, ballRadius * 1.8, target)) continue

                val routeCost = distance(cue, ghost) + distance(target, pocket)
                val lines = ArrayList<GuideLine>()
                lines.add(line(cue, ghost, color, 3.2f))
                lines.add(line(target, pocket, color, 3.0f))

                // First-order tangent path of the cue ball after an ideal collision.
                val approach = unit(ghost.x - cue.x, ghost.y - cue.y)
                if (approach != null) {
                    val dot = approach.x * objectDirection.x + approach.y * objectDirection.y
                    val tangent = unit(
                        approach.x - dot * objectDirection.x,
                        approach.y - dot * objectDirection.y
                    )
                    if (tangent != null) {
                        val length = max(ballRadius * 3.0, min(distance(cue, ghost) * 0.65, ballRadius * 10.0))
                        lines.add(line(
                            ghost,
                            ShotPoint(ghost.x + tangent.x * length, ghost.y + tangent.y * length),
                            color,
                            1.8f
                        ))
                    }
                }
                candidates.add(Candidate(routeCost, lines))
            }

            // One-cushion candidates use reflected-pocket geometry. A small cost
            // penalty makes a clear direct route preferable when both are viable.
            for (pocket in pockets) {
                val reflectedTargets = listOf(
                    ShotPoint(pocket.x, 2.0 * top - pocket.y),
                    ShotPoint(pocket.x, 2.0 * bottom - pocket.y),
                    ShotPoint(2.0 * left - pocket.x, pocket.y),
                    ShotPoint(2.0 * right - pocket.x, pocket.y)
                )
                for (reflected in reflectedTargets) {
                    val bounce = segmentRailIntersection(target, reflected, left, top, right, bottom) ?: continue
                    if (distance(bounce, target) < ballRadius * 2.0 || distance(bounce, pocket) < ballRadius * 2.0) continue
                    if (isBlocked(target, bounce, blockers, ballRadius * 1.8, target)) continue
                    if (isBlocked(bounce, pocket, blockers, ballRadius * 1.8, target)) continue
                    val direction = unit(pocket.x - bounce.x, pocket.y - bounce.y) ?: continue
                    val ghost = ShotPoint(
                        target.x - direction.x * ballRadius * 2.0,
                        target.y - direction.y * ballRadius * 2.0
                    )
                    if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                    if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                    val lines = listOf(
                        line(cue, ghost, color, 2.4f),
                        line(target, bounce, color, 2.5f),
                        line(bounce, pocket, color, 2.5f)
                    )
                    val routeCost = (distance(cue, ghost) + distance(target, bounce) + distance(bounce, pocket)) * 1.15
                    candidates.add(Candidate(routeCost, lines))
                }
            }

            candidates.minByOrNull { it.score }?.let { output.addAll(it.lines) }
        }
        return output.filter {
            it.x1.isFinite() && it.y1.isFinite() && it.x2.isFinite() && it.y2.isFinite()
        }
    }

    private fun segmentRailIntersection(a: ShotPoint, b: ShotPoint, l: Double, t: Double, r: Double, bot: Double): ShotPoint? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val candidates = ArrayList<Pair<Double, ShotPoint>>()
        if (abs(dx) > EPS) {
            for (x in listOf(l, r)) {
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
        val dx = b.x - a.x
        val dy = b.y - a.y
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
