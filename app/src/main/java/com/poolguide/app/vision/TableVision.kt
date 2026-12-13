package com.poolguide.app.vision

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

object TableVision {
    private data class BallCandidate(val point: ShotPoint, val radius: Double, val whiteScore: Double)

    fun analyze(bitmap: Bitmap): GuideResult {
        val rgba = Mat()
        val hsv = Mat()
        val green = Mat()
        val hierarchy = Mat()
        val gray = Mat()
        val circles = Mat()
        val contours = ArrayList<MatOfPoint>()

        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)

            Core.inRange(hsv, Scalar(28.0, 35.0, 25.0), Scalar(100.0, 255.0, 255.0), green)
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(9.0, 9.0))
            Imgproc.morphologyEx(green, green, Imgproc.MORPH_CLOSE, kernel)
            kernel.release()

            Imgproc.findContours(green, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val contour = contours.maxByOrNull { Imgproc.contourArea(it) }
                ?: return GuideResult(message = "Searching for green table")
            val rect = Imgproc.boundingRect(contour)
            val area = Imgproc.contourArea(contour)
            if (area < bitmap.width * bitmap.height * 0.035 ||
                rect.width < bitmap.width * 0.25 || rect.height < bitmap.height * 0.12
            ) return GuideResult(message = "Table not confidently detected")

            val bounds = RectF(
                rect.x.toFloat(), rect.y.toFloat(),
                (rect.x + rect.width).toFloat(), (rect.y + rect.height).toFloat()
            )

            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(9.0, 9.0), 2.0)
            val expectedRadius = max(6.0, minOf(rect.width, rect.height) * 0.018)
            Imgproc.HoughCircles(
                gray, circles, Imgproc.HOUGH_GRADIENT, 1.4,
                max(13.0, rect.width / 38.0), 100.0, 23.0,
                max(4, (expectedRadius * 0.65).toInt()),
                max(18, (expectedRadius * 1.55).toInt())
            )

            val candidates = ArrayList<BallCandidate>()
            for (i in 0 until circles.cols()) {
                val c = circles.get(0, i) ?: continue
                val x = c[0]
                val y = c[1]
                val detectedRadius = if (c.size > 2) c[2] else expectedRadius
                if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) continue
                val whiteScore = whitePatchScore(hsv, x, y, detectedRadius)
                candidates.add(BallCandidate(ShotPoint(x, y), detectedRadius, whiteScore))
            }

            // Select by local colour evidence, not by an assumed fixed cue-ball location.
            val cueCandidate = candidates.filter { it.whiteScore >= 0.42 }
                .maxByOrNull { it.whiteScore }
                ?: return GuideResult(
                    table = bounds, detectedBalls = candidates.size,
                    message = "Table found; cue ball not confidently identified"
                )
            val cue = cueCandidate.point
            val balls = candidates.map { it.point }
            if (balls.size < 2) return GuideResult(
                table = bounds, detectedBalls = balls.size,
                message = "Table found; waiting for object balls"
            )

            val radius = candidates.map { it.radius }.sorted().let { values ->
                if (values.isEmpty()) expectedRadius else values[values.size / 2]
            }
            val objects = candidates.filter { it !== cueCandidate }
                .map { it.point }
                .filter { hypot(it.x - cue.x, it.y - cue.y) > radius * 1.7 }
            val palette = intArrayOf(
                Color.CYAN, Color.YELLOW, Color.MAGENTA,
                Color.GREEN, Color.RED, Color.BLUE
            )
            val lines = ShotPlanner.plan(
                cue = cue,
                objectBalls = objects,
                allBalls = balls,
                left = bounds.left.toDouble(),
                top = bounds.top.toDouble(),
                right = bounds.right.toDouble(),
                bottom = bounds.bottom.toDouble(),
                ballRadius = radius,
                palette = palette
            )

            return GuideResult(
                lines = lines,
                table = bounds,
                detectedBalls = balls.size,
                message = "Experimental estimate: " + balls.size + " balls • " + lines.size + " guide segments"
            )
        } catch (_: Exception) {
            return GuideResult(message = "Vision processing failed; keep the full table visible")
        } finally {
            rgba.release()
            hsv.release()
            green.release()
            hierarchy.release()
            gray.release()
            circles.release()
            contours.forEach { it.release() }
        }
    }

    private fun whitePatchScore(hsv: Mat, centerX: Double, centerY: Double, ballRadius: Double): Double {
        val sampleRadius = max(2, (ballRadius * 0.42).toInt())
        val cx = centerX.toInt()
        val cy = centerY.toInt()
        var sampled = 0
        var white = 0
        for (dy in -sampleRadius..sampleRadius) {
            for (dx in -sampleRadius..sampleRadius) {
                if (dx * dx + dy * dy > sampleRadius * sampleRadius) continue
                val x = cx + dx
                val y = cy + dy
                if (x !in 0 until hsv.cols() || y !in 0 until hsv.rows()) continue
                val pixel = hsv.get(y, x) ?: continue
                sampled++
                if (pixel[1] <= 72.0 && pixel[2] >= 132.0) white++
            }
        }
        return if (sampled == 0) 0.0 else white.toDouble() / sampled
    }
}
