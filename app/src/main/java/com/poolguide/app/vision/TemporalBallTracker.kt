package com.poolguide.app.vision

import kotlin.math.hypot

/** Estimated image-plane velocity in pixels per second. */
data class BallVelocity(val xPerSecond: Double, val yPerSecond: Double) {
    val speed: Double get() = hypot(xPerSecond, yPerSecond)
}

/**
 * Short-window centre stabilizer and conservative image-plane motion estimator.
 * Associations use nearest-neighbour distance; no missing ball is fabricated.
 * Velocity is only reported for detections matched across consecutive frames.
 */
class TemporalBallTracker(
    private val smoothing: Double = 0.32,
    private val maxGapMs: Long = 450L
) {
    private var previous: List<ShotPoint> = emptyList()
    private var lastTimestampMs: Long = Long.MIN_VALUE

    /** Aligned with the most recent update() result; unmatched/new detections have zero velocity. */
    @Volatile
    var lastVelocities: List<BallVelocity> = emptyList()
        private set

    init {
        require(smoothing in 0.0..1.0)
        require(maxGapMs > 0L)
    }

    @Synchronized
    fun update(detections: List<ShotPoint>, timestampMs: Long, maxMatchDistance: Double): List<ShotPoint> {
        require(maxMatchDistance >= 0.0)
        val elapsedMs = if (lastTimestampMs == Long.MIN_VALUE) 0L else timestampMs - lastTimestampMs
        if (lastTimestampMs == Long.MIN_VALUE || elapsedMs <= 0L ||
            elapsedMs > maxGapMs || detections.isEmpty()) {
            previous = detections.toList()
            lastTimestampMs = timestampMs
            lastVelocities = List(detections.size) { BallVelocity(0.0, 0.0) }
            return detections.toList()
        }

        data class Match(val distance: Double, val current: Int, val old: Int)
        val matches = ArrayList<Match>()
        detections.forEachIndexed { ci, current ->
            previous.forEachIndexed { oi, old ->
                val d = hypot(current.x - old.x, current.y - old.y)
                if (d <= maxMatchDistance) matches.add(Match(d, ci, oi))
            }
        }
        matches.sortBy { it.distance }
        val usedCurrent = HashSet<Int>()
        val usedOld = HashSet<Int>()
        val matchedOld = HashMap<Int, ShotPoint>()
        for (match in matches) {
            if (match.current in usedCurrent || match.old in usedOld) continue
            usedCurrent.add(match.current)
            usedOld.add(match.old)
            matchedOld[match.current] = previous[match.old]
        }

        val output = detections.mapIndexed { index, point ->
            val old = matchedOld[index] ?: return@mapIndexed point
            ShotPoint(
                old.x * smoothing + point.x * (1.0 - smoothing),
                old.y * smoothing + point.y * (1.0 - smoothing)
            )
        }
        val seconds = elapsedMs / 1000.0
        lastVelocities = output.mapIndexed { index, point ->
            val old = matchedOld[index]
            if (old == null) BallVelocity(0.0, 0.0)
            else BallVelocity((point.x - old.x) / seconds, (point.y - old.y) / seconds)
        }
        previous = output
        lastTimestampMs = timestampMs
        return output
    }

    @Synchronized
    fun reset() {
        previous = emptyList()
        lastVelocities = emptyList()
        lastTimestampMs = Long.MIN_VALUE
    }
}
