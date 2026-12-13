package com.poolguide.app.capture
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.util.Locale
/** Non-touchable full-screen guide; independent small handle windows receive calibration touches. */
class CaptureOverlayView(context:Context,initial:RectF):View(context){
 private val d=resources.displayMetrics.density
 private val outline=Paint(3).apply{color=0xFF42E879.toInt();style=Paint.Style.STROKE;strokeWidth=3f*d}
 private val panel=Paint(3).apply{color=0xC9101820.toInt()}
 private val autoOutline=Paint(3).apply{color=0xFF42D9FF.toInt();style=Paint.Style.STROKE;strokeWidth=2f*d}
 private val text=Paint(3).apply{color=-1;textSize=12f*d}
 private val bounds=RectF(initial)
 @Volatile private var frames=0L
 @Volatile private var scan:TableScanDiagnostics?=null
 fun setBounds(r:RectF){bounds.set(r);postInvalidateOnAnimation()}
 fun updateFrame(n:Long,s:TableScanDiagnostics?){frames=n;scan=s;postInvalidateOnAnimation()}
 override fun onDraw(c:Canvas){super.onDraw(c)
  c.drawRect(bounds.left*width,bounds.top*height,bounds.right*width,bounds.bottom*height,outline)
  scan?.detection?.let{d->c.drawRect(d.left*width,d.top*height,d.right*width,d.bottom*height,autoOutline)}
  c.drawRoundRect(RectF(10f*d,18f*d,310f*d,104f*d),8f*d,8f*d,panel)
  c.drawText("PoolAimGuide • TABLE FRAME",18f*d,39f*d,text);c.drawText("Frames: $frames",18f*d,59f*d,text)
  val s=scan;val line=if(s==null)"Waiting for scan…" else String.format(Locale.US,"%s • edge %.1f%%",s.reason,s.edgePercent)
  c.drawText(line,18f*d,80f*d,text)
 }
}
