package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Compact, non-touchable status chip.
 * It is kept in the top system-bar area, above the calibrated table ROI,
 * so it does not cover rails, pockets, or balls.
 */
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
    private val text = Paint(3).apply {
        color = -1
        textSize = 10f * d
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val bounds = RectF(initial)
    @Volatile private var frames = 0L
    @Volatile private var scan: TableScanDiagnostics? = null
    @Volatile private var datasetCount = 0
    @Volatile private var datasetEnabled = false

    fun setTouchStatus(value: String) { postInvalidateOnAnimation() }
    fun setBounds(r: RectF) { bounds.set(r); postInvalidateOnAnimation() }
    fun updateFrame(n: Long, s: TableScanDiagnostics?, samples: Int = 0, sampling: Boolean = false) {
        frames = n
        scan = s
        datasetCount = samples
        datasetEnabled = sampling
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        // 164dp x 32dp chip at the top-left. At the fixed 1600x720 layout
        // its bottom remains above the ROI's 171px top boundary.
        val left = 8f * d
        val top = 6f * d
        val right = 172f * d
        val bottom = 38f * d
        c.drawRoundRect(RectF(left, top, right, bottom), 7f * d, 7f * d, panel)

        val s = scan
        val status = when {
            s == null -> "STARTING TABLE SCAN"
            s.reason.startsWith("STABLE GEOMETRY") -> "TABLE GEOMETRY STABLE"
            s.reason.startsWith("VERIFYING") -> {
                val progress = s.reason.substringAfter("VERIFYING ").substringBefore(" ").ifBlank { "0/6" }
                "CHECKING TABLE  $progress"
            }
            else -> "SEARCHING TABLE  0/6"
        }
        val displayStatus = if (datasetEnabled) "DATASET  $datasetCount/200" else status
        c.drawText(displayStatus, left + 9f * d, top + 21f * d, text)
    }
}
