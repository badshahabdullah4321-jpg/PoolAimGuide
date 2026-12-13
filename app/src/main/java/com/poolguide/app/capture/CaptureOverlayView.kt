package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale

class CaptureOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101820.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 12f * density }
    private val table = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF42E879.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * density
    }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD166.toInt() }
    private val badge = RectF(10f * density, 30f * density, 350f * density, 158f * density)
    @Volatile private var frames = 0L
    @Volatile private var scan: TableScanDiagnostics? = null

    fun updateFrame(value: Long, result: TableScanDiagnostics?) {
        frames = value
        scan = result
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = scan
        val d = s?.detection
        if (d != null) {
            val r = RectF(d.left * width, d.top * height, d.right * width, d.bottom * height)
            canvas.drawRect(r, table)
            arrayOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)
                .forEach { (x, y) -> canvas.drawCircle(x, y, 5f * density, corner) }
        }
        canvas.drawRoundRect(badge, 9f * density, 9f * density, bg)
        canvas.drawText("PoolAimGuide • COLOUR-FREE SCAN", 18f * density, 49f * density, txt)
        canvas.drawText("Frames $frames  ${s?.sampleWidth ?: 0}x${s?.sampleHeight ?: 0}", 18f * density, 68f * density, txt)
        val status = if (s == null) "Waiting for first frame"
            else if (d != null) "GEOMETRY CANDIDATE ${(d.confidence * 100).toInt()}%"
            else "NOT FOUND: ${s.reason}"
        canvas.drawText(status, 18f * density, 87f * density, txt)
        val stats = if (s == null) "Edge scan pending"
            else String.format(Locale.US, "Edge detail %.1f%%  RGB %d/%d/%d", s.edgePercent, s.meanRed, s.meanGreen, s.meanBlue)
        canvas.drawText(stats, 18f * density, 106f * density, txt)
        val bounds = if (d == null) "BOX --" else String.format(Locale.US, "BOX L%.0f T%.0f R%.0f B%.0f%%", d.left * 100f, d.top * 100f, d.right * 100f, d.bottom * 100f)
        canvas.drawText(bounds, 18f * density, 125f * density, txt)
        canvas.drawText("Overlay ${width}x${height}", 18f * density, 144f * density, txt)
    }
}
