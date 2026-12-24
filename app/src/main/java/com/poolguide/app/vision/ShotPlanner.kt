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
        palette: IntArray,
        ballVelocities: List<BallVelocity> = emptyList()
    ): List<GuideLine> {
        if (right <= left || bottom <= top || ballRadius <= 0.0 || palette.isEmpty()) return emptyList()
        // Pocket mouths are inset from the cushion corners/edges; targeting the
        // raw table rectangle corners makes the object ball hit the rail, not the pocket.
        val inset = ballRadius * 1.35
        val pockets = listOf(
            ShotPoint(left + inset, top + inset),
            ShotPoint((left + right) / 2.0, top + inset),
            ShotPoint(right - inset, top + inset),
            ShotPoint(left + inset, bottom - inset),
            ShotPoint((left + right) / 2.0, bottom - inset),
            ShotPoint(right - inset, bottom - inset)
        )
        val output = ArrayList<GuideLine>()
        val blockers = allBalls.filter { distance(it, cue) > ballRadius * 1.4 }
        var colorIndex = 0
        var physicsGuideAdded = false

        // Rank targets by the easiest currently unobstructed direct pocket route.
        // This is a geometry heuristic; group assignment and official foul rules
        // still require reliable game-state input.
        val rankedTargets = objectBalls.take(12).sortedBy { target ->
            var best = Double.POSITIVE_INFINITY
            for (pocket in pockets) {
                val direction = unit(pocket.x - target.x, pocket.y - target.y) ?: continue
                val ghost = ShotPoint(target.x - direction.x * ballRadius * 2.0,
                    target.y - direction.y * ballRadius * 2.0)
                if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                if (isBlocked(target, pocket, blockers, ballRadius * 1.8, target)) continue
                best = min(best, distance(cue, ghost) + distance(target, pocket) * 0.45)
            }
            best
        }

        for (target in rankedTargets) {
            val color = palette[colorIndex++ % palette.size]
            for (pocket in pockets) {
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

                // Add one first-order multi-ball/cushion simulation as a secondary guide.
                // The physics engine is intentionally not used to invent spin or shot power.
                if (!physicsGuideAdded) {
                    val dx = ghost.x - cue.x
                    val dy = ghost.y - cue.y
                    val travel = hypot(dx, dy)
                    if (travel > EPS) {
                        val otherObjects = allBalls.filter {
                            distance(it, cue) > ballRadius * 1.4 && distance(it, target) > ballRadius * 1.4
                        }
                        val simulatedObjects = listOf(target) + otherObjects
                        fun measuredVelocity(point: ShotPoint): BallVelocity {
                            val index = allBalls.indexOfFirst { distance(it, point) < EPS }
                            return ballVelocities.getOrNull(index) ?: BallVelocity(0.0, 0.0)
                        }
                        val cueIndex = allBalls.indexOfFirst { distance(it, cue) < EPS }
                        val measuredCue = ballVelocities.getOrNull(cueIndex) ?: BallVelocity(0.0, 0.0)
                        val hasLiveMotion = measuredCue.speed > 18.0 ||
                            simulatedObjects.any { measuredVelocity(it).speed > 18.0 }
                        val frameRate = 30.0
                        val speed = max(ballRadius * 1.25, 4.0)
                        val simulated = PoolPhysics.simulate(
                            cue = cue,
                            objectBalls = simulatedObjects,
                            left = left, top = top, right = right, bottom = bottom,
                            ballRadius = ballRadius,
                            initialVx = if (hasLiveMotion) measuredCue.xPerSecond / frameRate else dx / travel * speed,
                            initialVy = if (hasLiveMotion) measuredCue.yPerSecond / frameRate else dy / travel * speed,
                            initialObjectVelocities = if (hasLiveMotion)
                                simulatedObjects.map { v -> measuredVelocity(v).let { BallVelocity(it.xPerSecond / frameRate, it.yPerSecond / frameRate) } }
                            else emptyList(),
                            maxSteps = 120
                        )
                        simulated.paths.filter { it.ballId <= 1 }.forEach { path ->
                            val samples = path.points.filterIndexed { index, _ -> index % 4 == 0 }
                            for (i in 0 until samples.size - 1) {
                                output.add(line(samples[i], samples[i + 1], color, 1.35f))
                            }
                        }
                        physicsGuideAdded = true
                    }
                }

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

            // One-cushion bank candidates, found by reflecting each pocket across a rail.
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
                    val ghost = ShotPoint(target.x - direction.x * ballRadius * 2.0,
                        target.y - direction.y * ballRadius * 2.0)
                    if (!inside(ghost, left, top, right, bottom, ballRadius)) continue
                    if (isBlocked(cue, ghost, blockers, ballRadius * 1.8, target)) continue
                    output.add(line(cue, ghost, color, 2.4f))
                    output.add(line(target, bounce, color, 2.5f))
                    output.add(line(bounce, pocket, color, 2.5f))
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
