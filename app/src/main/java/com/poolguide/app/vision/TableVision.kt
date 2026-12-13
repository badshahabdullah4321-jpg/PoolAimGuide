package com.poolguide.app.vision
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max

/** Conservative detector: no guides unless table, cue and object balls are credible. */
object TableVision {
    private data class BallCandidate(val point: ShotPoint, val radius: Double, val whiteScore: Double)

    fun analyze(bitmap: Bitmap): GuideResult {
        val rgba=Mat(); val rgb=Mat(); val hsv=Mat(); val green=Mat(); val hierarchy=Mat()
        val gray=Mat(); val circles=Mat(); val contours=ArrayList<MatOfPoint>()
        try {
            Utils.bitmapToMat(bitmap,rgba)
            Imgproc.cvtColor(rgba,rgb,Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(rgb,hsv,Imgproc.COLOR_RGB2HSV)
            Core.inRange(hsv,Scalar(28.0,38.0,28.0),Scalar(100.0,255.0,255.0),green)
            val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE,Size(7.0,7.0))
            Imgproc.morphologyEx(green,green,Imgproc.MORPH_CLOSE,kernel)
            Imgproc.morphologyEx(green,green,Imgproc.MORPH_OPEN,kernel)
            kernel.release()
            Imgproc.findContours(green,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE)
            val contour=contours.filter { Imgproc.contourArea(it)>=bitmap.width*bitmap.height*0.045 }
                .maxByOrNull { Imgproc.contourArea(it) }
                ?: return GuideResult(message="Waiting for the pool table")
            val rect=Imgproc.boundingRect(contour)
            val area=Imgproc.contourArea(contour)
            val aspect=rect.width.toDouble()/rect.height.coerceAtLeast(1)
            val fill=area/(rect.width.toDouble()*rect.height.coerceAtLeast(1))
            if(rect.width<bitmap.width*0.32 || rect.height<bitmap.height*0.12 ||
                aspect !in 1.45..2.45 || fill<0.48)
                return GuideResult(message="Waiting for a full, correctly oriented table")
            val bounds=RectF(rect.x.toFloat(),rect.y.toFloat(),(rect.x+rect.width).toFloat(),(rect.y+rect.height).toFloat())
            Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray,gray,Size(7.0,7.0),1.6)
            val expectedRadius=max(5.0,minOf(rect.width,rect.height)*0.017)
            Imgproc.HoughCircles(gray,circles,Imgproc.HOUGH_GRADIENT,1.25,
                max(12.0,rect.width/42.0),105.0,25.0,
                max(4,(expectedRadius*0.68).toInt()),max(16,(expectedRadius*1.42).toInt()))
            val candidates=ArrayList<BallCandidate>()
            for(i in 0 until circles.cols()){
                val c=circles.get(0,i)?:continue
                val x=c[0]; val y=c[1]; val radius=if(c.size>2)c[2] else expectedRadius
                val margin=radius*0.45
                if(x<bounds.left+margin || x>bounds.right-margin || y<bounds.top+margin || y>bounds.bottom-margin) continue
                candidates.add(BallCandidate(ShotPoint(x,y),radius,whitePatchScore(hsv,x,y,radius)))
            }
            if(candidates.size<2) return GuideResult(table=bounds,detectedBalls=candidates.size,message="Table located; waiting for live balls")
            val ranked=candidates.sortedByDescending { it.whiteScore }
            val cueCandidate=ranked.firstOrNull()
            val runnerUp=ranked.getOrNull(1)?.whiteScore?:0.0
            if(cueCandidate==null || cueCandidate.whiteScore<0.58 || cueCandidate.whiteScore-runnerUp<0.055)
                return GuideResult(table=bounds,detectedBalls=candidates.size,message="Table located; cue ball is not certain")
            val cue=cueCandidate.point
            val radius=candidates.map { it.radius }.sorted().let { it[it.size/2] }
            val allBalls=candidates.map { it.point }
            val objects=candidates.filter { it!==cueCandidate }.map { it.point }
                .filter { hypot(it.x-cue.x,it.y-cue.y)>radius*1.8 }
            if(objects.isEmpty()) return GuideResult(table=bounds,detectedBalls=candidates.size,message="Waiting for object-ball confirmation")
            val palette=intArrayOf(Color.CYAN,Color.YELLOW,Color.MAGENTA,Color.GREEN,Color.RED,Color.BLUE)
            val lines=ShotPlanner.plan(cue,objects,allBalls,bounds.left.toDouble(),bounds.top.toDouble(),
                bounds.right.toDouble(),bounds.bottom.toDouble(),radius,palette)
                .filter { it.x1.isFinite()&&it.y1.isFinite()&&it.x2.isFinite()&&it.y2.isFinite() }
            if(lines.isEmpty()) return GuideResult(table=bounds,detectedBalls=candidates.size,message="Game detected; no clear shot candidate")
            return GuideResult(lines,bounds,candidates.size,"Live table detected • ${candidates.size} ball candidates",true)
        } catch(_:Exception){ return GuideResult(message="Detection uncertain; guides paused") }
        finally {
            rgba.release();rgb.release();hsv.release();green.release();hierarchy.release();gray.release();circles.release()
            contours.forEach { it.release() }
        }
    }

    private fun whitePatchScore(hsv:Mat,cx:Double,cy:Double,radius:Double):Double {
        val sampleRadius=max(2,(radius*0.36).toInt()); val centerX=cx.toInt(); val centerY=cy.toInt()
        var sampled=0; var white=0
        for(dy in -sampleRadius..sampleRadius) for(dx in -sampleRadius..sampleRadius){
            if(dx*dx+dy*dy>sampleRadius*sampleRadius) continue
            val x=centerX+dx; val y=centerY+dy
            if(x !in 0 until hsv.cols() || y !in 0 until hsv.rows()) continue
            val pixel=hsv.get(y,x)?:continue
            sampled++
            if(pixel[1]<=58.0 && pixel[2]>=165.0) white++
        }
        return if(sampled==0) 0.0 else white.toDouble()/sampled
    }
}
