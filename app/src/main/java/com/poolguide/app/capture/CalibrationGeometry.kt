package com.poolguide.app.capture

import kotlin.math.max
import kotlin.math.min

/**
 * Pure pixel-independent calibration geometry.
 *
 * Bounds are normalized to the measured overlay: [0,1] on each axis.
 * Touch deltas are converted to normalized units exactly once by the caller.
 */
data class CalibrationFrame(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

enum class CalibrationControl { MOVE, TOP, RIGHT, BOTTOM, LEFT }

object CalibrationGeometry {
    const val MIN_WIDTH = 0.08f
    const val MIN_HEIGHT = 0.08f

    fun applyDrag(
        start: CalibrationFrame,
        control: CalibrationControl,
        dx: Float,
        dy: Float,
        minWidth: Float = MIN_WIDTH,
        minHeight: Float = MIN_HEIGHT
    ): CalibrationFrame {
        val mw = minWidth.coerceIn(0.001f, 1f)
        val mh = minHeight.coerceIn(0.001f, 1f)
        return when (control) {
            CalibrationControl.MOVE -> {
                val left = (start.left + dx).coerceIn(0f, 1f - start.width)
                val top = (start.top + dy).coerceIn(0f, 1f - start.height)
                CalibrationFrame(left, top, left + start.width, top + start.height)
            }
            CalibrationControl.TOP -> {
                val top = (start.top + dy).coerceIn(0f, start.bottom - mh)
                start.copy(top = top)
            }
            CalibrationControl.RIGHT -> {
                val right = (start.right + dx).coerceIn(start.left + mw, 1f)
                start.copy(right = right)
            }
            CalibrationControl.BOTTOM -> {
                val bottom = (start.bottom + dy).coerceIn(start.top + mh, 1f)
                start.copy(bottom = bottom)
            }
            CalibrationControl.LEFT -> {
                val left = (start.left + dx).coerceIn(0f, start.right - mw)
                start.copy(left = left)
            }
        }
    }

    fun screenToOverlayLocal(
        screenX: Float,
        screenY: Float,
        originX: Int,
        originY: Int
    ): Pair<Float, Float> = Pair(screenX - originX, screenY - originY)

    fun normalizedToPixels(frame: CalibrationFrame, width: Int, height: Int): IntArray {
        val safeWidth = max(1, width)
        val safeHeight = max(1, height)
        val left = (frame.left * safeWidth).toInt()
        val top = (frame.top * safeHeight).toInt()
        val right = (frame.right * safeWidth).toInt()
        val bottom = (frame.bottom * safeHeight).toInt()
        return intArrayOf(left, top, right, bottom, right - left, bottom - top)
    }
}
