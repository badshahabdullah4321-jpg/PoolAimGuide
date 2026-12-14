package com.poolguide.app.capture

import kotlin.math.max
import kotlin.math.min

/** Lightweight live-frame ball candidate detector. Coordinates are normalized to the supplied ROI. */
data class BallCandidate(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val confidence: Float,
    val kind: BallKind
)

enum class BallKind { CUE, DARK, COLORED, UNKNOWN }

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
            val color = sampleCenterColor(width, height, pixels, cx.toInt(), cy.toInt(), max(2, diameter.toInt() / 4))
            val kind = classify(color)
            val shapeScore = (aspect * 0.55f + min(1f, fill / 0.72f) * 0.45f).coerceIn(0f, 1f)
            found += BallCandidate(cx / width, cy / height, diameter / 2f / width, shapeScore, kind)
        }
        return found.sortedByDescending { it.confidence }.take(20)
    }

    private fun isBallPixel(color: Int): Boolean {
        val r = color shr 16 and 255; val g = color shr 8 and 255; val b = color and 255
        val maxC = max(r, max(g, b)); val minC = min(r, min(g, b))
        val whiteOrGray = minC > 145 && maxC - minC < 90
        val nonFelt = !(g > r * 1.08f && g > b * 1.05f && g > 58)
        return whiteOrGray || (nonFelt && maxC > 48 && maxC - minC > 22)
    }

    private fun sampleCenterColor(w: Int, h: Int, p: IntArray, x: Int, y: Int, radius: Int): Int {
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (yy in max(0, y-radius)..min(h-1, y+radius)) for (xx in max(0, x-radius)..min(w-1, x+radius)) {
            val c = p[yy*w+xx]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++
        }
        return (0xff shl 24) or ((r/n).toInt() shl 16) or ((g/n).toInt() shl 8) or (b/n).toInt()
    }

    private fun classify(c: Int): BallKind {
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        val hi = max(r, max(g,b)); val lo = min(r, min(g,b))
        return when {
            lo > 175 && hi-lo < 65 -> BallKind.CUE
            hi < 82 -> BallKind.DARK
            hi-lo > 42 -> BallKind.COLORED
            else -> BallKind.UNKNOWN
        }
    }
}
