package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale

/** Non-touchable full-display measurement overlay with explicit screen-origin diagnostics. */
class CaptureOverlayView(
    context: Context,
    initial: RectF,
    private val captureWidth: Int,
    private val captureHeight: Int,
    private val densityDpi: Int,
    private val orientation: Int
) : View(context) {
    private val d = resources.displayMetrics.density
    private val panel = Paint(3).apply { color = 0xD9101820.toInt() }
    private val text = Paint(3).apply { color = -1; textSize = 12f * d }
    private val bounds = RectF(initial)
    private val screenOrigin = IntArray(2)
    @Volatile private var frames = 0L
    @Volatile private var scan: TableScanDiagnostics? = null

    fun setBounds(r: RectF) {
        bounds.set(r)
        postInvalidateOnAnimation()
    }

    fun updateFrame(n: Long, s: TableScanDiagnostics?) {
        frames = n
        scan = s
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        getLocationOnScreen(screenOrigin)
        c.drawRoundRect(RectF(10f*d, 18f*d, 350f*d, 184f*d), 8f*d, 8f*d, panel)
        c.drawText("STEP 1 • FULL SCREEN MEASURE", 18f*d, 39f*d, text)
        c.drawText("Capture: ${captureWidth} × ${captureHeight} px", 18f*d, 61f*d, text)
        c.drawText("Overlay view: ${width} × ${height} px", 18f*d, 82f*d, text)
        c.drawText("Screen origin: ${screenOrigin[0]}, ${screenOrigin[1]} px", 18f*d, 103f*d, text)
        c.drawText("Density: ${densityDpi} dpi • ${if (orientation == 2) "LANDSCAPE" else "PORTRAIT"}", 18f*d, 124f*d, text)
        c.drawText("Frames: $frames", 18f*d, 145f*d, text)
        val s = scan
        val line = if (s == null) "Scan paused • dimensions only" else
            String.format(Locale.US, "%s • edge %.1f%%", s.reason, s.edgePercent)
        c.drawText(line, 18f*d, 166f*d, text)
    }
}
