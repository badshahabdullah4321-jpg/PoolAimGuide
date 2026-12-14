package com.poolguide.app.capture

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Lightweight color/shape candidate detector. Coordinates are normalized to the supplied ROI. */
data class BallCandidate(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val confidence: Float,
    val kind: BallKind
)

enum class BallKind { CUE, DARK, SOLID, STRIPED, COLORED, UNKNOWN }

object LiveBallDetector {
    fun detect(width: Int, height: Int, pixels: IntArray): List<BallCandidate> {
        if (width < 8 || height < 8 || pixels.size < width * height) return emptyList()
        val mask = BooleanArray(width * height)
        for (i in 0 until width * height) mask[i] = isBallPixel(pixels[i])
        val seen = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val found = ArrayList<BallCandidate>()
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = width; var minY = height; var maxX = 0; var maxY = 0
            var sumX = 0L; var sumY = 0L; var count = 0
            while (head < tail) {
                val p = queue[head++]
                val x = p % width; val y = p / width
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
                sumX += x; sumY += y; count++
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx; val ny = y + dy
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val ni = ny * width + nx
                    if (mask[ni] && !seen[ni]) { seen[ni] = true; queue[tail++] = ni }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val diameter = (bw + bh) / 2f
            val aspect = min(bw, bh).toFloat() / max(bw, bh).toFloat()
            val fill = count.toFloat() / (bw * bh).coerceAtLeast(1)
            if (count < 18 || diameter !in 7f..42f || aspect < 0.62f || fill !in 0.28f..1.0f) continue
            val cx = sumX.toFloat() / count
            val cy = sumY.toFloat() / count
            val radius = diameter / 2f
            val kind = classifyDisk(width, height, pixels, cx, cy, radius)
            val shapeScore = (aspect * 0.55f + min(1f, fill / 0.72f) * 0.45f).coerceIn(0f, 1f)
            found += BallCandidate(cx / width, cy / height, radius / width, shapeScore, kind)
        }
        return found.sortedByDescending { it.confidence }.take(20)
    }

    private fun isBallPixel(color: Int): Boolean {
        val r = color shr 16 and 255; val g = color shr 8 and 255; val b = color and 255
        val maxC = max(r, max(g, b)); val minC = min(r, min(g, b))
        val whiteOrGray = minC > 145 && maxC - minC < 100
        val dark = maxC in 14..82
        val nonFelt = !(g > r * 1.08f && g > b * 1.05f && g > 58)
        val chromatic = nonFelt && maxC > 48 && maxC - minC > 22
        return whiteOrGray || dark || chromatic
    }

    private fun classifyDisk(w: Int, h: Int, pixels: IntArray, cx: Float, cy: Float, radius: Float): BallKind {
        var white = 0; var dark = 0; var chromatic = 0; var sampled = 0
        val r = max(2, radius.toInt())
        for (y in max(0, cy.toInt()-r)..min(h-1, cy.toInt()+r)) {
            for (x in max(0, cx.toInt()-r)..min(w-1, cx.toInt()+r)) {
                val dx = x - cx; val dy = y - cy
                if (dx*dx + dy*dy > radius*radius*0.72f) continue
                val c = pixels[y*w+x]
                val red = c shr 16 and 255; val green = c shr 8 and 255; val blue = c and 255
                val hi = max(red, max(green, blue)); val lo = min(red, min(green, blue))
                val felt = green > red * 1.08f && green > blue * 1.05f && green > 58
                sampled++
                when {
                    lo > 145 && hi-lo < 100 -> white++
                    hi in 14..82 && hi-lo < 55 -> dark++
                    !felt && hi > 48 && hi-lo > 22 -> chromatic++
                }
            }
        }
        if (sampled == 0) return BallKind.UNKNOWN
        val whiteRatio = white.toFloat()/sampled
        val darkRatio = dark.toFloat()/sampled
        val colorRatio = chromatic.toFloat()/sampled
        return when {
            whiteRatio > 0.72f -> BallKind.CUE
            darkRatio > 0.62f -> BallKind.DARK
            whiteRatio > 0.18f && colorRatio > 0.12f -> BallKind.STRIPED
            colorRatio > 0.48f -> BallKind.SOLID
            colorRatio > 0.25f -> BallKind.COLORED
            else -> BallKind.UNKNOWN
        }
    }
}
