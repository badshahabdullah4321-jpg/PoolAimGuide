package com.poolguide.app.capture

data class TableDetection(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float)
data class TableScanDiagnostics(
    val detection: TableDetection?,
    val sampleWidth: Int,
    val sampleHeight: Int,
    val edgePercent: Float,
    val meanRed: Int,
    val meanGreen: Int,
    val meanBlue: Int,
    val reason: String
)

/**
 * Colour-independent table-frame candidate detector.
 *
 * It looks for four long, approximately perpendicular high-contrast edges.
 * Felt hue, saturation and brightness are deliberately not used as features.
 * This is a geometry pre-detector; it does not yet identify pockets or balls.
 */
object TableGeometryDetector {
    private const val EDGE_THRESHOLD = 34
    private const val MIN_LINE_SUPPORT = 0.20f

    fun detect(width: Int, height: Int, pixels: IntArray): TableDetection? =
        diagnose(width, height, pixels).detection

    fun diagnose(width: Int, height: Int, pixels: IntArray): TableScanDiagnostics {
        if (width < 24 || height < 16 || pixels.size < width * height) {
            return TableScanDiagnostics(null, width, height, 0f, 0, 0, 0, "BAD FRAME")
        }

        val count = width * height
        val luminance = IntArray(count)
        var sr = 0L
        var sg = 0L
        var sb = 0L
        for (i in 0 until count) {
            val c = pixels[i]
            val r = (c ushr 16) and 255
            val g = (c ushr 8) and 255
            val b = c and 255
            sr += r; sg += g; sb += b
            luminance[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        val mr = (sr / count).toInt()
        val mg = (sg / count).toInt()
        val mb = (sb / count).toInt()
        fun result(d: TableDetection?, edgePercent: Float, reason: String) =
            TableScanDiagnostics(d, width, height, edgePercent, mr, mg, mb, reason)

        val horizontalEdges = BooleanArray(count)
        val verticalEdges = BooleanArray(count)
        val rowStrength = IntArray(height)
        val colStrength = IntArray(width)
        var edgeHits = 0

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = kotlin.math.abs(luminance[i + 1] - luminance[i - 1])
                val gy = kotlin.math.abs(luminance[i + width] - luminance[i - width])
                if (gx >= EDGE_THRESHOLD) {
                    verticalEdges[i] = true
                    colStrength[x]++
                    edgeHits++
                }
                if (gy >= EDGE_THRESHOLD) {
                    horizontalEdges[i] = true
                    rowStrength[y]++
                }
            }
        }
        val edgePercent = edgeHits * 100f / count
        if (edgeHits < count * 0.002f) return result(null, edgePercent, "LOW EDGE DETAIL")

        val xCandidates = colStrength.indices
            .filter { colStrength[it] >= height * 0.10f }
            .sortedByDescending { colStrength[it] }
            .take(18)
            .sorted()
        val yCandidates = rowStrength.indices
            .filter { rowStrength[it] >= width * 0.10f }
            .sortedByDescending { rowStrength[it] }
            .take(18)
            .sorted()

        if (xCandidates.size < 2 || yCandidates.size < 2) {
            return result(null, edgePercent, "NO LONG EDGES")
        }

        fun verticalSupport(x: Int, top: Int, bottom: Int): Float {
            var hits = 0
            for (y in top..bottom) if (verticalEdges[y * width + x]) hits++
            return hits.toFloat() / (bottom - top + 1)
        }
        fun horizontalSupport(y: Int, left: Int, right: Int): Float {
            var hits = 0
            for (x in left..right) if (horizontalEdges[y * width + x]) hits++
            return hits.toFloat() / (right - left + 1)
        }

        var best: TableDetection? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (xi in 0 until xCandidates.size - 1) {
            for (xj in xi + 1 until xCandidates.size) {
                val left = xCandidates[xi]
                val right = xCandidates[xj]
                val w = right - left
                if (w < width * 0.28f) continue
                for (yi in 0 until yCandidates.size - 1) {
                    for (yj in yi + 1 until yCandidates.size) {
                        val top = yCandidates[yi]
                        val bottom = yCandidates[yj]
                        val h = bottom - top
                        if (h < height * 0.16f) continue
                        val aspect = w.toFloat() / h
                        val area = w.toFloat() * h / count
                        if (aspect !in 1.15f..2.85f || area !in 0.08f..0.90f) continue

                        val topSupport = horizontalSupport(top, left, right)
                        val bottomSupport = horizontalSupport(bottom, left, right)
                        val leftSupport = verticalSupport(left, top, bottom)
                        val rightSupport = verticalSupport(right, top, bottom)
                        val weakest = minOf(topSupport, bottomSupport, leftSupport, rightSupport)
                        if (weakest < MIN_LINE_SUPPORT) continue

                        val lineScore = (topSupport + bottomSupport + leftSupport + rightSupport) / 4f
                        val aspectPenalty = kotlin.math.abs(aspect - 1.9f) * 0.035f
                        val score = lineScore - aspectPenalty
                        if (score > bestScore) {
                            bestScore = score
                            best = TableDetection(
                                left.toFloat() / width,
                                top.toFloat() / height,
                                (right + 1).toFloat() / width,
                                (bottom + 1).toFloat() / height,
                                (score.coerceIn(0f, 1f))
                            )
                        }
                    }
                }
            }
        }
        return if (best == null) result(null, edgePercent, "NO RECTANGLE") else result(best, edgePercent, "GEOMETRY CANDIDATE")
    }
}
