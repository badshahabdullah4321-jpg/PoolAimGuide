package com.poolguide.app.capture

import kotlin.math.hypot

data class TrackedBall(val id: Int, val ball: BallCandidate)
data class AimGuide(
    val cueX: Float,
    val cueY: Float,
    val ghostX: Float,
    val ghostY: Float,
    val objectX: Float,
    val objectY: Float,
    val pocketX: Float,
    val pocketY: Float,
    val score: Float
)

/** Nearest-neighbour frame association with a short miss grace period. */
class BallTracker(
    private val maxDistance: Float = 0.075f,
    private val maxMisses: Int = 3,
    private val smoothing: Float = 0.65f
) {
    private data class Track(var id: Int, var ball: BallCandidate, var misses: Int = 0)
    private val tracks = mutableListOf<Track>()
    private var nextId = 1

    fun update(detections: List<BallCandidate>): List<TrackedBall> {
        val unmatched = detections.indices.toMutableSet()
        tracks.forEach { it.misses++ }
        for (track in tracks) {
            var bestIndex = -1
            var bestDistance = maxDistance
            for (index in unmatched) {
                val candidate = detections[index]
                val distance = hypot(candidate.centerX - track.ball.centerX, candidate.centerY - track.ball.centerY)
                if (distance < bestDistance) { bestDistance = distance; bestIndex = index }
            }
            if (bestIndex >= 0) {
                val fresh = detections[bestIndex]
                val old = track.ball
                track.ball = fresh.copy(
                    centerX = old.centerX * smoothing + fresh.centerX * (1f - smoothing),
                    centerY = old.centerY * smoothing + fresh.centerY * (1f - smoothing),
                    radius = old.radius * smoothing + fresh.radius * (1f - smoothing)
                )
                track.misses = 0
                unmatched.remove(bestIndex)
            }
        }
        tracks.removeAll { it.misses > maxMisses }
        unmatched.forEach { index -> tracks += Track(nextId++, detections[index]) }
        return tracks.filter { it.misses == 0 }.map { TrackedBall(it.id, it.ball) }
    }

    fun reset() { tracks.clear(); nextId = 1 }
}

/** Deterministic direct-pocket ghost-ball guide; does not yet model collisions or banks. */
object AimPlanner {
    // Six pocket centers in normalized table coordinates.
    private val pockets = listOf(
        0f to 0f, 0.5f to 0f, 1f to 0f,
        0f to 1f, 0.5f to 1f, 1f to 1f
    )

    fun plan(balls: List<BallCandidate>, tableWidthPx: Float, tableHeightPx: Float): AimGuide? {
        val cue = balls.filter { it.kind == BallKind.CUE }.maxByOrNull { it.confidence } ?: return null
        val objects = balls.filter { it.kind != BallKind.CUE && it.confidence >= 0.45f }
        if (objects.isEmpty() || tableWidthPx <= 0f || tableHeightPx <= 0f) return null
        val radiusPx = cue.radius * tableWidthPx
        var best: AimGuide? = null
        for (obj in objects) {
            if (hypot((obj.centerX-cue.centerX)*tableWidthPx, (obj.centerY-cue.centerY)*tableHeightPx) < radiusPx*2.1f) continue
            for ((px, py) in pockets) {
                val ox = obj.centerX * tableWidthPx
                val oy = obj.centerY * tableHeightPx
                val dx = px * tableWidthPx - ox
                val dy = py * tableHeightPx - oy
                val length = hypot(dx, dy)
                if (length < radiusPx * 3f) continue
                val ux = dx / length
                val uy = dy / length
                val gx = (ox - ux * radiusPx * 2f) / tableWidthPx
                val gy = (oy - uy * radiusPx * 2f) / tableHeightPx
                if (gx !in 0f..1f || gy !in 0f..1f) continue
                val cueX = cue.centerX * tableWidthPx
                val cueY = cue.centerY * tableHeightPx
                val ghostX = gx * tableWidthPx
                val ghostY = gy * tableHeightPx
                val blocked = balls.any { obstacle ->
                    if (obstacle === cue || obstacle === obj) false
                    else {
                        val bx = obstacle.centerX * tableWidthPx
                        val by = obstacle.centerY * tableHeightPx
                        val clearance = radiusPx + obstacle.radius * tableWidthPx * 1.5f
                        pointSegmentDistance(bx, by, cueX, cueY, ghostX, ghostY) < clearance ||
                            pointSegmentDistance(bx, by, ox, oy, px * tableWidthPx, py * tableHeightPx) < clearance
                    }
                }
                if (blocked) continue
                val cueDistance = hypot(ghostX-cueX, ghostY-cueY)
                val score = cueDistance + length * 0.45f
                val guide = AimGuide(cue.centerX,cue.centerY,gx,gy,obj.centerX,obj.centerY,px,py,score)
                if (best == null || score < best!!.score) best = guide
            }
        }
        return best
    }

    private fun pointSegmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0001f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
