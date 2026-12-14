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
    @Volatile private var balls: List<BallCandidate> = emptyList()
    @Volatile private var guide: AimGuide? = null
    @Volatile private var outcome: ShotOutcome? = null
    private val ballPaint = Paint(3).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
    private val cuePathPaint = Paint(3).apply { color = 0xFF35D8FF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * d }
    private val objectPathPaint = Paint(3).apply { color = 0xFFFFC247.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * d }

    fun setTouchStatus(value: String) { postInvalidateOnAnimation() }
    fun setBounds(r: RectF) { bounds.set(r); postInvalidateOnAnimation() }
    fun updateFrame(n: Long, s: TableScanDiagnostics?, samples: Int = 0, sampling: Boolean = false, detectedBalls: List<BallCandidate> = emptyList(), aimGuide: AimGuide? = null, outcome: ShotOutcome? = null) {
        frames = n
        scan = s
        datasetCount = samples
        datasetEnabled = sampling
        balls = detectedBalls
        guide = aimGuide
        this.outcome = outcome
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val left = 8f * d
        val top = 6f * d
        val right = 172f * d
        val bottom = 38f * d
        c.drawRoundRect(RectF(left, top, right, bottom), 7f * d, 7f * d, panel)

        balls.forEach { ball ->
            val cx = (bounds.left + ball.centerX * bounds.width()) * width
            val cy = (bounds.top + ball.centerY * bounds.height()) * height
            val radius = (ball.radius * bounds.width() * width).coerceIn(5f * d, 30f * d)
            ballPaint.color = when (ball.kind) {
                BallKind.CUE -> 0xFF35D8FF.toInt()
                BallKind.EIGHT -> 0xFFFFD54F.toInt()
                BallKind.DARK -> 0xFFB0B7C3.toInt()
                BallKind.SOLID, BallKind.COLORED -> 0xFFFF5B5B.toInt()
                BallKind.STRIPED -> 0xFFB88CFF.toInt()
                BallKind.UNKNOWN -> 0xFFFFFFFF.toInt()
            }
            c.drawCircle(cx, cy, radius, ballPaint)
        }
        guide?.let { g ->
            fun sx(x: Float) = (bounds.left + x * bounds.width()) * width
            fun sy(y: Float) = (bounds.top + y * bounds.height()) * height
            c.drawLine(sx(g.cueX), sy(g.cueY), sx(g.ghostX), sy(g.ghostY), cuePathPaint)
            if (g.shotType == "COMBO" && g.comboX != null && g.comboY != null &&
                g.comboGhostX != null && g.comboGhostY != null) {
                c.drawLine(sx(g.objectX), sy(g.objectY), sx(g.comboGhostX), sy(g.comboGhostY), objectPathPaint)
                c.drawLine(sx(g.comboX), sy(g.comboY), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
                c.drawCircle(sx(g.comboGhostX), sy(g.comboGhostY), 6f * d, objectPathPaint)
                c.drawCircle(sx(g.comboX), sy(g.comboY), 5f * d, objectPathPaint)
            } else if (g.bankX != null && g.bankY != null) {
                c.drawLine(sx(g.objectX), sy(g.objectY), sx(g.bankX), sy(g.bankY), objectPathPaint)
                if (g.bank2X != null && g.bank2Y != null) {
                    c.drawLine(sx(g.bankX), sy(g.bankY), sx(g.bank2X), sy(g.bank2Y), objectPathPaint)
                    if (g.bank3X != null && g.bank3Y != null) {
                        c.drawLine(sx(g.bank2X), sy(g.bank2Y), sx(g.bank3X), sy(g.bank3Y), objectPathPaint)
                        if (g.bank4X != null && g.bank4Y != null) {
                            c.drawLine(sx(g.bank3X), sy(g.bank3Y), sx(g.bank4X), sy(g.bank4Y), objectPathPaint)
                            c.drawLine(sx(g.bank4X), sy(g.bank4Y), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
                            c.drawCircle(sx(g.bank4X), sy(g.bank4Y), 5f * d, objectPathPaint)
                        } else {
                            c.drawLine(sx(g.bank3X), sy(g.bank3Y), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
                        }
                        c.drawCircle(sx(g.bank3X), sy(g.bank3Y), 5f * d, objectPathPaint)
                    } else {
                        c.drawLine(sx(g.bank2X), sy(g.bank2Y), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
                    }
                    c.drawCircle(sx(g.bank2X), sy(g.bank2Y), 5f * d, objectPathPaint)
                } else {
                    c.drawLine(sx(g.bankX), sy(g.bankY), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
                }
                c.drawCircle(sx(g.bankX), sy(g.bankY), 5f * d, objectPathPaint)
            } else {
                c.drawLine(sx(g.objectX), sy(g.objectY), sx(g.pocketX), sy(g.pocketY), objectPathPaint)
            }
            c.drawCircle(sx(g.ghostX), sy(g.ghostY), 7f * d, cuePathPaint)
        }
        val s = scan
        val status = when {
            s == null -> "STARTING TABLE SCAN"
            s.reason.startsWith("FIXED ROI") -> "TABLE ROI READY"
            s.reason.startsWith("STABLE GEOMETRY") -> "TABLE GEOMETRY STABLE"
            s.reason.startsWith("VERIFYING") -> {
                val progress = s.reason.substringAfter("VERIFYING ").substringBefore(" ").ifBlank { "0/6" }
                "CHECKING TABLE  $progress"
            }
            else -> "SEARCHING TABLE  0/6"
        }
        val displayStatus = when {
            datasetEnabled -> "DATASET  $datasetCount/200"
            outcome?.kind == ShotOutcomeKind.POT_CONFIRMED_CANDIDATE -> "POT CANDIDATE  •  PREPARING NEXT"
            outcome?.kind == ShotOutcomeKind.CUE_SCRATCH_CANDIDATE -> "CUE SCRATCH CANDIDATE"
            outcome?.kind == ShotOutcomeKind.SHOT_WITHOUT_POT -> "SHOT COMPLETE  •  NO POT"
            outcome?.kind == ShotOutcomeKind.STATE_UNCERTAIN -> "SHOT RESULT UNCERTAIN  •  GUIDE PAUSED"
            guide != null -> "${guide!!.shotType} AIM GUIDE  •  ${balls.size} BALLS"
            balls.isNotEmpty() -> "BALL CANDIDATES  ${balls.size}"
            else -> status
        }
        c.drawText(displayStatus, left + 9f * d, top + 21f * d, text)
    }
}
