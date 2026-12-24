package com.poolguide.app.vision

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min

/**
 * Classical image-evidence pocket detector.
 * It validates dark pocket openings at the six legal 8-ball locations.
 * This is not a trained neural model; uncertain locations are omitted.
 */
object PocketDetector {
    data class Pocket(val point: ShotPoint, val darkness: Double)

    fun detect(
        tableGray: Mat,
        offsetX: Int,
        offsetY: Int,
        ballRadius: Double,
        minimumDarkRatio: Double = 0.20
    ): List<ShotPoint> {
        if (tableGray.empty() || ballRadius <= 0.0) return emptyList()
        val w = tableGray.cols()
        val h = tableGray.rows()
        val inset = max(2, (ballRadius * 0.72).toInt())
        val halfPatch = max(2, (ballRadius * 1.65).toInt())
        val candidates = listOf(
            inset to inset,
            (w / 2) to inset,
            (w - inset - 1) to inset,
            inset to (h - inset - 1),
            (w / 2) to (h - inset - 1),
            (w - inset - 1) to (h - inset - 1)
        )
        val found = ArrayList<Pocket>()
        try {
            for ((cx, cy) in candidates) {
                val left = max(0, cx - halfPatch)
                val top = max(0, cy - halfPatch)
                val right = min(w, cx + halfPatch + 1)
                val bottom = min(h, cy + halfPatch + 1)
                if (right <= left || bottom <= top) continue
                val patch = tableGray.submat(Rect(left, top, right - left, bottom - top))
                try {
                    val darkMask = Mat()
                    val darkness = try {
                        Core.inRange(patch, Scalar(0.0), Scalar(82.0), darkMask)
                        val total = patch.rows() * patch.cols()
                        if (total == 0) 0.0 else Core.countNonZero(darkMask).toDouble() / total
                    } finally { darkMask.release() }
                    if (darkness >= minimumDarkRatio) {
                        found.add(Pocket(
                            ShotPoint((offsetX + cx).toDouble(), (offsetY + cy).toDouble()),
                            darkness
                        ))
                    }
                } finally {
                    patch.release()
                }
            }
        }
        // Keep only observed openings. Never fabricate missing pocket locations.
        return found.sortedByDescending { it.darkness }.take(6)
            .sortedWith(compareBy<Pocket> { it.point.y }.thenBy { it.point.x })
            .map { it.point }
    }
}
