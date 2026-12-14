package com.poolguide.app.capture

import kotlin.math.abs

/** Short temporal consensus filter for noisy live-frame table candidates. */
class TableDetectionStabilizer(
    private val requiredFrames: Int = 6,
    private val coordinateTolerance: Float = 0.045f,
    private val windowSize: Int = 8,
    private val toleratedMissingFrames: Int = 2
) {
    private val history = ArrayDeque<TableDetection>()
    private var missingFrames = 0
    private var smoothedEdgePercent: Float? = null

    init {
        require(requiredFrames > 0)
        require(windowSize >= requiredFrames)
        require(coordinateTolerance > 0f)
    }

    fun reset() {
        history.clear()
        missingFrames = 0
        smoothedEdgePercent = null
    }

    fun update(scan: TableScanDiagnostics): TableScanDiagnostics {
        val priorEdge = smoothedEdgePercent
        smoothedEdgePercent = if (priorEdge == null) scan.edgePercent
            else priorEdge * 0.7f + scan.edgePercent * 0.3f
        val edge = smoothedEdgePercent ?: scan.edgePercent

        val candidate = scan.detection
        if (candidate == null) {
            missingFrames++
            if (missingFrames > toleratedMissingFrames) history.clear()
            val progress = bestCluster().size
            return scan.copy(
                detection = null,
                edgePercent = edge,
                reason = "SEARCHING TABLE $progress/$requiredFrames • ${scan.reason}"
            )
        }

        missingFrames = 0
        history.addLast(candidate)
        while (history.size > windowSize) history.removeFirst()

        val cluster = bestCluster()
        val accepted = if (cluster.size >= requiredFrames) medianDetection(cluster) else null
        val reason = if (accepted != null) "STABLE GEOMETRY CANDIDATE"
            else "VERIFYING ${cluster.size}/$requiredFrames • CANDIDATE"
        return scan.copy(detection = accepted, edgePercent = edge, reason = reason)
    }

    private fun bestCluster(): List<TableDetection> {
        val values = history.toList()
        var best = emptyList<TableDetection>()
        for (anchor in values) {
            val cluster = values.filter { closeTo(anchor, it) }
            if (cluster.size > best.size) best = cluster
        }
        return best
    }

    private fun closeTo(a: TableDetection, b: TableDetection): Boolean =
        abs(a.left - b.left) <= coordinateTolerance &&
            abs(a.top - b.top) <= coordinateTolerance &&
            abs(a.right - b.right) <= coordinateTolerance &&
            abs(a.bottom - b.bottom) <= coordinateTolerance

    private fun medianDetection(values: List<TableDetection>): TableDetection =
        TableDetection(
            median(values.map { it.left }),
            median(values.map { it.top }),
            median(values.map { it.right }),
            median(values.map { it.bottom }),
            median(values.map { it.confidence })
        )

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0)
            (sorted[middle - 1] + sorted[middle]) / 2f
        else sorted[middle]
    }
}
