package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Non-touchable overlay showing the candidate table boundary from live capture. */
class CaptureOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC101820.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 13f * density }
    private val tablePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF42E879.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * density
    }
    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD166.toInt() }
    private val badge = RectF(12f * density, 36f * density, 292f * density, 84f * density)
    @Volatile private var frames = 0L
    @Volatile private var detection: TableDetection? = null

    fun updateFrame(value: Long, result: TableDetection?) {
        frames = value
        detection = result
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val found = detection
        if (found != null) {
            val rect = RectF(found.left * width, found.top * height, found.right * width, found.bottom * height)
            canvas.drawRoundRect(rect, 8f * density, 8f * density, tablePaint)
            val radius = 5f * density
            val midX = rect.centerX()
            val points = arrayOf(
                rect.left to rect.top, midX to rect.top, rect.right to rect.top,
                rect.left to rect.bottom, midX to rect.bottom, rect.right to rect.bottom
            )
            points.forEach { (x, y) -> canvas.drawCircle(x, y, radius, pocketPaint) }
        }
        canvas.drawRoundRect(badge, 10f * density, 10f * density, backgroundPaint)
        canvas.drawText("PoolAimGuide  •  TABLE SCAN", 22f * density, 55f * density, textPaint)
        val message = if (found == null) "Frames: $frames  •  Table not found"
            else "Frames: $frames  •  Candidate \${(found.confidence * 100).toInt()}%"
        canvas.drawText(message, 22f * density, 73f * density, textPaint)
    }
}
