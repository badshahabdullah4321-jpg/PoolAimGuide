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
import kotlin.math.min

/**
 * Conservative game-frame detector.
 *
 * Important safety rule: uncertain table/game frames produce no trajectory lines.
 * Hough detection is restricted to the detected felt region, not the whole screen.
 */
object TableVision {
    private data class BallCandidate(val point: ShotPoint, val radius: Double, val whiteScore: Double, val group: BallGroup = BallGroup.UNKNOWN)
    private val ballTracker = TemporalBallTracker()\n    private val cueBallSelector = CueBallSelector()

    fun analyze(bitmap: Bitmap, matchAlreadyStarted: Boolean = false): GuideResult {
        val rgba = Mat()
        val rgb = Mat()
        val hsv = Mat()
        val green = Mat()
        val hierarchy = Mat()
        val gray = Mat()
        val tableGray = Mat()
        val circles = Mat()
        val edges = Mat()
        val stickSegments = Mat()
        val contours = ArrayList<MatOfPoint>()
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

            val pocketInset = max(5.0, min(rect.width, rect.height) * 0.035)
            val pockets = listOf(
                ShotPoint(rect.x + pocketInset, rect.y + pocketInset),
                ShotPoint(rect.x + rect.width / 2.0, rect.y + pocketInset),
                ShotPoint(rect.x + rect.width - pocketInset, rect.y + pocketInset),
                ShotPoint(rect.x + pocketInset, rect.y + rect.height - pocketInset),
                ShotPoint(rect.x + rect.width / 2.0, rect.y + rect.height - pocketInset),
                ShotPoint(rect.x + rect.width - pocketInset, rect.y + rect.height - pocketInset)
            )

            val bounds = RectF(
                rect.x.toFloat(), rect.y.toFloat(),
                (rect.x + rect.width).toFloat(), (rect.y + rect.height).toFloat()
            )

            // Detect circles only inside the table ROI. Previously the whole phone
            // screen was searched, allowing buttons and HUD circles to become balls.
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val roi = gray.submat(rect)
            Imgproc.GaussianBlur(roi, tableGray, Size(7.0, 7.0), 1.5)
            val expectedRadius = max(5.0, min(rect.width, rect.height) * 0.017)
            Imgproc.HoughCircles(
                tableGray, circles, Imgproc.HOUGH_GRADIENT, 1.25,
                max(12.0, rect.width / 42.0), 105.0, 25.0,
                max(4, (expectedRadius * 0.68).toInt()),
                max(16, (expectedRadius * 1.42).toInt())
            )
            roi.release()

            // Run the exported YOLO11s model on the table crop. If it cannot
            // confidently identify both the cue ball and object balls, retain the
            // conservative OpenCV fallback rather than inventing a cue position.
            val aiCandidates = ArrayList<BallCandidate>()
            val tableCrop = Bitmap.createBitmap(bitmap, rect.x, rect.y, rect.width, rect.height)
            try {
                for (d in PoolBallDetector.detect(tableCrop)) {
                    val x = d.cx + rect.x
                    val y = d.cy + rect.y
                    if (d.classId !in 0..3) continue
                    aiCandidates.add(BallCandidate(
                        ShotPoint(x, y), d.radius,
                        if (d.classId == 1) d.confidence else 0.0,
                        when (d.classId) { 0 -> BallGroup.EIGHT; 1 -> BallGroup.UNKNOWN; 2 -> BallGroup.SOLID; 3 -> BallGroup.STRIPED; else -> BallGroup.UNKNOWN }
                    ))
                }
            } finally { tableCrop.recycle() }

            val candidates = ArrayList<BallCandidate>()
            if (aiCandidates.size >= 2 && aiCandidates.any { it.whiteScore > 0.0 }) {
                candidates.addAll(aiCandidates)
            } else {
                for (i in 0 until circles.cols()) {
                    val c = circles.get(0, i) ?: continue
                    if (c.size < 2) continue
                    val x = c[0] + rect.x
                    val y = c[1] + rect.y
                    val radius = if (c.size > 2) c[2] else expectedRadius
                    val margin = radius * 0.7
                    if (x < bounds.left + margin || x > bounds.right - margin ||
                        y < bounds.top + margin || y > bounds.bottom - margin
                    ) continue
                    if (radius !in (expectedRadius * 0.62)..(expectedRadius * 1.48)) continue
                    if (candidates.any { hypot(it.point.x - x, it.point.y - y) < expectedRadius * 1.15 }) continue
                    candidates.add(BallCandidate(ShotPoint(x, y), radius, whitePatchScore(hsv, x, y, radius), BallGroup.UNKNOWN))
                }
            }

            if (candidates.size < 2) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Table located; waiting for balls", pockets = pockets)
            }

            // Stable spatial order plus short-window nearest-neighbour smoothing
            // reduces frame-to-frame centre jitter without retaining missing balls.
            candidates.sortWith(compareBy<BallCandidate> { it.point.y }.thenBy { it.point.x })
            val tracked = ballTracker.update(
                candidates.map { it.point },
                android.os.SystemClock.elapsedRealtime(),
                max(expectedRadius * 2.8, 8.0)
            )
            candidates.indices.forEach { index ->
                candidates[index] = candidates[index].copy(point = tracked[index])
            }
            // The cue ball must be both uniquely confident and spatially stable
            // across consecutive frames. This avoids treating a striped/bright ball
            // as the cue ball for a single noisy frame.
            val cue = cueBallSelector.select(
                candidates.map { CueCandidate(it.point, it.whiteScore) },
                expectedRadius,
                android.os.SystemClock.elapsedRealtime()
            ) ?: return GuideResult(
                table = bounds,
                detectedBalls = candidates.size,
                message = "Table located • confirming cue ball",
                pockets = pockets
            )
            val cueCandidate = candidates.minByOrNull {
                hypot(it.point.x - cue.x, it.point.y - cue.y)
            } ?: return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Cue ball unavailable", pockets = pockets)
            val radius = candidates.map { it.radius }.sorted()[candidates.size / 2]
            val objects = candidates.filter { it !== cueCandidate }
                .map { it.point }
                .filter { hypot(it.x - cue.x, it.y - cue.y) > radius * 1.8 }

            if (objects.isEmpty()) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Waiting for object balls", pockets = pockets)
            }

            // Before the match is confirmed, require a dispersed object-ball field.
            // A pre-break rack is tightly clustered; the cue ball alone must not make
            // a pre-game frame look like an active match. Once confirmed, sparse
            // late-game layouts remain eligible.
            if (!matchAlreadyStarted && !looksLikePostBreakLayout(objects, rect, radius)) {
                return GuideResult(
                    table = bounds,
                    detectedBalls = candidates.size,
                    message = "Table locked • waiting for game to start",
                    pockets = pockets
                )
            }

            val palette = intArrayOf(Color.CYAN, Color.YELLOW, Color.MAGENTA, Color.GREEN, Color.RED, Color.BLUE)
            val allBalls = candidates.map { it.point }
            val solidCount = candidates.count { it.group == BallGroup.SOLID }
            val stripedCount = candidates.count { it.group == BallGroup.STRIPED }
            val eightCount = candidates.count { it.group == BallGroup.EIGHT }
            val cueCount = candidates.count { it.whiteScore > 0.0 }
            // Group assignment and table-open state are not yet reliably inferred from
            // this screen. Keep the strategy engine fail-closed instead of guessing.
            val strategy = PoolStrategy.advise(
                candidates.filter { it.group != BallGroup.UNKNOWN }
                    .map { StrategyBall(it.point, it.group) },
                PoolGameState(currentPlayerGroup = null, tableOpen = false),
                cue, pockets
            )
            val lines = ShotPlanner.plan(
                cue, objects, allBalls,
                bounds.left.toDouble(), bounds.top.toDouble(),
                bounds.right.toDouble(), bounds.bottom.toDouble(),
                radius, palette, ballTracker.lastVelocities
            ).filter {
                it.x1.isFinite() && it.y1.isFinite() && it.x2.isFinite() && it.y2.isFinite()
            }

            if (lines.isEmpty()) {
                return GuideResult(table = bounds, detectedBalls = candidates.size, message = "Game detected • no clear shot")
            }
            return GuideResult(
                lines, bounds, candidates.size,
                "Live table locked • ${candidates.size} balls",
                true,
                detectCueStick(tableGray, cue, rect, radius, edges, stickSegments),
                pockets,
                ballTracker.lastVelocities,
                strategy.status,
                solidCount,
                stripedCount,
                eightCount,
                cueCount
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
            edges.release()
            stickSegments.release()
            contours.forEach { it.release() }
        }
    }


    /**
     * Finds a long cue-like line ending close to the detected cue ball.
     * Visual hint only; never used to trigger or control a shot.
     */
    private fun detectCueStick(
        tableGray: Mat, cue: ShotPoint, table: org.opencv.core.Rect,
        radius: Double, edges: Mat, segments: Mat
    ): GuideLine? {
        return try {
            Imgproc.Canny(tableGray, edges, 45.0, 130.0)
            Imgproc.HoughLinesP(edges, segments, 1.0, Math.PI / 180.0,
                max(28, (radius * 3.2).toInt()), max(32.0, radius * 7.0), max(8.0, radius * 1.8))
            var best: Pair<Double, GuideLine>? = null
            for (i in 0 until segments.rows()) {
                val v = segments.get(i, 0) ?: continue
                if (v.size < 4) continue
                val x1 = v[0] + table.x; val y1 = v[1] + table.y
                val x2 = v[2] + table.x; val y2 = v[3] + table.y
                val length = hypot(x2 - x1, y2 - y1)
                if (length < radius * 7.0) continue
                val d1 = hypot(x1 - cue.x, y1 - cue.y)
                val d2 = hypot(x2 - cue.x, y2 - cue.y)
                val near = min(d1, d2)
                if (near > radius * 4.5) continue
                val score = length - near * 2.0
                val line = if (d1 <= d2)
                    GuideLine(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), Color.WHITE, 2.0f)
                else GuideLine(x2.toFloat(), y2.toFloat(), x1.toFloat(), y1.toFloat(), Color.WHITE, 2.0f)
                if (best == null || score > best!!.first) best = score to line
            }
            best?.second
        } catch (_: Exception) { null }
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
        val sampleRadius = max(2, (radius * 0.36).toInt())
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
            if (pixel[1] <= 52.0 && pixel[2] >= 175.0) white++
        }
        return if (sampled == 0) 0.0 else white.toDouble() / sampled
    }
}
