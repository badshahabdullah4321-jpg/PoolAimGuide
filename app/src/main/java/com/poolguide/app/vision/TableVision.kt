package com.poolguide.app.vision

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Conservative game-frame detector.
 *
 * Important safety rule: uncertain table/game frames produce no trajectory lines.
 * Hough detection is restricted to the detected felt region, not the whole screen.
 */
object TableVision {
    private data class BallCandidate(val point: ShotPoint, val radius: Double, val whiteScore: Double)

    fun analyze(bitmap: Bitmap, matchAlreadyStarted: Boolean = false): GuideResult {
        val rgba = Mat()
        val rgb = Mat()
        val hsv = Mat()
        val green = Mat()
        val hierarchy = Mat()
        val gray = Mat()
        val tableGray = Mat()
        val circles = Mat()
        val looseCircles = Mat()
        val ballMask = Mat()
        val ballHierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        val ballContours = ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)

            // Pool felt mask. Morphology removes small UI/text fragments.
            Core.inRange(hsv, Scalar(30.0, 42.0, 30.0), Scalar(96.0, 255.0, 255.0), green)
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
            Imgproc.morphologyEx(green, green, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.morphologyEx(green, green, Imgproc.MORPH_OPEN, kernel)
            kernel.release()

            Imgproc.findContours(green, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val contour = contours
                .filter { Imgproc.contourArea(it) >= bitmap.width * bitmap.height * 0.055 }
                .maxByOrNull { Imgproc.contourArea(it) }
                ?: return GuideResult(message = "Waiting for the pool table")

            val rect = Imgproc.boundingRect(contour)
            val area = Imgproc.contourArea(contour)
            val aspect = rect.width.toDouble() / rect.height.coerceAtLeast(1)
            val fill = area / (rect.width.toDouble() * rect.height.coerceAtLeast(1))
            val screenAreaRatio = area / (bitmap.width.toDouble() * bitmap.height)
            // Reject small green UI panels, ads, buttons and partial table fragments.
            if (rect.width < bitmap.width * 0.38 ||
                rect.height < bitmap.height * 0.14 ||
                aspect !in 1.55..2.35 ||
                fill < 0.52 ||
                screenAreaRatio < 0.055
            ) {
                return GuideResult(message = "Waiting for a complete pool table")
            }

            val bounds = RectF(
                rect.x.toFloat(), rect.y.toFloat(),
                (rect.x + rect.width).toFloat(), (rect.y + rect.height).toFloat()
            )

            // Detect circles only inside the table ROI. Previously the whole phone
            // screen was searched, allowing buttons and HUD circles to become balls.
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val roi = gray.submat(rect)

            // Pool-ball radius is approximately 2.4–2.7% of the short table edge.
            // The old 1.7% estimate made the search window too small on common
            // landscape captures, so HoughCircles silently returned no balls.
            val expectedRadius = max(4.0, min(rect.width, rect.height) * 0.025)
            val minBallRadius = max(3, (expectedRadius * 0.55).toInt())
            val maxBallRadius = max(12, (expectedRadius * 1.65).toInt())
            val minDistance = max(8.0, expectedRadius * 1.35)

            try {
                Imgproc.GaussianBlur(roi, tableGray, Size(5.0, 5.0), 1.2)
                // Two sensitivity passes: the first is cleaner; the second recovers
                // glossy/low-contrast balls that the previous single strict pass missed.
                Imgproc.HoughCircles(
                    tableGray, circles, Imgproc.HOUGH_GRADIENT, 1.2,
                    minDistance, 100.0, 18.0, minBallRadius, maxBallRadius
                )
                Imgproc.HoughCircles(
                    tableGray, looseCircles, Imgproc.HOUGH_GRADIENT, 1.35,
                    minDistance, 90.0, 14.0, minBallRadius, maxBallRadius
                )
            } finally {
                roi.release()
            }

            val candidates = ArrayList<BallCandidate>()
            for (circleSet in listOf(circles, looseCircles)) {
                for (i in 0 until circleSet.cols()) {
                    val c = circleSet.get(0, i) ?: continue
                    if (c.size < 2) continue
                    val x = c[0] + rect.x
                    val y = c[1] + rect.y
                    val radius = if (c.size > 2) c[2] else expectedRadius
                    val margin = radius * 0.75
                    if (x < bounds.left + margin || x > bounds.right - margin ||
                        y < bounds.top + margin || y > bounds.bottom - margin
                    ) continue

                    // Reject implausible sizes and merge overlapping detections
                    // from the two sensitivity passes.
                    if (radius !in (expectedRadius * 0.55)..(expectedRadius * 1.65)) continue
                    if (candidates.any { hypot(it.point.x - x, it.point.y - y) < expectedRadius * 1.25 }) continue
                    candidates.add(BallCandidate(ShotPoint(x, y), radius, whitePatchScore(hsv, x, y, radius)))
                }
            }

            // Independent fallback: pool balls are non-felt, approximately circular
            // islands inside the table. This rescues frames where HoughCircles misses
            // glossy or low-contrast ball edges. The inset excludes most rail pixels.
            val inset = max(2, (expectedRadius * 2.0).toInt())
            val innerX = (rect.x + inset).coerceAtMost(rect.x + rect.width - 1)
            val innerY = (rect.y + inset).coerceAtMost(rect.y + rect.height - 1)
            val innerW = (rect.width - inset * 2).coerceAtLeast(1)
            val innerH = (rect.height - inset * 2).coerceAtLeast(1)
            val feltRoi = green.submat(org.opencv.core.Rect(innerX, innerY, innerW, innerH))
            try {
                Core.bitwise_not(feltRoi, ballMask)
            } finally {
                feltRoi.release()
            }
            val ballKernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(3.0, 3.0))
            try {
                Imgproc.morphologyEx(ballMask, ballMask, Imgproc.MORPH_OPEN, ballKernel)
            } finally {
                ballKernel.release()
            }
            Imgproc.findContours(ballMask, ballContours, ballHierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            for (candidateContour in ballContours) {
                val area = Imgproc.contourArea(candidateContour)
                val box = Imgproc.boundingRect(candidateContour)
                val radius = (box.width + box.height) / 4.0
                if (radius !in (expectedRadius * 0.55)..(expectedRadius * 1.65)) continue
                val ratio = box.width.toDouble() / box.height.coerceAtLeast(1)
                if (ratio !in 0.65..1.35) continue
                val contourCurve = MatOfPoint2f(*candidateContour.toArray())
                val perimeter = try { Imgproc.arcLength(contourCurve, true) } finally { contourCurve.release() }
                val circularity = if (perimeter <= 0.0) 0.0 else 4.0 * Math.PI * area / (perimeter * perimeter)
                if (circularity < 0.55) continue
                val x = innerX + box.x + box.width / 2.0
                val y = innerY + box.y + box.height / 2.0
                if (candidates.any { hypot(it.point.x - x, it.point.y - y) < expectedRadius * 1.25 }) continue
                candidates.add(BallCandidate(ShotPoint(x, y), radius, whitePatchScore(hsv, x, y, radius)))
            }

            if (candidates.size < 2) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Table located; waiting for balls")
            }

            // Stable spatial order keeps trajectory colours/indices from jumping between frames.
            candidates.sortWith(compareBy<BallCandidate> { it.point.y }.thenBy { it.point.x })
            val ranked = candidates.sortedByDescending { it.whiteScore }
            val cueCandidate = ranked.firstOrNull()
            val runnerUp = ranked.getOrNull(1)?.whiteScore ?: 0.0
            // A cue-ball decision must be distinctly more confident than the next
            // brightest ball; otherwise don't draw guesses from an ambiguous cue.
            if (cueCandidate == null || cueCandidate.whiteScore < 0.55 ||
                cueCandidate.whiteScore - runnerUp < 0.06
            ) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Table located; identifying cue ball")
            }

            val cue = cueCandidate.point
            val radius = candidates.map { it.radius }.sorted()[candidates.size / 2]
            val objects = candidates.filter { it !== cueCandidate }
                .map { it.point }
                .filter { hypot(it.x - cue.x, it.y - cue.y) > radius * 1.8 }

            if (objects.isEmpty()) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Waiting for object balls")
            }

            // Before the match is confirmed, require a dispersed object-ball field.
            // A pre-break rack is tightly clustered; the cue ball alone must not make
            // a pre-game frame look like an active match. Once confirmed, sparse
            // late-game layouts remain eligible.
            val postBreakLayout = looksLikePostBreakLayout(objects, rect, radius)
            // A newly racked table can appear without leaving the table screen
            // between matches. Treat a compact 5+ ball cluster as a fresh pre-break
            // state even if the previous match had already started. Sparse late-game
            // layouts remain eligible once a session is active.
            if (!postBreakLayout && (!matchAlreadyStarted || objects.size >= 5)) {
                return GuideResult(
                    table = bounds,
                    detectedBalls = candidates.size,
                    message = "Table locked • waiting for game to start"
                )
            }

            val palette = intArrayOf(Color.CYAN, Color.YELLOW, Color.MAGENTA, Color.GREEN, Color.RED, Color.BLUE)
            val allBalls = candidates.map { it.point }
            val lines = ShotPlanner.plan(
                cue, objects, allBalls,
                bounds.left.toDouble(), bounds.top.toDouble(),
                bounds.right.toDouble(), bounds.bottom.toDouble(),
                radius, palette
            ).filter {
                it.x1.isFinite() && it.y1.isFinite() && it.x2.isFinite() && it.y2.isFinite()
            }

            if (lines.isEmpty()) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Game detected • no clear shot")
            }
            return GuideResult(
                lines, bounds, candidates.size,
                "Live table locked • ${candidates.size} balls",
                true
            )
        } catch (_: Exception) {
            return GuideResult(message = "Detection uncertain • guides paused")
        } finally {
            rgba.release()
            rgb.release()
            hsv.release()
            green.release()
            hierarchy.release()
            gray.release()
            tableGray.release()
            circles.release()
            looseCircles.release()
            ballMask.release()
            ballHierarchy.release()
            contours.forEach { it.release() }
            ballContours.forEach { it.release() }
        }
    }

    private fun looksLikePostBreakLayout(objects: List<ShotPoint>, table: org.opencv.core.Rect, radius: Double): Boolean {
        if (objects.size < 5) return false
        val xs = objects.map { it.x }
        val ys = objects.map { it.y }
        val spreadX = (xs.maxOrNull()!! - xs.minOrNull()!!) / table.width.coerceAtLeast(1)
        val spreadY = (ys.maxOrNull()!! - ys.minOrNull()!!) / table.height.coerceAtLeast(1)
        val spread = max(spreadX, spreadY)
        // Rack occupies a compact triangle; after a break, object balls normally
        // spread across a meaningful fraction of the playing surface.
        return spread >= 0.30 && objects.any { hypot(it.x - objects[0].x, it.y - objects[0].y) > radius * 5.0 }
    }

    private fun whitePatchScore(hsv: Mat, cx: Double, cy: Double, radius: Double): Double {
        // Sample a broad central disk so a single white stripe or specular
        // highlight is less likely to masquerade as the solid white cue ball.
        val sampleRadius = max(2, (radius * 0.68).toInt())
        val centerX = cx.toInt()
        val centerY = cy.toInt()
        var sampled = 0
        var white = 0
        for (dy in -sampleRadius..sampleRadius) for (dx in -sampleRadius..sampleRadius) {
            if (dx * dx + dy * dy > sampleRadius * sampleRadius) continue
            val x = centerX + dx
            val y = centerY + dy
            if (x !in 0 until hsv.cols() || y !in 0 until hsv.rows()) continue
            val pixel = hsv.get(y, x) ?: continue
            sampled++
            if (pixel[1] <= 65.0 && pixel[2] >= 160.0) white++
        }
        return if (sampled == 0) 0.0 else white.toDouble() / sampled
    }
}
