package com.poolguide.app.capture

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI
import kotlin.math.roundToInt

/** Ball proposals are normalized to the supplied table ROI. */
data class BallCandidate(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val confidence: Float,
    val kind: BallKind
)

enum class BallKind { CUE, EIGHT, DARK, SOLID, STRIPED, COLORED, UNKNOWN }

/**
 * Lightweight table-ball detector for the RGBA frame copied by CaptureService.
 *
 * The old detector treated almost every non-green pixel as a ball and required
 * components >= 7px wide. At the old 320x160 working size that discarded many
 * real balls. This version uses a green-hue rejection mask, tolerant small-ball
 * geometry, and classifies the complete disk rather than only its bright pixels.
 * Cue and 8-ball identities use separate spatial evidence checks to reject
 * white stripes and dark-shell glare as false identities.
 */
object LiveBallDetector {
    private class Workspace {
        var capacity = 0
        var mask = BooleanArray(0)
        var seen = BooleanArray(0)
        var queue = IntArray(0)
        var distance = IntArray(0)
        var distanceQueue = IntArray(0)

        fun ensure(size: Int) {
            if (capacity != size) {
                capacity = size
                mask = BooleanArray(size)
                seen = BooleanArray(size)
                queue = IntArray(size)
                distance = IntArray(size)
                distanceQueue = IntArray(size)
            } else {
                seen.fill(false)
            }
        }
    }

    private val workspaces = object : ThreadLocal<Workspace>() {
        override fun initialValue() = Workspace()
    }

    fun detect(width: Int, height: Int, pixels: IntArray): List<BallCandidate> {
        if (width < 8 || height < 8 || pixels.size < width * height) return emptyList()
        val size = width * height
        val feltColor = estimateFeltColor(pixels)
        val workspace = workspaces.get() ?: Workspace().also { workspaces.set(it) }
        workspace.ensure(size)
        val mask = workspace.mask
        val seen = workspace.seen
        val queue = workspace.queue
        val distance = workspace.distance
        val distanceQueue = workspace.distanceQueue
        for (i in 0 until size) mask[i] = isBallPixel(pixels[i], feltColor)

        val found = ArrayList<BallCandidate>(16)
        for (start in 0 until size) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true

            // First collect the full foreground component. Adjacent balls may
            // touch and form one component, so component bounds alone are not
            // used as a single-ball proposal.
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val ni = ny * width + nx
                    if (mask[ni] && !seen[ni]) {
                        seen[ni] = true
                        queue[tail++] = ni
                    }
                }
            }

            // Chamfer-style distance transform from the component boundary.
            // Its local maxima identify individual ball centres even when two
            // balls touch and their foreground masks are connected.
            var distanceHead = 0
            var distanceTail = 0
            for (i in 0 until tail) {
                val p = queue[i]
                val x = p % width
                val y = p / width
                var boundary = false
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height ||
                        !mask[ny * width + nx]) boundary = true
                }
                if (boundary) {
                    distance[p] = 1
                    distanceQueue[distanceTail++] = p
                }
            }
            while (distanceHead < distanceTail) {
                val p = distanceQueue[distanceHead++]
                val nextDistance = distance[p] + 1
                val x = p % width
                val y = p / width
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val ni = ny * width + nx
                    if (mask[ni] && distance[ni] == 0) {
                        distance[ni] = nextDistance
                        distanceQueue[distanceTail++] = ni
                    }
                }
            }

            val orderedPixels = queue.copyOf(tail).sortedByDescending { distance[it] }
            // Store each accepted peak's radius as well as its centre. Smaller
            // secondary maxima on the same ball must be suppressed using the
            // larger primary radius, not only their own smaller radius.
            val componentPeaks = ArrayList<Triple<Float, Float, Float>>()
            for (p in orderedPixels) {
                val depth = distance[p]
                if (depth < 3) break
                val cx = (p % width).toFloat()
                val cy = (p / width).toFloat()
                // Eight-neighbour distance underestimates a circular radius
                // along diagonals; sqrt(2) compensates for that grid metric.
                val radius = depth * 1.4142f
                if (radius * 2f !in 7.5f..32f) continue
                if (componentPeaks.any {
                    hypotDistance(it.first, it.second, cx, cy) < max(it.third, radius) * 0.90f
                }) continue

                var ringHits = 0
                val ringSamples = 16
                for (sample in 0 until ringSamples) {
                    val angle = 2.0 * PI * sample / ringSamples
                    val sx = (cx + cos(angle).toFloat() * radius * 0.82f).roundToInt()
                    val sy = (cy + sin(angle).toFloat() * radius * 0.82f).roundToInt()
                    if (sx in 0 until width && sy in 0 until height && mask[sy * width + sx]) ringHits++
                }
                if (ringHits < 9) continue

                var diskPixels = 0
                val scanRadius = (radius * 0.72f).roundToInt().coerceAtLeast(1)
                for (yy in max(0, cy.toInt() - scanRadius)..min(height - 1, cy.toInt() + scanRadius)) {
                    for (xx in max(0, cx.toInt() - scanRadius)..min(width - 1, cx.toInt() + scanRadius)) {
                        val dx = xx - cx
                        val dy = yy - cy
                        if (dx * dx + dy * dy <= radius * radius * 0.52f && mask[yy * width + xx]) diskPixels++
                    }
                }
                val expectedDiskPixels = (PI * radius * radius * 0.52).toFloat().coerceAtLeast(1f)
                val fill = (diskPixels / expectedDiskPixels).coerceIn(0f, 1f)
                if (fill < 0.34f) continue

                val kind = classifyDisk(width, height, pixels, cx, cy, radius, feltColor)
                val circularSupport = ringHits.toFloat() / ringSamples
                val shapeScore = (circularSupport * 0.68f + fill * 0.32f).coerceIn(0f, 1f)
                val confidence = (shapeScore * if (kind == BallKind.UNKNOWN) 0.72f else 1f).coerceIn(0f, 1f)
                found += BallCandidate(cx / width, cy / height, radius / width, confidence, kind)
                componentPeaks += Triple(cx, cy, radius)
                if (found.size >= 24) break
            }

            // Clear only the distance entries belonging to this component;
            // this avoids a full-frame allocation/fill on every live frame.
            for (i in 0 until tail) distance[queue[i]] = 0
            if (found.size >= 24) break
        }
        return found.sortedByDescending { it.confidence }.take(20)
    }

    private fun hypotDistance(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = ax - bx
        val dy = ay - by
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private data class Rgb(val r: Int, val g: Int, val b: Int)

    /**
     * Estimate the felt from the dominant green pixels in the table crop.
     * This lets a green object ball survive segmentation when its shade differs
     * from the cloth; a blanket green-hue rejection used to erase green solids.
     */
    private fun estimateFeltColor(pixels: IntArray): Rgb? {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (color in pixels) {
            val r = color ushr 16 and 255
            val g = color ushr 8 and 255
            val b = color and 255
            val hue = hueDegrees(r, g, b)
            if (hue in 72f..174f && g >= r * 0.88f && g >= b * 0.88f) {
                red += r
                green += g
                blue += b
                count++
            }
        }
        if (count < pixels.size / 100) return null
        return Rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
    }

    private fun isFeltPixel(color: Int, felt: Rgb?): Boolean {
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        val hue = hueDegrees(r, g, b)
        val greenish = hue in 72f..174f && g >= r * 0.88f && g >= b * 0.88f
        if (!greenish) return false
        if (felt == null) return true
        val dr = r - felt.r
        val dg = g - felt.g
        val db = b - felt.b
        return dr * dr + dg * dg + db * db <= 38 * 38
    }

    private fun isBallPixel(color: Int, felt: Rgb?): Boolean {
        val r = color shr 16 and 255
        val g = color shr 8 and 255
        val b = color and 255
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        // Reject the cloth before the dark-pixel shortcut. In dim captures,
        // green felt can fall below the brightness threshold; accepting it as
        // black-ball pixels merges the entire table into one component.
        if (isFeltPixel(color, felt)) return false
        if (hi < 68) return hi >= 10 // black 8-ball and dark shadowed ball pixels
        if (hi >= 150 && hi - lo <= 105) return true // white/cream cue and stripe
        // Neutral midtones are important for a shaded cue ball and the gray
        // edge of its printed logo. Shape validation filters isolated table noise.
        if (hi >= 68 && hi - lo <= 28) return true
        if (hi - lo < 24) return false
        val saturation = (hi - lo).toFloat() / hi.coerceAtLeast(1)
        return saturation >= 0.22f && hi >= 70
    }

    private fun classifyDisk(
        w: Int, h: Int, pixels: IntArray, cx: Float, cy: Float, radius: Float, felt: Rgb?
    ): BallKind {
        var white = 0
        var dark = 0
        var chromatic = 0
        var sampled = 0
        var centerWhite = 0
        var centerDark = 0
        var centerSamples = 0
        var medallionWhite = 0
        var medallionSamples = 0
        var eightMarkUpper = 0
        var eightMarkLower = 0
        val r = max(2, radius.toInt())
        val innerRadiusSquared = radius * radius * 0.78f
        val medallionRadiusSquared = radius * radius * 0.18f
        val markRadiusSquared = radius * radius * 0.075f
        for (y in max(0, cy.toInt() - r)..min(h - 1, cy.toInt() + r)) {
            for (x in max(0, cx.toInt() - r)..min(w - 1, cx.toInt() + r)) {
                val dx = x - cx
                val dy = y - cy
                val distanceSquared = dx * dx + dy * dy
                if (distanceSquared > innerRadiusSquared) continue
                val color = pixels[y * w + x]
                val red = color shr 16 and 255
                val green = color shr 8 and 255
                val blue = color and 255
                val hi = max(red, max(green, blue))
                val lo = min(red, min(green, blue))
                if (isFeltPixel(color, felt)) continue
                sampled++

                val whiteLike = hi >= 132 && hi - lo <= 82
                val darkLike = hi <= 82
                if (distanceSquared <= radius * radius * 0.04f) {
                    centerSamples++
                    if (whiteLike) centerWhite++
                    if (darkLike) centerDark++
                }
                // The 8-ball's white number medallion is a centered circular
                // patch. Count its white coverage separately from the dark
                // shell, then look for the two vertically separated dark
                // strokes/dots of the printed 8 inside that patch.
                if (distanceSquared <= medallionRadiusSquared) {
                    medallionSamples++
                    if (whiteLike) medallionWhite++
                    if (darkLike && distanceSquared <= markRadiusSquared) {
                        if (dy < 0f) eightMarkUpper++ else if (dy > 0f) eightMarkLower++
                    }
                }
                when {
                    whiteLike -> white++
                    darkLike -> dark++
                    hi >= 68 && hi - lo >= 24 -> chromatic++
                }
            }
        }
        if (sampled < 6) return BallKind.UNKNOWN
        val whiteRatio = white.toFloat() / sampled
        val darkRatio = dark.toFloat() / sampled
        val colorRatio = chromatic.toFloat() / sampled
        val centerWhiteRatio = if (centerSamples == 0) 0f else centerWhite.toFloat() / centerSamples
        val medallionWhiteRatio = if (medallionSamples == 0) 0f
            else medallionWhite.toFloat() / medallionSamples
        val centerDarkRatio = if (centerSamples == 0) 0f else centerDark.toFloat() / centerSamples

        return when {
            // A dark shell alone is never enough. Require a centered white
            // medallion plus dark evidence on both halves of the number mark;
            // this rejects plain dark balls and isolated glare.
            darkRatio >= 0.42f && medallionWhiteRatio >= 0.48f &&
                eightMarkUpper >= 1 && eightMarkLower >= 1 -> BallKind.EIGHT

            // Stripe evidence takes precedence over cue-white coverage.
            whiteRatio >= 0.14f && colorRatio >= 0.10f -> BallKind.STRIPED

            // Cue balls are predominantly neutral white across the disk.
            // Small dark logos/shadows are tolerated, but colored bands are not.
            whiteRatio >= 0.56f && centerWhiteRatio >= 0.50f &&
                darkRatio < 0.22f && colorRatio < 0.10f -> BallKind.CUE

            darkRatio >= 0.52f -> BallKind.DARK
            colorRatio >= 0.40f -> BallKind.SOLID
            colorRatio >= 0.20f -> BallKind.COLORED
            else -> BallKind.UNKNOWN
        }
    }

    private fun hueDegrees(r: Int, g: Int, b: Int): Float {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val hi = max(rf, max(gf, bf))
        val lo = min(rf, min(gf, bf))
        val delta = hi - lo
        if (delta <= 0.0001f) return 0f
        val hue = when (hi) {
            rf -> 60f * (((gf - bf) / delta) % 6f)
            gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }
        return if (hue < 0f) hue + 360f else hue
    }
}
