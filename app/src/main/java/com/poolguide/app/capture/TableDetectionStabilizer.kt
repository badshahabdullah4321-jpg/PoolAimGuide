package com.poolguide.app.capture

/** Rejects one-frame guesses; accepts a rectangle only after repeated spatial agreement. */
class TableDetectionStabilizer(
    private val requiredFrames: Int = 6,
    private val coordinateTolerance: Float = 0.035f
) {
    private var anchor: TableDetection? = null
    private var stableCount = 0
    private var smoothedEdgePercent: Float? = null

    fun reset() {
        anchor = null
        stableCount = 0
        smoothedEdgePercent = null
    }

    fun update(scan: TableScanDiagnostics): TableScanDiagnostics {
        val priorEdge = smoothedEdgePercent
        smoothedEdgePercent = if (priorEdge == null) scan.edgePercent
            else priorEdge * 0.85f + scan.edgePercent * 0.15f
        val edge = smoothedEdgePercent ?: scan.edgePercent
        val candidate = scan.detection
        if (candidate == null) {
            anchor = null
            stableCount = 0
            return scan.copy(detection = null, edgePercent = edge, reason = "NO CANDIDATE 0/$requiredFrames • ${scan.reason}")
        }

        val previous = anchor
        val matches = previous != null &&
            kotlin.math.abs(previous.left - candidate.left) <= coordinateTolerance &&
            kotlin.math.abs(previous.top - candidate.top) <= coordinateTolerance &&
            kotlin.math.abs(previous.right - candidate.right) <= coordinateTolerance &&
            kotlin.math.abs(previous.bottom - candidate.bottom) <= coordinateTolerance

        if (matches) {
            stableCount++
            val n = stableCount.toFloat()
            anchor = TableDetection(
                previous!!.left + (candidate.left - previous.left) / n,
                previous.top + (candidate.top - previous.top) / n,
                previous.right + (candidate.right - previous.right) / n,
                previous.bottom + (candidate.bottom - previous.bottom) / n,
                previous.confidence + (candidate.confidence - previous.confidence) / n
            )
        } else {
            anchor = candidate
            stableCount = 1
        }

        val accepted = if (stableCount >= requiredFrames) anchor else null
        val reason = if (accepted != null) "STABLE GEOMETRY CANDIDATE"
            else "VERIFYING $stableCount/$requiredFrames • CANDIDATE"
        return scan.copy(detection = accepted, edgePercent = edge, reason = reason)
    }
}
