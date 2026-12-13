package com.poolguide.app.capture

data class TableDetection(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float)

/**
 * Finds a broad green-felt candidate using tolerant colour segmentation and
 * row/column projections. This is a candidate locator, not a trained table detector.
 */
object TableGeometryDetector {
    fun detect(width: Int, height: Int, pixels: IntArray): TableDetection? {
        if (width < 8 || height < 8 || pixels.size < width * height) return null
        val rows = IntArray(height)
        val cols = IntArray(width)
        var hits = 0
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val c = pixels[rowOffset + x]
                val r = (c ushr 16) and 255
                val g = (c ushr 8) and 255
                val b = c and 255
                // Pool felt varies by game theme, brightness and capture device.
                // Use green dominance rather than one narrow RGB shade.
                val greenDominant = g >= 28 &&
                    g - r >= 5 && g - b >= 2 &&
                    g.toFloat() >= r * 1.08f &&
                    g.toFloat() >= b * 1.025f
                if (greenDominant) {
                    rows[y]++
                    cols[x]++
                    hits++
                }
            }
        }
        if (hits < width * height * 0.025f) return null

        // Allow texture, shadows, ball sprites and small gaps in the felt.
        val rowThreshold = (width * 0.045f).toInt().coerceAtLeast(2)
        val colThreshold = (height * 0.045f).toInt().coerceAtLeast(2)
        val top = rows.indexOfFirst { it >= rowThreshold }
        val bottom = rows.indexOfLast { it >= rowThreshold }
        val left = cols.indexOfFirst { it >= colThreshold }
        val right = cols.indexOfLast { it >= colThreshold }
        if (left < 0 || top < 0 || right <= left || bottom <= top) return null

        val w = right - left + 1
        val h = bottom - top + 1
        val aspect = w.toFloat() / h.toFloat()
        val area = w.toFloat() * h.toFloat() / (width.toFloat() * height.toFloat())
        if (w < width * 0.22f || h < height * 0.12f ||
            aspect !in 1.10f..2.70f || area !in 0.045f..0.92f) return null

        val density = hits.toFloat() / (width * height)
        val confidence = (0.35f + density * 1.1f).coerceIn(0.35f, 0.90f)
        return TableDetection(
            left.toFloat() / width,
            top.toFloat() / height,
            (right + 1).toFloat() / width,
            (bottom + 1).toFloat() / height,
            confidence
        )
    }
}
