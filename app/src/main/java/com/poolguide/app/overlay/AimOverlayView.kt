package com.poolguide.app.overlay
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.poolguide.app.vision.GuideResult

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
        if(current.guidesReady){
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
        canvas.drawText(label,12f*resources.displayMetrics.density,28f*resources.displayMetrics.density,paint)
    }
}
