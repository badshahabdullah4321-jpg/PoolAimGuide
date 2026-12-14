package com.poolguide.app.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Toast

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlayView: CaptureOverlayView? = null
    private var windowManager: WindowManager? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var frameCount = 0L
    private var lastDetectionAt = 0L
    private var latestScan: TableScanDiagnostics? = null
    @Volatile private var stopping = false
    private var projectionCallback: MediaProjection.Callback? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensityDpi = 0
    private var overlayParams: LayoutParams? = null
    private val handleViews = mutableListOf<FrameHandleView>()
    private var calibrationBounds = RectF(.10f, .20f, .90f, .80f)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CALIBRATE) { beginManualCalibration(); return START_NOT_STICKY }
        if (intent?.action == ACTION_RESET_CALIBRATION) { resetCalibration(); return START_NOT_STICKY }
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) return START_NOT_STICKY

        try {
            startForegroundCompat()
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val resultData = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
            } ?: throw IllegalStateException("Missing screen-capture approval data")

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("Android did not create a screen-capture session")
            startCapturePipeline()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start capture pipeline", error)
            Toast.makeText(this, "PoolAimGuide could not start screen capture: ${error.message}", Toast.LENGTH_LONG).show()
            stopCapture()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "PoolAimGuide capture", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("PoolAimGuide is active")
                .setContentText("Screen capture and transparent overlay are running")
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("PoolAimGuide is active")
                .setContentText("Screen capture and transparent overlay are running")
                .setOngoing(true)
                .build()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapturePipeline() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        captureWidth = width
        captureHeight = height
        captureDensityDpi = metrics.densityDpi

        captureThread = HandlerThread("PoolAimGuide-Capture").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)
        imageReader = createImageReader(width, height)

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by Android")
                stopCapture()
            }
        }
        projectionCallback = callback
        projection?.registerCallback(callback, captureHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "PoolAimGuide-ScreenCapture",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            captureHandler
        ) ?: throw IllegalStateException("Virtual display could not be created")

        showOverlay()
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == android.view.Display.DEFAULT_DISPLAY) resizeCaptureForCurrentOrientation()
            }
        }
        displayListener = listener
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(listener, captureHandler)
        Log.i(TAG, "Capture started at ${width}x${height}; orientation changes will resize capture")
    }

    private fun createImageReader(width: Int, height: Int): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { reader ->
            reader.setOnImageAvailableListener({ source ->
                var image: Image? = null
                try {
                    image = source.acquireLatestImage()
                    if (image != null) {
                        frameCount += 1
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastDetectionAt >= 250L) {
                            lastDetectionAt = now
                            latestScan = null // Screen-dimension measurement phase; table detection starts after dimensions are verified.
                        }
                        overlayView?.updateFrame(frameCount, latestScan)
                        if (frameCount == 1L || frameCount % 120L == 0L) {
                            Log.d(TAG, "Captured frame=$frameCount size=${image.width}x${image.height} scan=${latestScan?.reason} edge=${latestScan?.edgePercent}")
                        }
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Frame acquisition failed", error)
                } finally {
                    image?.close()
                }
            }, captureHandler)
        }
    }

    /** MediaProjection keeps its original buffer size unless resized after rotation. */
    private fun resizeCaptureForCurrentOrientation() {
        if (stopping || virtualDisplay == null || captureHandler == null) return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val newWidth = metrics.widthPixels
        val newHeight = metrics.heightPixels
        if (newWidth == captureWidth && newHeight == captureHeight) return

        try {
            val replacement = createImageReader(newWidth, newHeight)
            val previous = imageReader
            virtualDisplay?.resize(newWidth, newHeight, metrics.densityDpi)
            virtualDisplay?.setSurface(replacement.surface)
            imageReader = replacement
            captureWidth = newWidth
            captureHeight = newHeight
            captureDensityDpi = metrics.densityDpi
            latestScan = null
            android.os.Handler(android.os.Looper.getMainLooper()).post { recreateOverlay() }
            previous?.setOnImageAvailableListener(null, null)
            previous?.close()
            Log.i(TAG, "Resized screen capture for orientation: ${newWidth}x${newHeight}")
        } catch (error: Exception) {
            Log.e(TAG, "Could not resize capture after orientation change", error)
        }
    }

    /** Downsample RGBA capture before CPU-based colour-independent edge geometry scan. */
    private fun detectTable(image: Image): TableScanDiagnostics {
        val plane = image.planes.firstOrNull() ?: return TableScanDiagnostics(null,0,0,0f,0,0,0,"NO PLANE")
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val sourceWidth = image.width
        val sourceHeight = image.height
        val scale = maxOf(1, maxOf(sourceWidth, sourceHeight) / 360)
        val sampleWidth = (sourceWidth + scale - 1) / scale
        val sampleHeight = (sourceHeight + scale - 1) / scale
        val pixels = IntArray(sampleWidth * sampleHeight)
        for (y in 0 until sampleHeight) {
            val sourceY = minOf(sourceHeight - 1, y * scale)
            for (x in 0 until sampleWidth) {
                val sourceX = minOf(sourceWidth - 1, x * scale)
                val offset = sourceY * rowStride + sourceX * pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                pixels[y * sampleWidth + x] = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        val left = 0
        val top = 0
        val roiWidth = sampleWidth
        val roiHeight = sampleHeight
        val roiPixels = pixels
        val scan = TableGeometryDetector.diagnose(roiWidth, roiHeight, roiPixels)
        val mapped = scan.detection?.let { d ->
            TableDetection(
                (left + d.left * roiWidth) / sampleWidth,
                (top + d.top * roiHeight) / sampleHeight,
                (left + d.right * roiWidth) / sampleWidth,
                (top + d.bottom * roiHeight) / sampleHeight,
                d.confidence
            )
        }
        return scan.copy(
            detection = mapped,
            reason = scan.reason
        )
    }

    private fun showOverlay() {
        // The current in-memory frame survives an orientation-triggered overlay recreation.
        // A fresh service instance always starts from the default RectF above.
        windowManager=getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type=if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O) LayoutParams.TYPE_APPLICATION_OVERLAY else {
            @Suppress("DEPRECATION") LayoutParams.TYPE_PHONE
        }
        // Request the complete physical capture dimensions, including system-bar areas.
        // NO_LIMITS prevents Android from silently shrinking the overlay to the app-content
        // area; the view also reports its real on-screen origin for coordinate verification.
        val flags = LayoutParams.FLAG_NOT_FOCUSABLE or
            LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val p=LayoutParams(captureWidth,captureHeight,type,flags,PixelFormat.TRANSLUCENT).apply {
            gravity=Gravity.TOP or Gravity.START
            x=0
            y=0
        }
        // Android 12+ permits pass-through touches through an untrusted
        // NOT_TOUCHABLE application overlay only when its opacity is <= 0.8.
        // Keep this full-screen visual layer below that threshold; the five
        // small handle windows above it remain touchable.
        p.alpha = 0.79f
        overlayParams=p
        overlayView=CaptureOverlayView(this,calibrationBounds,captureWidth,captureHeight,captureDensityDpi,resources.configuration.orientation)
        windowManager?.addView(overlayView,p)
        // Phase 1 only: measure the complete screen before any manual table frame is enabled.
    }

    private fun recreateOverlay() {
        val old=overlayView
        if(old!=null) {
            try { windowManager?.removeView(old) } catch (_:Exception) { }
        }
        overlayView=null
        showOverlay()
        positionCalibrationHandles()
    }

    private fun addCalibrationHandles(){
        removeCalibrationHandles()
        val wm=windowManager?:return
        val type=if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O) LayoutParams.TYPE_APPLICATION_OVERLAY else {
            @Suppress("DEPRECATION") LayoutParams.TYPE_PHONE
        }
        // Narrow touch windows are retained so the rest of the game remains pass-through.
        // Unlike the previous implementation, all drag math is now handled by one
        // authoritative geometry model and anchored to ACTION_DOWN (no accumulated drift).
        repeat(5){ i ->
            val v=FrameHandleView(i)
            val horizontal = i == 0 || i == 2
            val size = (if (i == 4) 76f else if (horizontal) 116f else 36f) * resources.displayMetrics.density
            val cross = (if (i == 4) 76f else if (horizontal) 36f else 116f) * resources.displayMetrics.density
            // NO_LIMITS is deliberately removed: it can place tiny touch windows
            // outside the display frame when the device applies landscape insets.
            val flags=LayoutParams.FLAG_NOT_FOCUSABLE or
                LayoutParams.FLAG_NOT_TOUCH_MODAL or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN
            val p=LayoutParams(size.toInt(),cross.toInt(),type,flags,PixelFormat.TRANSLUCENT).apply{
                gravity=Gravity.TOP or Gravity.START
                alpha=1f
            }
            handleViews.add(v)
            wm.addView(v,p)
        }
        overlayView?.post { positionCalibrationHandles() }
        Log.i(CALIBRATION_TAG,"CALIBRATION_CONTROLS_ADDED count=${handleViews.size} capture=${captureWidth}x${captureHeight}")
    }
    private fun removeCalibrationHandles(){val wm=windowManager;handleViews.toList().forEach{try{wm?.removeView(it)}catch(_:Exception){}};handleViews.clear()}
    /**
     * Keep all five touch targets aligned with the single visual frame geometry.
     * The active drag window stays still until its gesture ends so Android does not
     * cancel the pointer stream; the other four targets follow the live frame.
     * Actual screen coordinates are measured and small inset-origin offsets corrected.
     */
    private fun positionCalibrationHandles(exceptIndex: Int = -1) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val origin = IntArray(2)
        view.getLocationOnScreen(origin)
        val width = view.width.takeIf { it > 0 } ?: captureWidth
        val height = view.height.takeIf { it > 0 } ?: captureHeight
        val left = origin[0] + (calibrationBounds.left * width).toInt()
        val top = origin[1] + (calibrationBounds.top * height).toInt()
        val right = origin[0] + (calibrationBounds.right * width).toInt()
        val bottom = origin[1] + (calibrationBounds.bottom * height).toInt()
        val centerX = intArrayOf((left + right) / 2, right, (left + right) / 2, left, (left + right) / 2)
        val centerY = intArrayOf(top, (top + bottom) / 2, bottom, (top + bottom) / 2, (top + bottom) / 2)

        handleViews.forEachIndexed { index, handle ->
            if (index == exceptIndex) return@forEachIndexed
            val params = handle.layoutParams as? LayoutParams ?: return@forEachIndexed
            val expectedX = centerX[index] - params.width / 2
            val expectedY = centerY[index] - params.height / 2
            params.x = expectedX
            params.y = expectedY
            try {
                wm.updateViewLayout(handle, params)
                handle.post {
                    val actual = IntArray(2)
                    handle.getLocationOnScreen(actual)
                    val correctionX = expectedX - actual[0]
                    val correctionY = expectedY - actual[1]
                    if ((correctionX != 0 || correctionY != 0) &&
                        kotlin.math.abs(correctionX) <= 96 && kotlin.math.abs(correctionY) <= 96
                    ) {
                        val corrected = handle.layoutParams as? LayoutParams
                        if (corrected != null) {
                            corrected.x += correctionX
                            corrected.y += correctionY
                            try {
                                wm.updateViewLayout(handle, corrected)
                            } catch (error: Exception) {
                                Log.w(CALIBRATION_TAG, "HANDLE_OFFSET_CORRECTION_FAILED control=${controlName(index)}", error)
                            }
                        }
                    }
                    Log.d(CALIBRATION_TAG, "HANDLE_POSITION control=${controlName(index)} expected=$expectedX,$expectedY actual=${actual[0]},${actual[1]} correction=$correctionX,$correctionY size=${handle.width}x${handle.height} overlayOrigin=${origin[0]},${origin[1]}")
                }
            } catch (error: Exception) {
                Log.w(CALIBRATION_TAG, "HANDLE_LAYOUT_FAILED control=${controlName(index)}", error)
            }
        }
    }
    private fun controlName(index:Int)=when(index){
        0->"TOP";1->"RIGHT";2->"BOTTOM";3->"LEFT";else->"MOVE"
    }

    private fun updateCorner(i:Int,start:RectF,dxPx:Float,dyPx:Float){
        val v=overlayView?:return
        val w=(v.width.takeIf{it>0}?:captureWidth).toFloat().coerceAtLeast(1f)
        val h=(v.height.takeIf{it>0}?:captureHeight).toFloat().coerceAtLeast(1f)
        val control=when(i){
            0->CalibrationControl.TOP
            1->CalibrationControl.RIGHT
            2->CalibrationControl.BOTTOM
            3->CalibrationControl.LEFT
            else->CalibrationControl.MOVE
        }
        val startFrame=CalibrationFrame(start.left,start.top,start.right,start.bottom)
        val next=CalibrationGeometry.applyDrag(startFrame,control,dxPx/w,dyPx/h)
        calibrationBounds.set(next.left,next.top,next.right,next.bottom)
        v.setBounds(calibrationBounds)
        val px=CalibrationGeometry.normalizedToPixels(next,v.width,v.height)
        Log.d(CALIBRATION_TAG,"FRAME_UPDATE control=$control deltaPx=$dxPx,$dyPx bounds=${px[0]},${px[1]},${px[2]},${px[3]} size=${px[4]}x${px[5]} overlay=${v.width}x${v.height}")
    }
    private inner class FrameHandleView(private val edge:Int):View(this@CaptureService){
        private val fill=Paint(3).apply{color=0xFF20E070.toInt();style=Paint.Style.FILL}
        private val outline=Paint(3).apply{color=0xFF07130B.toInt();style=Paint.Style.STROKE;strokeWidth=2f*resources.displayMetrics.density}
        private val label=Paint(3).apply{color=0xFF07130B.toInt();textSize=11f*resources.displayMetrics.density;textAlign=Paint.Align.CENTER;typeface=android.graphics.Typeface.DEFAULT_BOLD}
        private var downRawX=0f
        private var downRawY=0f
        private var downBounds=RectF()
        init { isClickable=true; isFocusable=false; setWillNotDraw(false) }
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas)
            val rect=android.graphics.RectF(2f,2f,width-2f,height-2f)
            canvas.drawRoundRect(rect,10f,10f,fill)
            canvas.drawRoundRect(rect,10f,10f,outline)
            val name=when(edge){0->"TOP";1->"RIGHT";2->"BOTTOM";3->"LEFT";else->"MOVE"}
            canvas.drawText(name,width/2f,height/2f+label.textSize*.35f,label)
        }
        override fun onTouchEvent(e:MotionEvent):Boolean{
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{
                    downRawX=e.rawX
                    downRawY=e.rawY
                    downBounds.set(calibrationBounds)
                    val origin=IntArray(2)
                    getLocationOnScreen(origin)
                    Log.i(CALIBRATION_TAG,"TOUCH_DOWN control=${controlName(edge)} raw=${e.rawX},${e.rawY} local=${e.x},${e.y} handleOrigin=${origin[0]},${origin[1]} handleSize=${width}x${height} frame=${calibrationBounds}")
                    overlayView?.setTouchStatus("TOUCH DOWN: ${controlName(edge)} raw=${e.rawX.toInt()},${e.rawY.toInt()}")
                    return true
                }
                MotionEvent.ACTION_MOVE->{
                    val dx=e.rawX-downRawX
                    val dy=e.rawY-downRawY
                    updateCorner(edge,downBounds,dx,dy)
                    // Keep the remaining grab targets attached to the live frame. The active
                    // target stays stationary until ACTION_UP so Android keeps this gesture.
                    positionCalibrationHandles(exceptIndex = edge)
                    overlayView?.setTouchStatus("TOUCH MOVE: ${controlName(edge)} raw=${e.rawX.toInt()},${e.rawY.toInt()} delta=${dx.toInt()},${dy.toInt()}")
                    return true
                }
                MotionEvent.ACTION_UP->{
                    Log.i(CALIBRATION_TAG,"TOUCH_UP control=${controlName(edge)} raw=${e.rawX},${e.rawY} finalFrame=${calibrationBounds}")
                    overlayView?.setTouchStatus("TOUCH UP: ${controlName(edge)} — coordinates updated")
                    positionCalibrationHandles()
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL->{
                    Log.w(CALIBRATION_TAG,"TOUCH_CANCEL control=${controlName(edge)} raw=${e.rawX},${e.rawY}")
                    positionCalibrationHandles()
                    overlayView?.setTouchStatus("TOUCH CANCEL: ${controlName(edge)}")
                    return true
                }
            }
            return true
        }
    }
    private fun beginManualCalibration(){
        if(overlayView==null){
            Toast.makeText(this,"Start screen capture first, then show the frame.",Toast.LENGTH_LONG).show()
            Log.w(TAG,"Calibration requested before capture overlay exists")
            return
        }
        addCalibrationHandles()
        Toast.makeText(this,"Drag a GREEN edge to resize; drag the centre MOVE target to move the frame.",Toast.LENGTH_LONG).show()
    }
    private fun resetCalibration(){
        calibrationBounds.set(.10f,.20f,.90f,.80f)
        overlayView?.setBounds(calibrationBounds)
        if(handleViews.isEmpty()) addCalibrationHandles() else positionCalibrationHandles()
    }

    private fun stopCapture() {
        if (stopping) return
        stopping = true
        try {
            removeCalibrationHandles()
            overlayView?.let { view ->
                try { windowManager?.removeView(view) } catch (_: Exception) { }
            }
            overlayView = null
            latestScan = null
            virtualDisplay?.release()
            virtualDisplay = null
            displayListener?.let { listener ->
                try {
                    (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(listener)
                } catch (_: Exception) { }
            }
            displayListener = null
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
            imageReader = null
            projectionCallback?.let { callback ->
                try { projection?.unregisterCallback(callback) } catch (_: Exception) { }
            }
            projectionCallback = null
            projection?.stop()
            projection = null
            captureThread?.quitSafely()
            captureThread = null
            captureHandler = null
            stopForeground(STOP_FOREGROUND_REMOVE)
        } finally {
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (!stopping) stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.poolguide.app.action.START_CAPTURE"
        const val ACTION_STOP = "com.poolguide.app.action.STOP_CAPTURE"
        const val ACTION_CALIBRATE = "com.poolguide.app.action.CALIBRATE"
        const val ACTION_RESET_CALIBRATION = "com.poolguide.app.action.RESET_CALIBRATION"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        private const val CHANNEL_ID = "poolguide_capture"
        private const val NOTIFICATION_ID = 202
        private const val TAG = "PoolAimGuideCapture"
        private const val CALIBRATION_TAG = "PoolGuideCalibration"
    }
}
