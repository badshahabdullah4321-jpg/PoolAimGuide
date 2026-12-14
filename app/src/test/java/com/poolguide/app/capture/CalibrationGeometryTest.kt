package com.poolguide.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationGeometryTest {
    private val initial = CalibrationFrame(.10f, .20f, .90f, .80f)

    @Test fun movePreservesSizeAndMovesInAllDirections() {
        val moved = CalibrationGeometry.applyDrag(initial, CalibrationControl.MOVE, -.05f, .03f)
        assertEquals(.80f, moved.width, .0001f)
        assertEquals(.60f, moved.height, .0001f)
        assertEquals(.05f, moved.left, .0001f)
        assertEquals(.23f, moved.top, .0001f)
    }

    @Test fun moveClampsToScreen() {
        val moved = CalibrationGeometry.applyDrag(initial, CalibrationControl.MOVE, 1f, -1f)
        assertEquals(.20f, moved.left, .0001f)
        assertEquals(0f, moved.top, .0001f)
        assertEquals(1f, moved.right, .0001f)
        assertEquals(.60f, moved.bottom, .0001f)
    }

    @Test fun eachEdgeResizesWithoutMovingOppositeEdge() {
        val top = CalibrationGeometry.applyDrag(initial, CalibrationControl.TOP, 0f, .05f)
        assertEquals(initial.bottom, top.bottom, .0001f)
        val right = CalibrationGeometry.applyDrag(initial, CalibrationControl.RIGHT, -.05f, 0f)
        assertEquals(initial.left, right.left, .0001f)
        val bottom = CalibrationGeometry.applyDrag(initial, CalibrationControl.BOTTOM, 0f, -.05f)
        assertEquals(initial.top, bottom.top, .0001f)
        val left = CalibrationGeometry.applyDrag(initial, CalibrationControl.LEFT, .05f, 0f)
        assertEquals(initial.right, left.right, .0001f)
    }

    @Test fun edgeResizeCannotInvertOrBecomeTooSmall() {
        val top = CalibrationGeometry.applyDrag(initial, CalibrationControl.TOP, 0f, 2f)
        val right = CalibrationGeometry.applyDrag(initial, CalibrationControl.RIGHT, -2f, 0f)
        val bottom = CalibrationGeometry.applyDrag(initial, CalibrationControl.BOTTOM, 0f, -2f)
        val left = CalibrationGeometry.applyDrag(initial, CalibrationControl.LEFT, 2f, 0f)
        assertTrue(top.height + 0.0001f >= CalibrationGeometry.MIN_HEIGHT)
        assertTrue(right.width + 0.0001f >= CalibrationGeometry.MIN_WIDTH)
        assertTrue(bottom.height + 0.0001f >= CalibrationGeometry.MIN_HEIGHT)
        assertTrue(left.width + 0.0001f >= CalibrationGeometry.MIN_WIDTH)
    }

    @Test fun screenCoordinatesConvertUsingMeasuredOrigin() {
        val local = CalibrationGeometry.screenToOverlayLocal(330f, 240f, 100, 40)
        assertEquals(230f, local.first, .0001f)
        assertEquals(200f, local.second, .0001f)
    }

    @Test fun pixelCoordinatesIncludeSize() {
        val px = CalibrationGeometry.normalizedToPixels(initial, 1000, 500)
        assertEquals(100, px[0])
        assertEquals(100, px[1])
        assertEquals(900, px[2])
        assertEquals(400, px[3])
        assertEquals(800, px[4])
        assertEquals(300, px[5])
    }
}
