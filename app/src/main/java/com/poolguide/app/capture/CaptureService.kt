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
import android.view.Gravity
import android.view.WindowManager
import com.poolguide.app.overlay.AimOverlayView
import com.poolguide.app.vision.GuideResult
import com.poolguide.app.vision.TableVision
import org.opencv.android.OpenCVLoader
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class CaptureService:Service(){
    companion object{
        const val EXTRA_RESULT_CODE="result_code";const val EXTRA_RESULT_DATA="result_data"
        private const val CHANNEL="poolaim_capture";private const val NOTIFICATION_ID=71
        private const val REQUIRED_STABLE_FRAMES=5
    }
    private var projection:MediaProjection?=null
    private var reader:ImageReader?=null
    private var virtualDisplay:VirtualDisplay?=null
    private var overlay:AimOverlayView?=null
    private var windowManager:WindowManager?=null
    private val processing=AtomicBoolean(false)
    private val thread=HandlerThread("PoolAimVision")
    private lateinit var handler:Handler
    private var lastFrameAt=0L
    private var lastStableTable:android.graphics.RectF?=null
    private var stableFrameCount=0
    private var framesWithoutTable=0
    private var framesWithoutUsableBalls=0
    private var framesInRackLayout=0
    private var gameSessionStarted=false
    private var previousGuides:GuideResult?=null

    override fun onCreate(){super.onCreate();thread.start();handler=Handler(thread.looper);createNotificationChannel()}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(Build.VERSION.SDK_INT>=29) startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIFICATION_ID,notification())
        val code=intent?.getIntExtra(EXTRA_RESULT_CODE,Activity.RESULT_CANCELED)?:Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data=intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        if(code!=Activity.RESULT_OK||data==null){stopSelf();return START_NOT_STICKY}
        try{
            if(!OpenCVLoader.initLocal()){stopSelf();return START_NOT_STICKY}
            val manager=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection=manager.getMediaProjection(code,data)
            projection?.registerCallback(object:MediaProjection.Callback(){override fun onStop(){stopSelf()}},handler)
            startCapture()
        }catch(_:Exception){stopSelf()}
        return START_NOT_STICKY
    }

    private fun startCapture(){
        val wm=getSystemService(WINDOW_SERVICE) as WindowManager;windowManager=wm
        val metrics=DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val screenWidth=metrics.widthPixels;val screenHeight=metrics.heightPixels
        reader=ImageReader.newInstance(screenWidth,screenHeight,PixelFormat.RGBA_8888,2)
        reader?.setOnImageAvailableListener({source->
            val image=try{source.acquireLatestImage()}catch(_:Exception){null}?:return@setOnImageAvailableListener
            if(!processing.compareAndSet(false,true)){image.close();return@setOnImageAvailableListener}
            val now=SystemClock.elapsedRealtime()
            if(now-lastFrameAt<100L){image.close();processing.set(false);return@setOnImageAvailableListener}
            lastFrameAt=now
            var bitmap:Bitmap?=null;var working:Bitmap?=null
            try{
                bitmap=imageToBitmap(image)
                val frameWidth=image.width;val frameHeight=image.height
                val scale=if(frameWidth>960)960f/frameWidth else 1f
                working=if(scale<1f)Bitmap.createScaledBitmap(bitmap,960,(frameHeight*scale).toInt().coerceAtLeast(1),true) else bitmap
                val detected=TableVision.analyze(working, gameSessionStarted)
                val scaled=if(scale<1f)scaleResult(detected,1f/scale) else detected
                val ready=updateStability(scaled,frameWidth,frameHeight)
                val smoothed=if(ready) smoothGuides(scaled) else scaled
                val visible=if(ready) smoothed else GuideResult(
                    detectedBalls=scaled.detectedBalls,
                    message=if(scaled.guidesReady)"Locking table position…" else scaled.message,
                    guidesReady=false
                )
                overlay?.post{overlay?.setGuides(visible,frameWidth,frameHeight)}
            }catch(_:Exception){
                resetStability()
                overlay?.post{overlay?.setGuides(GuideResult(message="Detection paused"),image.width,image.height)}
            }finally{
                if(working!=null&&working!==bitmap) working?.recycle()
                bitmap?.recycle();image.close();processing.set(false)
            }
        },handler)
        virtualDisplay=projection?.createVirtualDisplay("PoolAimGuide",screenWidth,screenHeight,metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader?.surface,null,handler)
        overlay=AimOverlayView(this)
        val params=WindowManager.LayoutParams(screenWidth,screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply{
            gravity=Gravity.TOP or Gravity.START;x=0;y=0
        }
        wm.addView(overlay,params)
    }

    private fun updateStability(result:GuideResult,w:Int,h:Int):Boolean{
        val current=result.table
        if(current==null){
            framesWithoutTable++
            framesWithoutUsableBalls=0
            framesInRackLayout=0
            // A sustained return to menus/loading screens ends the prior match
            // session, so the next rack must pass the post-break gate again.
            if(framesWithoutTable>=20) {
                gameSessionStarted=false
                resetStability()
            }
            return false
        }
        framesWithoutTable=0
        if(result.message.contains("waiting for game to start", ignoreCase=true)){
            framesInRackLayout++
            // Require several consecutive rack-layout frames before resetting the
            // active session, avoiding a one-frame false reset from detector noise.
            if(framesInRackLayout>=5){
                gameSessionStarted=false
                framesInRackLayout=0
                resetStability()
            }
            return false
        } else {
            framesInRackLayout=0
        }
        if(result.detectedBalls<2){
            framesWithoutUsableBalls++
            if(framesWithoutUsableBalls>=30) {
                gameSessionStarted=false
                resetStability()
            }
        } else {
            framesWithoutUsableBalls=0
        }
        if(!result.guidesReady||result.lines.isEmpty()){resetStability();return false}
        // Before the first guide, wait for a visible rack rather than treating a
        // pre-game/loading table as an active match. Once started, allow late-game
        // frames with fewer remaining balls.
        if(!gameSessionStarted && result.detectedBalls<6){resetStability();return false}
        val previous=lastStableTable
        if(previous==null||!similarTable(previous,current,w,h)){
            lastStableTable=android.graphics.RectF(current);stableFrameCount=1;return false
        }
        stableFrameCount++
        lastStableTable=android.graphics.RectF(
            previous.left*0.75f+current.left*0.25f,previous.top*0.75f+current.top*0.25f,
            previous.right*0.75f+current.right*0.25f,previous.bottom*0.75f+current.bottom*0.25f)
        val stable=stableFrameCount>=REQUIRED_STABLE_FRAMES
        if(stable) gameSessionStarted=true
        return stable
    }
    private fun similarTable(a:android.graphics.RectF,b:android.graphics.RectF,w:Int,h:Int):Boolean{
        val tx=w*0.018f;val ty=h*0.018f
        return abs(a.left-b.left)<=tx&&abs(a.right-b.right)<=tx&&abs(a.top-b.top)<=ty&&abs(a.bottom-b.bottom)<=ty
    }
    private fun resetStability(){lastStableTable=null;stableFrameCount=0;previousGuides=null}

    // Small frame-to-frame detector noise is damped, while large changes remain responsive.
    private fun smoothGuides(current:GuideResult):GuideResult{
        val previous=previousGuides
        if(previous==null||!previous.guidesReady||previous.lines.size!=current.lines.size){previousGuides=current;return current}
        val lines=current.lines.indices.map{i->
            val a=previous.lines[i];val b=current.lines[i];val oldWeight=0.38f;val newWeight=1f-oldWeight
            b.copy(x1=a.x1*oldWeight+b.x1*newWeight,y1=a.y1*oldWeight+b.y1*newWeight,
                x2=a.x2*oldWeight+b.x2*newWeight,y2=a.y2*oldWeight+b.y2*newWeight)
        }
        val table=if(previous.table!=null&&current.table!=null) android.graphics.RectF(
            previous.table.left*0.38f+current.table.left*0.62f,previous.table.top*0.38f+current.table.top*0.62f,
            previous.table.right*0.38f+current.table.right*0.62f,previous.table.bottom*0.38f+current.table.bottom*0.62f) else current.table
        return current.copy(lines=lines,table=table).also{previousGuides=it}
    }
    private fun scaleResult(result:GuideResult,factor:Float):GuideResult{
        val table=result.table?.let{android.graphics.RectF(it.left*factor,it.top*factor,it.right*factor,it.bottom*factor)}
        val lines=result.lines.map{it.copy(x1=it.x1*factor,y1=it.y1*factor,x2=it.x2*factor,y2=it.y2*factor)}
        return result.copy(lines=lines,table=table)
    }
    private fun imageToBitmap(image:Image):Bitmap{
        val plane=image.planes[0];val stride=plane.rowStride;val pixel=plane.pixelStride
        val padded=image.width+(stride-pixel*image.width)/pixel
        val full=Bitmap.createBitmap(padded,image.height,Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)
        val crop=Bitmap.createBitmap(full,0,0,image.width,image.height);full.recycle();return crop
    }
    private fun createNotificationChannel(){
        if(Build.VERSION.SDK_INT>=26){
            val channel=NotificationChannel(CHANNEL,"PoolAimGuide capture",NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun notification():Notification{
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL) else Notification.Builder(this)
        return builder.setContentTitle("PoolAimGuide is active").setContentText("Waiting for a stable live pool table")
            .setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build()
    }
    override fun onDestroy(){
        previousGuides=null
        try{virtualDisplay?.release()}catch(_:Exception){}
        try{reader?.close()}catch(_:Exception){}
        try{projection?.stop()}catch(_:Exception){}
        try{overlay?.let{windowManager?.removeView(it)}}catch(_:Exception){}
        thread.quitSafely();super.onDestroy()
    }
    override fun onBind(intent:Intent?)=null
}
