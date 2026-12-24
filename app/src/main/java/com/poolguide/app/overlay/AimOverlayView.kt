package com.poolguide.app.overlay
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.poolguide.app.vision.GuideResult
import com.poolguide.app.vision.PoolBallDetector

class AimOverlayView(context:Context):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    @Volatile private var result=GuideResult()
    @Volatile private var sourceWidth=1
    @Volatile private var sourceHeight=1
    fun setGuides(value:GuideResult,frameWidth:Int,frameHeight:Int){
        result=value;sourceWidth=frameWidth.coerceAtLeast(1);sourceHeight=frameHeight.coerceAtLeast(1);postInvalidate()
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val current=result
        val sx=width.toFloat()/sourceWidth.toFloat()
        val sy=height.toFloat()/sourceHeight.toFloat()
        current.pockets.forEach { pocket ->
            paint.color=0xFFFFD54F.toInt();paint.style=Paint.Style.STROKE
            paint.strokeWidth=2f* ((sx+sy)*0.5f)
            canvas.drawCircle(pocket.x.toFloat()*sx,pocket.y.toFloat()*sy,7f*resources.displayMetrics.density,paint)
        }
        if(current.guidesReady){
            current.cueStickLine?.let { cueLine ->
                paint.color=0xFFFFFFFF.toInt();paint.style=Paint.Style.STROKE
                paint.strokeWidth=cueLine.width*((sx+sy)*0.5f)
                canvas.drawLine(cueLine.x1*sx,cueLine.y1*sy,cueLine.x2*sx,cueLine.y2*sy,paint)
            }
            current.table?.let{
                paint.color=0xAA00E676.toInt();paint.style=Paint.Style.STROKE;paint.strokeWidth=2f
                canvas.drawRect(RectF(it.left*sx,it.top*sy,it.right*sx,it.bottom*sy),paint)
            }
            current.lines.forEach{
                paint.color=it.color;paint.style=Paint.Style.STROKE
                paint.strokeWidth=it.width*((sx+sy)*0.5f);paint.strokeCap=Paint.Cap.ROUND
                canvas.drawLine(it.x1*sx,it.y1*sy,it.x2*sx,it.y2*sy,paint)
            }
        }
        paint.style=Paint.Style.FILL;paint.color=0xEEFFFFFF.toInt()
        paint.textSize=17f*resources.displayMetrics.density
        val label=if(current.guidesReady) "PoolAimGuide • ${current.detectedBalls} balls" else "PoolAimGuide • ${current.message}"
        val density=resources.displayMetrics.density
        canvas.drawText(label,12f*density,28f*density,paint)
        paint.textSize=11f*density
        paint.color=if(PoolBallDetector.diagnostics().startsWith("AI READY")) 0xFF80CBC4.toInt() else 0xFFFFCC80.toInt()
        canvas.drawText(PoolBallDetector.diagnostics(),12f*density,47f*density,paint)
        if(current.guidesReady){
            paint.textSize=10f*density
            paint.color=0xFFFFF59D.toInt()
            val classes="Solid ${current.solidCount} • Striped ${current.stripedCount} • 8-ball ${current.eightCount}"
            canvas.drawText(classes,12f*density,64f*density,paint)
            paint.color=0xFFFFCC80.toInt()
            canvas.drawText(current.strategyMessage,12f*density,80f*density,paint)
        }
    }
}
