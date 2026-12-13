package com.poolguide.app.capture
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.hypot
class CaptureOverlayView(context: Context, initial: RectF?, initiallyCalibrating: Boolean, private val onSave: (RectF) -> Unit) : View(context) {
 private val density=resources.displayMetrics.density
 private val bg=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xE6101820.toInt() }
 private val txt=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFFFFFFFF.toInt(); textSize=13f*density }
 private val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFF42E879.toInt(); style=Paint.Style.STROKE; strokeWidth=3f*density }
 private val handles=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFFFFD166.toInt() }
 private val panel=RectF(10f*density,24f*density,365f*density,154f*density)
 private val saveButton=RectF(18f*density,105f*density,150f*density,143f*density)
 private val resetButton=RectF(162f*density,105f*density,294f*density,143f*density)
 private val bounds=RectF(initial ?: RectF(.10f,.20f,.90f,.80f))
 @Volatile private var frames=0L
 @Volatile private var scan: TableScanDiagnostics?=null
 private var calibrating=initiallyCalibrating
 private var dragMode=0
 private var lastX=0f
 private var lastY=0f
 fun updateFrame(value:Long,result:TableScanDiagnostics?){frames=value;scan=result;postInvalidateOnAnimation()}
 fun enterCalibration(){calibrating=true;invalidate()}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas)
  val r=RectF(bounds.left*width,bounds.top*height,bounds.right*width,bounds.bottom*height)
  canvas.drawRect(r,outline)
  arrayOf(r.left to r.top,r.right to r.top,r.left to r.bottom,r.right to r.bottom).forEach{(x,y)->canvas.drawCircle(x,y,if(calibrating)11f*density else 5f*density,handles)}
  canvas.drawRoundRect(panel,10f*density,10f*density,bg)
  if(calibrating){
   canvas.drawText("MANUAL TABLE CALIBRATION",18f*density,48f*density,txt)
   canvas.drawText("Drag yellow corners onto table edges.",18f*density,70f*density,txt)
   canvas.drawText("Drag inside frame to move it.",18f*density,91f*density,txt)
   canvas.drawRoundRect(saveButton,7f*density,7f*density,handles);canvas.drawRoundRect(resetButton,7f*density,7f*density,handles)
   txt.color=0xFF101820.toInt();canvas.drawText("SAVE FRAME",37f*density,130f*density,txt);canvas.drawText("RESET FRAME",181f*density,130f*density,txt);txt.color=0xFFFFFFFF.toInt()
  }else{
   canvas.drawText("PoolAimGuide • MANUAL FRAME SAVED",18f*density,48f*density,txt)
   canvas.drawText("Frames $frames",18f*density,69f*density,txt)
   canvas.drawText(String.format(Locale.US,"BOX L%.1f T%.1f R%.1f B%.1f%%",bounds.left*100,bounds.top*100,bounds.right*100,bounds.bottom*100),18f*density,90f*density,txt)
   canvas.drawText("Tap Recalibrate in app to adjust.",18f*density,112f*density,txt)
  }
 }
 override fun onTouchEvent(event:MotionEvent):Boolean{
  if(!calibrating)return false
  val x=event.x;val y=event.y;val nx=x/width.coerceAtLeast(1);val ny=y/height.coerceAtLeast(1)
  when(event.actionMasked){
   MotionEvent.ACTION_DOWN->{
    if(saveButton.contains(x,y)){onSave(RectF(bounds));return true}
    if(resetButton.contains(x,y)){bounds.set(.10f,.20f,.90f,.80f);invalidate();return true}
    val pts=arrayOf(bounds.left to bounds.top,bounds.right to bounds.top,bounds.left to bounds.bottom,bounds.right to bounds.bottom)
    var nearest=0;var dist=Float.MAX_VALUE
    pts.forEachIndexed{i,p->val d=hypot((nx-p.first)*width,(ny-p.second)*height);if(d<dist){dist=d;nearest=i}}
    dragMode=if(dist<72f*density)nearest+1 else if(bounds.contains(nx,ny))5 else 0
    lastX=nx;lastY=ny;return dragMode!=0
   }
   MotionEvent.ACTION_MOVE->{
    val dx=nx-lastX;val dy=ny-lastY
    when(dragMode){
     1->{bounds.left=(bounds.left+dx).coerceIn(0f,bounds.right-.08f);bounds.top=(bounds.top+dy).coerceIn(0f,bounds.bottom-.08f)}
     2->{bounds.right=(bounds.right+dx).coerceIn(bounds.left+.08f,1f);bounds.top=(bounds.top+dy).coerceIn(0f,bounds.bottom-.08f)}
     3->{bounds.left=(bounds.left+dx).coerceIn(0f,bounds.right-.08f);bounds.bottom=(bounds.bottom+dy).coerceIn(bounds.top+.08f,1f)}
     4->{bounds.right=(bounds.right+dx).coerceIn(bounds.left+.08f,1f);bounds.bottom=(bounds.bottom+dy).coerceIn(bounds.top+.08f,1f)}
     5->{val w=bounds.width();val h=bounds.height();val l=(bounds.left+dx).coerceIn(0f,1f-w);val t=(bounds.top+dy).coerceIn(0f,1f-h);bounds.set(l,t,l+w,t+h)}
    }
    lastX=nx;lastY=ny;invalidate();return dragMode!=0
   }
   MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{val handled=dragMode!=0;dragMode=0;return handled}
  }
  return true
 }
}
