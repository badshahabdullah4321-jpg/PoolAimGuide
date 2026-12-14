package com.poolguide.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale

/** Transparent, non-touchable guide. Only narrow green edge/centre targets receive touch input; all other screen touches pass through. */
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
    private val framePaint = Paint(3).apply {
        color = 0xFF20E070.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * d
    }
    private val cornerPaint = Paint(3).apply { color = 0xFF20E070.toInt(); style = Paint.Style.FILL }
    private val dragPaint = Paint(3).apply { color = 0xFFFFD400.toInt(); style = Paint.Style.FILL }
    private val dragOutline = Paint(3).apply { color = 0xFF111111.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * d }
    private val dragText = Paint(3).apply { color = 0xFF111111.toInt(); textSize = 10f * d; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val bounds = RectF(initial)
    private val screenOrigin = IntArray(2)
    @Volatile private var frames = 0L
    @Volatile private var scan: TableScanDiagnostics? = null
    @Volatile private var touchStatus: String = "TOUCH: NONE • Drag a GREEN edge or centre MOVE control"

    fun setTouchStatus(value: String) {
        touchStatus = value
        postInvalidateOnAnimation()
    }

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
        val l = bounds.left * width
        val t = bounds.top * height
        val r = bounds.right * width
        val b = bounds.bottom * height
        c.drawRect(l, t, r, b, framePaint)
        val handle = 7f * d
        c.drawCircle(l, t, handle, cornerPaint)
        c.drawCircle(r, t, handle, cornerPaint)
        c.drawCircle(l, b, handle, cornerPaint)
        c.drawCircle(r, b, handle, cornerPaint)
        // Draw green grab bars directly on the frame edges; matching small
        // touch windows sit over these bars while the rest of the game stays touchable.
        val bar = 18f * d
        val barPaint = Paint(3).apply { color = 0xFF20E070.toInt(); style = Paint.Style.FILL }
        val barOutline = Paint(3).apply { color = 0xFF07130B.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f*d }
        val labelPaint = Paint(3).apply { color = 0xFF07130B.toInt(); textSize = 10f*d; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        val edgeBars = listOf(
            RectF((l+r)/2f-58f*d, t-bar, (l+r)/2f+58f*d, t+bar),
            RectF(r-bar, (t+b)/2f-58f*d, r+bar, (t+b)/2f+58f*d),
            RectF((l+r)/2f-58f*d, b-bar, (l+r)/2f+58f*d, b+bar),
            RectF(l-bar, (t+b)/2f-58f*d, l+bar, (t+b)/2f+58f*d)
        )
        val names = listOf("TOP", "RIGHT", "BOTTOM", "LEFT")
        edgeBars.forEachIndexed { index, rect ->
            c.drawRoundRect(rect, 8f*d, 8f*d, barPaint)
            c.drawRoundRect(rect, 8f*d, 8f*d, barOutline)
            c.drawText(names[index], rect.centerX(), rect.centerY()+labelPaint.textSize*.35f, labelPaint)
        }
        val centerX=(l+r)/2f
        val centerY=(t+b)/2f
        val moveRect=RectF(centerX-38f*d,centerY-38f*d,centerX+38f*d,centerY+38f*d)
        c.drawRoundRect(moveRect,12f*d,12f*d,barPaint)
        c.drawRoundRect(moveRect,12f*d,12f*d,barOutline)
        c.drawText("MOVE",centerX,centerY+labelPaint.textSize*.35f,labelPaint)

        val sx = screenOrigin[0].toFloat()
        val sy = screenOrigin[1].toFloat()
        val left = (sx + l).toInt()
        val top = (sy + t).toInt()
        val right = (sx + r).toInt()
        val bottom = (sy + b).toInt()
        val frameW = right - left
        val frameH = bottom - top

        c.drawRoundRect(RectF(10f*d, 18f*d, 390f*d, 250f*d), 8f*d, 8f*d, panel)
        c.drawText("LIVE FRAME ADJUSTMENT", 18f*d, 39f*d, text)
        c.drawText("Screen/capture: ${captureWidth} x ${captureHeight} px", 18f*d, 61f*d, text)
        c.drawText("Overlay: ${width} x ${height} px  origin: ${screenOrigin[0]},${screenOrigin[1]}", 18f*d, 82f*d, text)
        c.drawText("Orientation: ${if (orientation == 2) "LANDSCAPE" else "PORTRAIT"} • ${densityDpi} dpi", 18f*d, 103f*d, text)
        c.drawText("LEFT: $left   TOP: $top", 18f*d, 130f*d, text)
        c.drawText("RIGHT: $right   BOTTOM: $bottom", 18f*d, 152f*d, text)
        c.drawText("FRAME SIZE: ${frameW} x ${frameH} px", 18f*d, 174f*d, text)
        c.drawText("Frames: $frames • Drag GREEN edge bars (TOP/RIGHT/BOTTOM/LEFT); centre = MOVE", 18f*d, 196f*d, text)
        val s = scan
        val line = if (s == null) "Adjust until the green frame fits the table inside" else
            String.format(Locale.US, "%s • edge %.1f%%", s.reason, s.edgePercent)
        c.drawText(line, 18f*d, 217f*d, text)
        c.drawText(touchStatus, 18f*d, 240f*d, text)
    }
}
