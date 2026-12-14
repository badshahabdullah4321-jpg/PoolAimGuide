package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale

/** Transparent, non-touchable diagnostics panel. The calibrated ROI is internal; no frame is drawn. */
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
    @Volatile private var frames = 0L
    @Volatile private var scan: TableScanDiagnostics? = null

    fun setTouchStatus(value: String) { postInvalidateOnAnimation() }
    fun setBounds(r: RectF) { bounds.set(r); postInvalidateOnAnimation() }
    fun updateFrame(n: Long, s: TableScanDiagnostics?) {
        frames = n
        scan = s
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val left = (bounds.left * captureWidth).toInt()
        val top = (bounds.top * captureHeight).toInt()
        val right = (bounds.right * captureWidth).toInt()
        val bottom = (bounds.bottom * captureHeight).toInt()
        c.drawRoundRect(RectF(10f*d, 18f*d, 410f*d, 184f*d), 8f*d, 8f*d, panel)
        c.drawText("POOLAIMGUIDE • FIXED TABLE REGION", 18f*d, 40f*d, text)
        c.drawText("Capture: ${captureWidth} x ${captureHeight} px • ${if (orientation == 2) "LANDSCAPE" else "PORTRAIT"} • ${densityDpi} dpi", 18f*d, 63f*d, text)
        c.drawText("ROI: LEFT $left  TOP $top  RIGHT $right  BOTTOM $bottom", 18f*d, 86f*d, text)
        c.drawText("Region: ${right-left} x ${bottom-top} px • Frames: $frames", 18f*d, 109f*d, text)
        val s = scan
        val line = if (s == null) "Geometry scan waiting…" else
            String.format(Locale.US, "%s • edge %.1f%%", s.reason, s.edgePercent)
        c.drawText(line, 18f*d, 132f*d, text)
        c.drawText("Fixed ROI active • no manual frame adjustment", 18f*d, 155f*d, text)
    }
}
