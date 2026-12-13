package com.poolguide.app.capture
import android.app.*
import android.content.pm.ServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.WindowManager
import com.poolguide.app.overlay.AimOverlayView
import com.poolguide.app.vision.TableVision
import org.opencv.android.OpenCVLoader
import java.util.concurrent.atomic.AtomicBoolean
class CaptureService : Service() {
 companion object { const val EXTRA_RESULT_CODE="result_code"; const val EXTRA_RESULT_DATA="result_data"; private const val CHANNEL="poolaim_capture"; private const val NOTIFICATION_ID=71 }
 private var projection:MediaProjection?=null
 private var reader:ImageReader?=null
 private var virtualDisplay:VirtualDisplay?=null
 private var overlay:AimOverlayView?=null
 private var windowManager:WindowManager?=null
 private val processing=AtomicBoolean(false)
 private val thread=HandlerThread("PoolAimVision")
 private lateinit var handler:Handler
 private var lastFrameAt=0L
 override fun onCreate(){ super.onCreate(); thread.start(); handler=Handler(thread.looper); createNotificationChannel() }
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
  if (Build.VERSION.SDK_INT >= 29) {
   startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
  } else {
   startForeground(NOTIFICATION_ID, notification())
  }
  val code=intent?.getIntExtra(EXTRA_RESULT_CODE,Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
  @Suppress("DEPRECATION")
  val data=intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
  if(code!=Activity.RESULT_OK || data==null){ stopSelf(); return START_NOT_STICKY }
  try {
   if(!OpenCVLoader.initLocal()){ stopSelf(); return START_NOT_STICKY }
   val manager=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
   projection=manager.getMediaProjection(code,data)
   projection?.registerCallback(object:MediaProjection.Callback(){ override fun onStop(){ stopSelf() } },handler)
   startCapture()
  } catch(_:Exception){ stopSelf() }
  return START_NOT_STICKY
 }
 private fun startCapture(){
  val wm=getSystemService(WINDOW_SERVICE) as WindowManager; windowManager=wm
  val metrics=DisplayMetrics()
  @Suppress("DEPRECATION")
  wm.defaultDisplay.getRealMetrics(metrics)
  val w=metrics.widthPixels; val h=metrics.heightPixels
  reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2)
  reader?.setOnImageAvailableListener({ src->
   val image=try{src.acquireLatestImage()}catch(_:Exception){null} ?: return@setOnImageAvailableListener
   if(!processing.compareAndSet(false,true)){image.close();return@setOnImageAvailableListener}
   val now=SystemClock.elapsedRealtime()
   if(now-lastFrameAt<100L){image.close();processing.set(false);return@setOnImageAvailableListener}
   lastFrameAt=now
   try {
    val bitmap=imageToBitmap(image)
    val scale = if (bitmap.width > 960) 960f / bitmap.width else 1f
    val working = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, 960, (bitmap.height * scale).toInt().coerceAtLeast(1), true) else bitmap
    val detected = TableVision.analyze(working)
    val guides = if (scale < 1f) scaleResult(detected, 1f / scale) else detected
    overlay?.post { overlay?.setGuides(guides,w,h) }
    if (working !== bitmap) working.recycle()
    bitmap.recycle()
   } catch(_:Exception){} finally { image.close(); processing.set(false) }
  },handler)
  virtualDisplay=projection?.createVirtualDisplay("PoolAimGuide",w,h,metrics.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader?.surface,null,handler)
  overlay=AimOverlayView(this)
  val params=WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
   WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT)
  wm.addView(overlay,params)
 }

 private fun scaleResult(result:com.poolguide.app.vision.GuideResult,factor:Float):com.poolguide.app.vision.GuideResult {
  val table=result.table?.let { android.graphics.RectF(it.left*factor,it.top*factor,it.right*factor,it.bottom*factor) }
  val lines=result.lines.map { it.copy(x1=it.x1*factor,y1=it.y1*factor,x2=it.x2*factor,y2=it.y2*factor) }
  return result.copy(lines=lines,table=table)
 }
 private fun imageToBitmap(image:Image):Bitmap {
  val p=image.planes[0]; val stride=p.rowStride; val pixel=p.pixelStride; val padded=image.width+(stride-pixel*image.width)/pixel
  val full=Bitmap.createBitmap(padded,image.height,Bitmap.Config.ARGB_8888); full.copyPixelsFromBuffer(p.buffer)
  val crop=Bitmap.createBitmap(full,0,0,image.width,image.height); full.recycle(); return crop
 }
 private fun createNotificationChannel(){ if(Build.VERSION.SDK_INT>=26){ val c=NotificationChannel(CHANNEL,"PoolAimGuide capture",NotificationManager.IMPORTANCE_LOW); getSystemService(NotificationManager::class.java).createNotificationChannel(c) } }
 private fun notification():Notification {
  val b=if(Build.VERSION.SDK_INT>=26) Notification.Builder(this,CHANNEL) else Notification.Builder(this)
  return b.setContentTitle("PoolAimGuide is active").setContentText("Screen analysis and aim overlay running").setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build()
 }
 override fun onDestroy(){
  try{virtualDisplay?.release()}catch(_:Exception){}; try{reader?.close()}catch(_:Exception){}; try{projection?.stop()}catch(_:Exception){}
  try{overlay?.let{windowManager?.removeView(it)}}catch(_:Exception){}
  thread.quitSafely(); super.onDestroy()
 }
 override fun onBind(intent:Intent?)=null
}
