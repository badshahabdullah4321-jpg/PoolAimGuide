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
 private var sourceWidth=1; private var sourceHeight=1
 fun setGuides(value:GuideResult,width:Int,height:Int){result=value;sourceWidth=width;sourceHeight=height;invalidate()}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas); val sx=width.toFloat()/sourceWidth; val sy=height.toFloat()/sourceHeight
  result.table?.let{paint.color=0xAA00E676.toInt();paint.style=Paint.Style.STROKE;paint.strokeWidth=2.2f;canvas.drawRect(RectF(it.left*sx,it.top*sy,it.right*sx,it.bottom*sy),paint)}
  result.lines.forEach{line->paint.color=line.color;paint.style=Paint.Style.STROKE;paint.strokeWidth=line.width;paint.strokeCap=Paint.Cap.ROUND;canvas.drawLine(line.x1*sx,line.y1*sy,line.x2*sx,line.y2*sy,paint)}
  paint.style=Paint.Style.FILL;paint.color=0xDDFFFFFF.toInt();paint.textSize=26f;canvas.drawText("PoolAimGuide • ${result.detectedBalls} objects",22f,42f,paint)
  paint.textSize=20f;canvas.drawText(result.message,22f,70f,paint)
 }
}
