package com.poolguide.app.vision

import kotlin.math.hypot

/**
 * Short-window centre stabilizer. Associates detections by nearest-neighbour
 * distance and damps small detector jitter without holding stale balls on screen.
 * It is not a motion/velocity estimator and never fabricates missing detections.
 */
class TemporalBallTracker(
    private val smoothing: Double = 0.32,
    private val maxGapMs: Long = 450L
) {
    private var previous: List<ShotPoint> = emptyList()
    private var lastTimestampMs: Long = Long.MIN_VALUE

    init {
        require(smoothing in 0.0..1.0)
        require(maxGapMs > 0L)
    }

    @Synchronized
    fun update(detections: List<ShotPoint>, timestampMs: Long, maxMatchDistance: Double): List<ShotPoint> {
        require(maxMatchDistance >= 0.0)
        if (lastTimestampMs == Long.MIN_VALUE || timestampMs < lastTimestampMs ||
            timestampMs - lastTimestampMs > maxGapMs || detections.isEmpty()) {
            previous = detections.toList()
            lastTimestampMs = timestampMs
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
            if (usedCurrent.add(match.current) && usedOld.add(match.old)) {
                matchedOld[match.current] = previous[match.old]
            } else {
                usedCurrent.remove(match.current)
            }
        }

        val output = detections.mapIndexed { index, point ->
            val old = matchedOld[index] ?: return@mapIndexed point
            ShotPoint(
                old.x * smoothing + point.x * (1.0 - smoothing),
                old.y * smoothing + point.y * (1.0 - smoothing)
            )
        }
        previous = output
        lastTimestampMs = timestampMs
        return output
    }

    @Synchronized
    fun reset() {
        previous = emptyList()
        lastTimestampMs = Long.MIN_VALUE
    }
}
