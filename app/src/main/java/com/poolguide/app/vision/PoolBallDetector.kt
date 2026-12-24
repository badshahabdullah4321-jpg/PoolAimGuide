package com.poolguide.app.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/** Checkpoint-native classes: 0 Black, 1 Cue, 2 Solid, 3 Striped. */
object PoolBallDetector {
 data class Detection(val cx:Double,val cy:Double,val radius:Double,val classId:Int,val confidence:Double)
 private const val N=640
 @Volatile private var env:OrtEnvironment?=null
 @Volatile private var session:OrtSession?=null
 @Volatile private var status:String="Model not initialized"
 @Volatile private var lastInferenceMs:Long=0L
 @Volatile private var lastDetectionCount:Int=0
 @Volatile private var lastError:String=""

 fun diagnostics():String {
  val state=if(session!=null) "AI READY" else "AI UNAVAILABLE"
  val detail=if(lastError.isNotBlank()) " • $lastError" else ""
  return "$state • ${lastInferenceMs}ms • $lastDetectionCount balls$detail"
 }

 @Synchronized fun initialize(context:Context):Boolean {
  if(session!=null) return true
  return try {
   val file=File(context.filesDir,"pool_yolo11s.onnx")
   if(!file.exists()) context.assets.open("pool_yolo11s.onnx").use { input -> FileOutputStream(file).use { output -> input.copyTo(output) } }
   val e=OrtEnvironment.getEnvironment()
   val opts=OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
   env=e; session=e.createSession(file.absolutePath,opts); status="AI ready"; lastError=""; true
  } catch(ex:Exception) { status="AI init failed"; lastError=(ex.message ?: ex.javaClass.simpleName).take(72); false }
 }

 fun detect(bitmap:Bitmap):List<Detection> {
  val started=android.os.SystemClock.elapsedRealtime()
  return try {
   detectInternal(bitmap).also { lastDetectionCount=it.size; lastInferenceMs=android.os.SystemClock.elapsedRealtime()-started }
  } catch(ex:Exception) {
   lastDetectionCount=0; lastInferenceMs=android.os.SystemClock.elapsedRealtime()-started
   lastError=(ex.message ?: ex.javaClass.simpleName).take(72)
   emptyList()
  }
 }

 private fun detectInternal(bitmap:Bitmap):List<Detection> {
  val s=session ?: return emptyList()
  val e=env ?: return emptyList()
  val scale=N.toDouble()/max(bitmap.width,bitmap.height)
  val rw=(bitmap.width*scale).toInt().coerceAtLeast(1)
  val rh=(bitmap.height*scale).toInt().coerceAtLeast(1)
  val px=(N-rw)/2
  val py=(N-rh)/2
  val square=Bitmap.createBitmap(N,N,Bitmap.Config.ARGB_8888)
  Canvas(square).apply {
   drawColor(Color.rgb(114,114,114))
   drawBitmap(bitmap,null,Rect(px,py,px+rw,py+rh),Paint(Paint.FILTER_BITMAP_FLAG))
  }
  val pixels=IntArray(N*N)
  square.getPixels(pixels,0,N,0,0,N,N)
  square.recycle()
  val input=FloatArray(3*N*N)
  val plane=N*N
  for(i in pixels.indices){
   val c=pixels[i]
   input[i]=Color.red(c)/255f
   input[plane+i]=Color.green(c)/255f
   input[2*plane+i]=Color.blue(c)/255f
  }
  val tensor=OnnxTensor.createTensor(e,FloatBuffer.wrap(input),longArrayOf(1,3,N.toLong(),N.toLong()))
  val detections:List<Detection>
  try {
   detections=s.run(mapOf(s.inputNames.first() to tensor)).use { result ->
    val out=result.get(s.outputNames.first()).orElse(null) as? OnnxTensor
    if(out==null) {
     emptyList()
    } else {
     val shape=out.info.shape
     val channelFirst=shape.size==3 && shape[1]==8L
     val count=if(channelFirst) shape[2].toInt() else shape.last().toInt()
     val fb=out.floatBuffer
     val values=FloatArray(8*count)
     fb.rewind()
     fb.get(values,0,min(values.size,fb.remaining()))
     fun at(channel:Int,index:Int):Double {
      val offset=if(channelFirst) channel*count+index else index*8+channel
      return values.getOrNull(offset)?.toDouble() ?: 0.0
     }
     val raw=ArrayList<Detection>()
     for(i in 0 until count){
      var cls=0
      var confidence=at(4,i)
      for(c in 1..3){
       val candidate=at(4+c,i)
       if(candidate>confidence){confidence=candidate;cls=c}
      }
      if(confidence<0.30) continue
      val x=(at(0,i)-px)/scale
      val y=(at(1,i)-py)/scale
      val radius=(at(2,i)+at(3,i))/(4.0*scale)
      if(x>=0&&x<bitmap.width&&y>=0&&y<bitmap.height&&radius>1.0){
       raw.add(Detection(x,y,radius,cls,confidence))
      }
     }
     val kept=ArrayList<Detection>()
     for(detection in raw.sortedByDescending{it.confidence}){
      if(kept.none{it.classId==detection.classId&&iou(it,detection)>0.45}){
       kept.add(detection)
      }
     }
     kept
    }
   }
  } finally {
   tensor.close()
  }
  return detections
 }
 private fun iou(a:Detection,b:Detection):Double {
  val w=max(0.0,min(a.cx+a.radius,b.cx+b.radius)-max(a.cx-a.radius,b.cx-b.radius))
  val h=max(0.0,min(a.cy+a.radius,b.cy+b.radius)-max(a.cy-a.radius,b.cy-b.radius))
  val inter=w*h; val union=4*a.radius*a.radius+4*b.radius*b.radius-inter
  return if(union<=0) 0.0 else inter/union
 }
}
