package com.poolguide.app.vision

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Lightweight 2-D equal-mass pool-ball simulation in frame-pixel coordinates.
 * It is a first-order visual guide, not a calibrated spin/cloth model.
 */
data class PhysicsBall(val id: Int, val center: ShotPoint, val vx: Double = 0.0, val vy: Double = 0.0)
data class PhysicsPath(val ballId: Int, val points: List<ShotPoint>)
data class PhysicsResult(val paths: List<PhysicsPath>, val collisionCount: Int, val cushionCount: Int)

object PoolPhysics {
    fun simulate(
        cue: ShotPoint,
        objectBalls: List<ShotPoint>,
        left: Double, top: Double, right: Double, bottom: Double,
        ballRadius: Double,
        initialVx: Double, initialVy: Double,
        maxSteps: Int = 240,
        dt: Double = 1.0,
        friction: Double = 0.992,
        cushionRestitution: Double = 0.88,
        initialObjectVelocities: List<BallVelocity> = emptyList()
    ): PhysicsResult {
        require(right > left && bottom > top && ballRadius > 0.0)
        require(maxSteps > 0 && dt > 0.0)
        val r = ballRadius
        val balls = (listOf(PhysicsBall(0, cue, initialVx, initialVy)) +
            objectBalls.mapIndexed { index, point ->
                val velocity = initialObjectVelocities.getOrNull(index)
                PhysicsBall(index + 1, point, velocity?.xPerSecond ?: 0.0, velocity?.yPerSecond ?: 0.0)
            }).toMutableList()
        val points = balls.map { mutableListOf(it.center) }
        var collisions = 0
        var cushions = 0
        val minX = left + r; val maxX = right - r
        val minY = top + r; val maxY = bottom - r
        if (minX >= maxX || minY >= maxY) return PhysicsResult(emptyList(), 0, 0)

        for (step in 0 until maxSteps) {
            var moving = false
            for (i in balls.indices) {
                var b = balls[i]
                if (hypot(b.vx, b.vy) > 0.025) moving = true
                var x = b.center.x + b.vx * dt
                var y = b.center.y + b.vy * dt
                var vx = b.vx
                var vy = b.vy
                if (x < minX) { x = minX; vx = kotlin.math.abs(vx) * cushionRestitution; cushions++ }
                else if (x > maxX) { x = maxX; vx = -kotlin.math.abs(vx) * cushionRestitution; cushions++ }
                if (y < minY) { y = minY; vy = kotlin.math.abs(vy) * cushionRestitution; cushions++ }
                else if (y > maxY) { y = maxY; vy = -kotlin.math.abs(vy) * cushionRestitution; cushions++ }
                balls[i] = b.copy(center = ShotPoint(x, y), vx = vx, vy = vy)
            }
            // Equal-mass, near-elastic normal impulse; preserve each ball's tangential component.
            for (i in balls.indices) for (j in i + 1 until balls.size) {
                val a = balls[i]; val b = balls[j]
                val dx = b.center.x - a.center.x
                val dy = b.center.y - a.center.y
                val d = hypot(dx, dy)
                if (d < 1e-9 || d >= 2.0 * r) continue
                val nx = dx / d; val ny = dy / d
                val relative = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
                if (relative <= 0.0) continue
                val avn = a.vx * nx + a.vy * ny
                val bvn = b.vx * nx + b.vy * ny
                balls[i] = a.copy(vx = a.vx + (bvn - avn) * nx, vy = a.vy + (bvn - avn) * ny)
                balls[j] = b.copy(vx = b.vx + (avn - bvn) * nx, vy = b.vy + (avn - bvn) * ny)
                // Separate overlapping circles to avoid repeated contact at the same coordinates.
                val overlap = (2.0 * r - d) * 0.5
                balls[i] = balls[i].copy(center = ShotPoint(a.center.x - nx * overlap, a.center.y - ny * overlap))
                balls[j] = balls[j].copy(center = ShotPoint(b.center.x + nx * overlap, b.center.y + ny * overlap))
                collisions++
            }
            for (i in balls.indices) {
                val b = balls[i]
                points[i].add(b.center)
                balls[i] = b.copy(vx = b.vx * friction, vy = b.vy * friction)
            }
            if (!moving && balls.all { hypot(it.vx, it.vy) <= 0.025 }) break
        }
        return PhysicsResult(points.mapIndexed { index, path -> PhysicsPath(balls[index].id, path) }, collisions, cushions)
    }
}
