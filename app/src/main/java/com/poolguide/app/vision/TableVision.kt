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
            Imgproc.HoughCircles(
                gray, circles, Imgproc.HOUGH_GRADIENT, 1.4,
                max(13.0, rect.width / 38.0), 100.0, 23.0,
                5, max(18, rect.width / 18)
            )

            val balls = ArrayList<ShotPoint>()
            val whiteCandidates = ArrayList<ShotPoint>()
            for (i in 0 until circles.cols()) {
                val c = circles.get(0, i) ?: continue
                val x = c[0]
                val y = c[1]
                if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) continue
                val sample = hsv.get(
                    y.toInt().coerceIn(0, hsv.rows() - 1),
                    x.toInt().coerceIn(0, hsv.cols() - 1)
                ) ?: continue
                val point = ShotPoint(x, y)
                balls.add(point)
                if (sample[1] < 75.0 && sample[2] > 145.0) whiteCandidates.add(point)
            }

            val cue = whiteCandidates.minByOrNull {
                hypot(it.x - (bounds.left + bounds.width() * 0.22),
                    it.y - (bounds.top + bounds.height() * 0.5))
            } ?: return GuideResult(
                table = bounds, detectedBalls = balls.size,
                message = "Table found; cue ball not confidently identified"
            )

            if (balls.size < 2) return GuideResult(
                table = bounds, detectedBalls = balls.size,
                message = "Table found; waiting for object balls"
            )

            val radius = max(8.0, rect.width * 0.012)
            val objects = balls.filter { hypot(it.x - cue.x, it.y - cue.y) > rect.width * 0.045 }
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
                message = "Experimental geometry: " + balls.size + " balls • " + lines.size + " guide segments"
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
}
