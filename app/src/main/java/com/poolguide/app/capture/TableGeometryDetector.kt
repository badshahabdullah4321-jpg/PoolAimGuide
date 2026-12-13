package com.poolguide.app.capture

data class TableDetection(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float)

/** Candidate green-felt table locator; does not detect balls or calculate shots. */
object TableGeometryDetector {
    fun detect(width: Int, height: Int, pixels: IntArray): TableDetection? {
        if (width < 8 || height < 8 || pixels.size < width * height) return null
        val rows = IntArray(height)
        val cols = IntArray(width)
        var hits = 0
        for (y in 0 until height) for (x in 0 until width) {
            val c = pixels[y * width + x]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            if (g >= 48 && g > r * 1.12f && g > b * 1.08f && g - r >= 12 && g - b >= 8) {
                rows[y]++
                cols[x]++
                hits++
            }
        }
        val top = rows.indexOfFirst { it >= (width * 0.12f).toInt().coerceAtLeast(3) }
        val bottom = rows.indexOfLast { it >= (width * 0.12f).toInt().coerceAtLeast(3) }
        val left = cols.indexOfFirst { it >= (height * 0.12f).toInt().coerceAtLeast(3) }
        val right = cols.indexOfLast { it >= (height * 0.12f).toInt().coerceAtLeast(3) }
        if (left < 0 || top < 0 || right <= left || bottom <= top) return null
        val w = right - left + 1
        val h = bottom - top + 1
        val aspect = w.toFloat() / h
        val area = w.toFloat() * h / (width.toFloat() * height)
        if (w < width * 0.28f || h < height * 0.18f || aspect !in 1.15f..2.45f || area !in 0.08f..0.88f) return null
        val confidence = (0.45f + hits.toFloat() / (width * height) * 0.9f).coerceIn(0.45f, 0.95f)
        return TableDetection(left.toFloat() / width, top.toFloat() / height,
            (right + 1).toFloat() / width, (bottom + 1).toFloat() / height, confidence)
    }
}
