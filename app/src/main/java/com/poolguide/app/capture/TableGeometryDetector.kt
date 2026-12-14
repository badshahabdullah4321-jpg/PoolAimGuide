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
 * Uses gradient projections to find long horizontal/vertical boundaries. A
 * small perpendicular tolerance keeps anti-aliased, interrupted, or slightly
 * slanted rail edges from failing because every edge pixel is not in one exact
 * row/column. This is a geometry pre-detector, not ball/pocket recognition.
 */
object TableGeometryDetector {
    private const val EDGE_THRESHOLD = 24
    private const val SUPPORT_TOLERANCE = 2
    private const val MIN_LINE_SUPPORT = 0.12f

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
            sr += r
            sg += g
            sb += b
            luminance[i] = (r * 299 + g * 587 + b * 114) / 1000
        }
        val mr = (sr / count).toInt()
        val mg = (sg / count).toInt()
        val mb = (sb / count).toInt()
        fun result(d: TableDetection?, edgePercent: Float, reason: String) =
            TableScanDiagnostics(d, width, height, edgePercent, mr, mg, mb, reason)

        val verticalEdges = BooleanArray(count)
        val horizontalEdges = BooleanArray(count)
        val colStrength = IntArray(width)
        val rowStrength = IntArray(height)
        var edgePixels = 0

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = kotlin.math.abs(luminance[i + 1] - luminance[i - 1])
                val gy = kotlin.math.abs(luminance[i + width] - luminance[i - width])
                val hasVertical = gx >= EDGE_THRESHOLD
                val hasHorizontal = gy >= EDGE_THRESHOLD
                if (hasVertical) {
                    verticalEdges[i] = true
                    colStrength[x]++
                }
                if (hasHorizontal) {
                    horizontalEdges[i] = true
                    rowStrength[y]++
                }
                if (hasVertical || hasHorizontal) edgePixels++
            }
        }

        val edgePercent = edgePixels * 100f / count
        if (edgePixels < count * 0.001f) return result(null, edgePercent, "LOW EDGE DETAIL")

        // Pick separated projection peaks, not many adjacent pixels from the
        // same thick edge. This prevents a single rail from crowding out the
        // opposite rail in the candidate list.
        fun peaks(strength: IntArray, minimum: Int, separation: Int, limit: Int): List<Int> {
            val selected = ArrayList<Int>()
            val order = strength.indices.sortedByDescending { strength[it] }
            for (index in order) {
                if (strength[index] < minimum) break
                if (selected.none { kotlin.math.abs(it - index) < separation }) {
                    selected.add(index)
                    if (selected.size == limit) break
                }
            }
            return selected.sorted()
        }

        val xCandidates = peaks(colStrength, (height * 0.055f).toInt().coerceAtLeast(5), 5, 20)
        val yCandidates = peaks(rowStrength, (width * 0.055f).toInt().coerceAtLeast(5), 5, 24)
        if (xCandidates.size < 2 || yCandidates.size < 2) {
            return result(null, edgePercent, "NO LONG EDGES")
        }

        // Prefix sums make candidate scoring cheap enough for continuous
        // live-frame diagnostics (the scan runs four times per second).
        val verticalPrefix = Array(xCandidates.size) { IntArray(height + 1) }
        xCandidates.forEachIndexed { index, x ->
            val prefix = verticalPrefix[index]
            for (y in 0 until height) {
                var found = false
                for (dx in -SUPPORT_TOLERANCE..SUPPORT_TOLERANCE) {
                    val xx = x + dx
                    if (xx in 1 until width - 1 && y in 1 until height - 1 &&
                        verticalEdges[y * width + xx]) {
                        found = true
                        break
                    }
                }
                prefix[y + 1] = prefix[y] + if (found) 1 else 0
            }
        }
        val horizontalPrefix = Array(yCandidates.size) { IntArray(width + 1) }
        yCandidates.forEachIndexed { index, y ->
            val prefix = horizontalPrefix[index]
            for (x in 0 until width) {
                var found = false
                for (dy in -SUPPORT_TOLERANCE..SUPPORT_TOLERANCE) {
                    val yy = y + dy
                    if (yy in 1 until height - 1 && x in 1 until width - 1 &&
                        horizontalEdges[yy * width + x]) {
                        found = true
                        break
                    }
                }
                prefix[x + 1] = prefix[x] + if (found) 1 else 0
            }
        }
        fun verticalSupport(candidateIndex: Int, top: Int, bottom: Int): Float {
            val prefix = verticalPrefix[candidateIndex]
            return (prefix[bottom + 1] - prefix[top]).toFloat() / (bottom - top + 1)
        }
        fun horizontalSupport(candidateIndex: Int, left: Int, right: Int): Float {
            val prefix = horizontalPrefix[candidateIndex]
            return (prefix[right + 1] - prefix[left]).toFloat() / (right - left + 1)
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
                        if (aspect !in 1.15f..2.90f || area !in 0.07f..0.98f) continue

                        val topSupport = horizontalSupport(yi, left, right)
                        val bottomSupport = horizontalSupport(yj, left, right)
                        val leftSupport = verticalSupport(xi, top, bottom)
                        val rightSupport = verticalSupport(xj, top, bottom)
                        val weakest = minOf(topSupport, bottomSupport, leftSupport, rightSupport)
                        if (weakest < MIN_LINE_SUPPORT) continue

                        val lineScore = (topSupport + bottomSupport + leftSupport + rightSupport) / 4f
                        val aspectPenalty = kotlin.math.abs(aspect - 1.9f) * 0.025f
                        val borderPenalty = if (left < width * 0.03f || right > width * 0.97f ||
                            top < height * 0.03f || bottom > height * 0.97f) 0.015f else 0f
                        val score = lineScore - aspectPenalty - borderPenalty
                        if (score > bestScore) {
                            bestScore = score
                            best = TableDetection(
                                left.toFloat() / width,
                                top.toFloat() / height,
                                (right + 1).toFloat() / width,
                                (bottom + 1).toFloat() / height,
                                score.coerceIn(0f, 1f)
                            )
                        }
                    }
                }
            }
        }

        return if (best == null) result(null, edgePercent, "NO RECTANGLE")
        else result(best, edgePercent, "GEOMETRY CANDIDATE")
    }
}
