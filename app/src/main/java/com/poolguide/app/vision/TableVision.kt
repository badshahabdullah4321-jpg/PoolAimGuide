package com.poolguide.app.vision
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.*
object TableVision {
 fun analyze(bitmap:Bitmap):GuideResult {
  val rgba=Mat(); val hsv=Mat(); val green=Mat(); val hierarchy=Mat(); val contours=ArrayList<MatOfPoint>()
  try {
   Utils.bitmapToMat(bitmap,rgba); Imgproc.cvtColor(rgba,hsv,Imgproc.COLOR_RGBA2RGB); Imgproc.cvtColor(hsv,hsv,Imgproc.COLOR_RGB2HSV)
   Core.inRange(hsv,Scalar(28.0,35.0,25.0),Scalar(100.0,255.0,255.0),green)
   val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE,Size(9.0,9.0)); Imgproc.morphologyEx(green,green,Imgproc.MORPH_CLOSE,kernel)
   Imgproc.findContours(green,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE)
   val contour=contours.maxByOrNull{Imgproc.contourArea(it)} ?: return GuideResult()
   val rect=Imgproc.boundingRect(contour); val area=Imgproc.contourArea(contour)
   if(area<bitmap.width*bitmap.height*0.035 || rect.width<bitmap.width*0.25 || rect.height<bitmap.height*0.12) return GuideResult()
   val bounds=RectF(rect.x.toFloat(),rect.y.toFloat(),(rect.x+rect.width).toFloat(),(rect.y+rect.height).toFloat())
   val circles=Mat(); val gray=Mat(); Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY); Imgproc.GaussianBlur(gray,gray,Size(9.0,9.0),2.0)
   Imgproc.HoughCircles(gray,circles,Imgproc.HOUGH_GRADIENT,1.4,max(13.0,rect.width/38.0),100.0,23.0,5,max(18,rect.width/18))
   val balls=ArrayList<Point>(); val whites=ArrayList<Point>()
   for(i in 0 until circles.cols()){
    val c=circles.get(0,i) ?: continue; val x=c[0]; val y=c[1]
    if(x<bounds.left || x>bounds.right || y<bounds.top || y>bounds.bottom) continue
    val px=hsv.get(y.toInt().coerceIn(0,hsv.rows()-1),x.toInt().coerceIn(0,hsv.cols()-1)) ?: continue
    val point=Point(x,y); balls.add(point); if(px[1]<75 && px[2]>145) whites.add(point)
   }
   val cue=whites.minByOrNull{hypot(it.x-(bounds.left+bounds.width()*0.22),it.y-(bounds.top+bounds.height()*0.5))}
   if(cue==null || balls.size<2){circles.release();gray.release();return GuideResult(table=bounds,detectedBalls=balls.size,message="Table found; finding cue ball")}
   val objects=balls.filter{hypot(it.x-cue.x,it.y-cue.y)>rect.width*0.045}
   val pockets=listOf(Point(bounds.left.toDouble(),bounds.top.toDouble()),Point(bounds.centerX().toDouble(),bounds.top.toDouble()),Point(bounds.right.toDouble(),bounds.top.toDouble()),Point(bounds.left.toDouble(),bounds.bottom.toDouble()),Point(bounds.centerX().toDouble(),bounds.bottom.toDouble()),Point(bounds.right.toDouble(),bounds.bottom.toDouble()))
   val palette=listOf(Color.CYAN,Color.YELLOW,Color.MAGENTA,Color.GREEN,Color.RED,Color.BLUE); val lines=ArrayList<GuideLine>(); val cueRadius=max(8.0,rect.width*0.012)
   for((idx,obj) in objects.take(10).withIndex()){
    val dx=obj.x-cue.x; val dy=obj.y-cue.y; val len=hypot(dx,dy).coerceAtLeast(1.0); val ux=dx/len; val uy=dy/len; val color=palette[idx%palette.size]
    lines.add(GuideLine(cue.x.toFloat(),cue.y.toFloat(),(obj.x-ux*cueRadius*2).toFloat(),(obj.y-uy*cueRadius*2).toFloat(),color))
    val pocket=pockets.minByOrNull{hypot(it.x-obj.x,it.y-obj.y)}!!
    lines.add(GuideLine(obj.x.toFloat(),obj.y.toFloat(),pocket.x.toFloat(),pocket.y.toFloat(),color,3f))
    val mirrorY=if(abs(obj.y-bounds.top)<abs(bounds.bottom-obj.y)) 2*bounds.top-pocket.y else 2*bounds.bottom-pocket.y
    lines.add(GuideLine(obj.x.toFloat(),obj.y.toFloat(),pocket.x.toFloat(),mirrorY.toFloat(),color,1.8f))
   }
   circles.release();gray.release()
   return GuideResult(lines,bounds,balls.size,"Detected ${balls.size} circular objects")
  } catch(_:Exception){ return GuideResult(message="Vision processing; adjust table visibility") }
  finally { rgba.release();hsv.release();green.release();hierarchy.release();contours.forEach{it.release()} }
 }
}
