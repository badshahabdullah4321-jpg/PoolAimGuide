package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Full-screen transparent, non-interactive overlay used only to verify capture startup. */
class CaptureOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC101820.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 14f * density
    }
    private val badge = RectF(12f * density, 36f * density, 260f * density, 82f * density)
    @Volatile private var frames = 0L

    fun setFrameCount(value: Long) {
        frames = value
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRoundRect(badge, 10f * density, 10f * density, backgroundPaint)
        canvas.drawText("PoolAimGuide  •  CAPTURE ACTIVE", 22f * density, 55f * density, textPaint)
        canvas.drawText("Frames received: $frames", 22f * density, 73f * density, textPaint)
    }
}
