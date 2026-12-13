package com.poolguide.app.capture

/** Produces even-sized capture dimensions while preserving the screen aspect ratio. */
object CaptureSizeCalculator {
    fun scaledDimensions(width: Int, height: Int, maxDimension: Int = 1280): IntArray {
        require(width > 0 && height > 0 && maxDimension >= 2)
        val scale = minOf(1.0, maxDimension.toDouble() / maxOf(width, height))
        fun even(value: Double): Int = maxOf(2, (value.toInt() / 2) * 2)
        return intArrayOf(even(width * scale), even(height * scale))
    }
}
