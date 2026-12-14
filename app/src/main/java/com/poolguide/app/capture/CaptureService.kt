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
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Toast
import android.widget.TextView
import android.widget.LinearLayout

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlayView: CaptureOverlayView? = null
    private var floatingToggle: TextView? = null
    private var floatingGroup: TextView? = null
    private var floatingPanel: LinearLayout? = null
    private var floatingPanelParams: LayoutParams? = null
    @Volatile private var aiEnabled = false
    @Volatile private var playerGroup: PlayerGroup = PlayerGroup.OPEN
    private var windowManager: WindowManager? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var frameCount = 0L
    private var lastDetectionAt = 0L
    private var lastBallDetectionAt = 0L
    private var ballScanIntervalMs = 100L
    private var detectionDurationTotalMs = 0L
    private var detectionDurationSamples = 0
    private var detectionPixelBuffer = IntArray(0)
    private var latestScan: TableScanDiagnostics? = null
    private var latestBalls: List<BallCandidate> = emptyList()
    private var trackedBalls: List<TrackedBall> = emptyList()
    private val ballTracker = BallTracker()
    private val ballMotionMonitor = BallMotionMonitor(requiredStableFrames = 3)
    private val shotOutcomeTracker = ShotOutcomeTracker()
    private var latestShotOutcome: ShotOutcome? = null
    private var latestAimGuide: AimGuide? = null
    private var lastPlanSignature: String? = null
    private val detectionStabilizer = TableDetectionStabilizer(requiredFrames = 6, coordinateTolerance = 0.045f)
    private val datasetSampler by lazy { DatasetFrameSampler(this) }
    @Volatile private var stopping = false
    private var projectionCallback: MediaProjection.Callback? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensityDpi = 0
    private var overlayParams: LayoutParams? = null
    private val handleViews = mutableListOf<FrameHandleView>()
    private val pocketHandleViews = mutableListOf<FrameHandleView>()
    @Volatile private var pocketLayout: PocketLayout = PocketLayout.DEFAULT

    // User-confirmed permanent landscape calibration from a 1600x720 capture.
    // These are normalized screen-relative coordinates; no phone-side persistence.
    private val calibrationBounds = RectF(
        316f / 1600f,  // LEFT = 316 px
        171f / 720f,   // TOP = 171 px
        1285f / 1600f, // RIGHT = 1285 px
        654f / 720f    // BOTTOM = 654 px
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SET_DATASET_SAMPLING) {
            val enabled = intent.getBooleanExtra(EXTRA_DATASET_ENABLED, false)
            if (overlayView == null) {
                Toast.makeText(this, "Start screen capture before collecting training frames.", Toast.LENGTH_LONG).show()
            } else {
                datasetSampler.setEnabled(enabled)
                overlayView?.updateFrame(frameCount, latestScan, datasetSampler.count, datasetSampler.isEnabled)
                Toast.makeText(this, if (datasetSampler.isEnabled) "Local table-frame sampling started." else "Local table-frame sampling stopped.", Toast.LENGTH_SHORT).show()
            }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CALIBRATE) { beginManualCalibration(); return START_NOT_STICKY }
        if (intent?.action == ACTION_RESET_CALIBRATION) { resetCalibration(); return START_NOT_STICKY }
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) return START_NOT_STICKY

        try {
            startForegroundCompat()
            playerGroup = runCatching {
                PlayerGroup.valueOf(intent.getStringExtra(EXTRA_PLAYER_GROUP) ?: PlayerGroup.OPEN.name)
            }.getOrDefault(PlayerGroup.OPEN)
            Log.i(TAG, "Player group selected: $playerGroup")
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
            loadCalibration()
            pocketLayout = PocketLayout.load(this)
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

    /**
     * Read the physical display rotation rather than this Service's resource configuration.
     * A Service can retain PORTRAIT resources while another Activity/game is visibly landscape;
     * using resources.configuration here caused MediaProjection to be created at 720x1600.
     */
    private fun currentCaptureMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val display = (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)

        val rotation = display.rotation
        val displayIsLandscape =
            rotation == android.view.Surface.ROTATION_90 ||
            rotation == android.view.Surface.ROTATION_270

        val metricsAreLandscape = metrics.widthPixels > metrics.heightPixels
        if (displayIsLandscape != metricsAreLandscape) {
            val width = metrics.widthPixels
            metrics.widthPixels = metrics.heightPixels
            metrics.heightPixels = width
        }

        Log.i(TAG, "Display metrics normalized: rotation=$rotation landscape=$displayIsLandscape size=${metrics.widthPixels}x${metrics.heightPixels} densityDpi=${metrics.densityDpi}")
        return metrics
    }

    private fun startCapturePipeline() {
        val metrics = currentCaptureMetrics()
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        captureWidth = width
        captureHeight = height
        captureDensityDpi = metrics.densityDpi

        captureThread = HandlerThread("PoolAimGuide-Capture").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)
        imageReader = createImageReader(width, height)

        val callback = object : MediaProjection.Callback() {
            // Android 14+ reports the actual captured-content dimensions. This matters
            // when the user selects an app window or the captured region changes size.
            // Keep the ImageReader, VirtualDisplay and overlay on the same pixel grid.
            override fun onCapturedContentResize(width: Int, height: Int) {
                if (Build.VERSION.SDK_INT >= 34 && width > 0 && height > 0) {
                    captureHandler?.post {
                        val density = currentCaptureMetrics().densityDpi
                        resizeCaptureTo(width, height, density, "MediaProjection content resize")
                    }
                }
            }

            override fun onStop() {
                Log.w(TAG, "MediaProjection session ended by Android/user; capture cannot resume without fresh user consent")
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(this@CaptureService, "Screen sharing ended. Android requires you to tap Start screen capture again.", Toast.LENGTH_LONG).show()
                }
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
                        if (aiEnabled && now - lastDetectionAt >= 500L) {
                            lastDetectionAt = now
                            // Geometry diagnostics run only inside the confirmed table ROI.
                            // This remains a candidate scan, not an automatic CONFIRMED gate.
                            latestScan = detectionStabilizer.update(detectTable(image))
                        }
                        if (aiEnabled && now - lastBallDetectionAt >= ballScanIntervalMs) {
                            lastBallDetectionAt = now
                            val detectionStartedAt = SystemClock.elapsedRealtime()
                            latestBalls = detectBalls(image)
                            val detectionDuration = (SystemClock.elapsedRealtime() - detectionStartedAt).coerceAtLeast(0L)
                            detectionDurationTotalMs += detectionDuration
                            detectionDurationSamples++
                            if (detectionDurationSamples >= 50) {
                                Log.i(TAG, "BALL_DETECT_PERF avgMs=${detectionDurationTotalMs / detectionDurationSamples} intervalMs=$ballScanIntervalMs")
                                detectionDurationTotalMs = 0L
                                detectionDurationSamples = 0
                            }
                            trackedBalls = ballTracker.update(latestBalls)
                            val ballsSettled = ballMotionMonitor.update(trackedBalls)
                            // Spend more CPU during a moving shot; back off slightly while
                            // the table is stable to keep the game responsive.
                            ballScanIntervalMs = if (ballsSettled) 140L else 90L
                            if (!ballsSettled) latestShotOutcome = null
                            val outcome = shotOutcomeTracker.update(trackedBalls, ballsSettled, pocketLayout)
                            if (outcome.kind != ShotOutcomeKind.NONE) {
                                latestShotOutcome = outcome
                                Log.i(TAG, "SHOT_OUTCOME kind=${outcome.kind} disappeared=${outcome.disappearedBallIds} moved=${outcome.movedBallIds} confidence=${outcome.confidence}")
                            }
                            if (!ballsSettled || latestShotOutcome?.kind == ShotOutcomeKind.STATE_UNCERTAIN) {
                                latestAimGuide = null
                                lastPlanSignature = null
                            } else {
                                val signature = trackedBalls.joinToString("|") {
                                    "${it.id}:${(it.ball.centerX * 10000).toInt()}:${(it.ball.centerY * 10000).toInt()}:${it.ball.kind}"
                                } + "|$playerGroup|ROI=${calibrationBounds.left},${calibrationBounds.top},${calibrationBounds.right},${calibrationBounds.bottom}|" + pocketLayout.anchors.joinToString(";") { "${(it.x * 10000).toInt()},${(it.y * 10000).toInt()}" }
                                if (signature != lastPlanSignature) {
                                    latestAimGuide = AimPlanner.plan(
                                        trackedBalls.map { it.ball },
                                        calibrationBounds.width() * image.width,
                                        calibrationBounds.height() * image.height,
                                        playerGroup,
                                        pocketLayout
                                    )
                                    lastPlanSignature = signature
                                }
                            }
                        }
                        if (!aiEnabled) {
                            latestScan = null
                            latestBalls = emptyList()
                            trackedBalls = emptyList()
                            latestAimGuide = null
                            ballMotionMonitor.reset()
                            shotOutcomeTracker.reset()
                            latestShotOutcome = null
                        }
                        val sampleCount = datasetSampler.sample(image, calibrationBounds, now)
                        overlayView?.updateFrame(frameCount, latestScan, sampleCount, datasetSampler.isEnabled, trackedBalls.map { it.ball }, latestAimGuide, latestShotOutcome)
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

    /** Display rotation fallback for Android versions before captured-content resize callbacks. */
    private fun resizeCaptureForCurrentOrientation() {
        if (stopping || virtualDisplay == null || captureHandler == null) return
        val metrics = currentCaptureMetrics()
        resizeCaptureTo(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, "display rotation")
    }

    /**
     * Keep all capture surfaces on one coordinate grid. Android 14+ can change the
     * captured region independently of physical display rotation (for example app-window
     * sharing), so dimensions must come from MediaProjection.Callback when available.
     */
    private fun resizeCaptureTo(newWidth: Int, newHeight: Int, densityDpi: Int, reason: String) {
        if (stopping || virtualDisplay == null || captureHandler == null) return
        if (newWidth <= 0 || newHeight <= 0) return
        if (newWidth == captureWidth && newHeight == captureHeight && densityDpi == captureDensityDpi) return

        try {
            val replacement = createImageReader(newWidth, newHeight)
            val previous = imageReader
            virtualDisplay?.resize(newWidth, newHeight, densityDpi)
            virtualDisplay?.setSurface(replacement.surface)
            imageReader = replacement
            captureWidth = newWidth
            captureHeight = newHeight
            captureDensityDpi = densityDpi
            latestScan = null
            latestBalls = emptyList()
            trackedBalls = emptyList()
            latestAimGuide = null
            ballTracker.reset()
            detectionStabilizer.reset()
            android.os.Handler(android.os.Looper.getMainLooper()).post { recreateOverlay() }
            previous?.setOnImageAvailableListener(null, null)
            previous?.close()
            Log.i(TAG, "Resized screen capture ($reason): ${newWidth}x${newHeight} densityDpi=$densityDpi")
        } catch (error: Exception) {
            Log.e(TAG, "Could not resize capture ($reason)", error)
        }
    }

    /** Downsample only the user-confirmed table region before geometry diagnostics. */
    private fun detectTable(image: Image): TableScanDiagnostics {
        val plane = image.planes.firstOrNull()
            ?: return TableScanDiagnostics(null, 0, 0, 0f, 0, 0, 0, "NO PLANE")
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val sourceWidth = image.width
        val sourceHeight = image.height

        val roiLeft = (calibrationBounds.left * sourceWidth).toInt().coerceIn(0, sourceWidth - 1)
        val roiTop = (calibrationBounds.top * sourceHeight).toInt().coerceIn(0, sourceHeight - 1)
        val roiRight = (calibrationBounds.right * sourceWidth).toInt().coerceIn(roiLeft + 1, sourceWidth)
        val roiBottom = (calibrationBounds.bottom * sourceHeight).toInt().coerceIn(roiTop + 1, sourceHeight)
        val roiSourceWidth = roiRight - roiLeft
        val roiSourceHeight = roiBottom - roiTop

        val scale = maxOf(1, maxOf(roiSourceWidth, roiSourceHeight) / 360)
        val sampleWidth = (roiSourceWidth + scale - 1) / scale
        val sampleHeight = (roiSourceHeight + scale - 1) / scale
        val pixels = IntArray(sampleWidth * sampleHeight)
        for (y in 0 until sampleHeight) {
            val sourceY = minOf(roiBottom - 1, roiTop + y * scale)
            for (x in 0 until sampleWidth) {
                val sourceX = minOf(roiRight - 1, roiLeft + x * scale)
                val offset = sourceY * rowStride + sourceX * pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                pixels[y * sampleWidth + x] =
                    (0xff shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val scan = TableGeometryDetector.diagnose(sampleWidth, sampleHeight, pixels)
        val mappedCandidate = scan.detection?.let { detection ->
            TableDetection(
                (roiLeft + detection.left * roiSourceWidth) / sourceWidth,
                (roiTop + detection.top * roiSourceHeight) / sourceHeight,
                (roiLeft + detection.right * roiSourceWidth) / sourceWidth,
                (roiTop + detection.bottom * roiSourceHeight) / sourceHeight,
                detection.confidence
            )
        }

        // The user has already confirmed this fixed table ROI on-device. Keep that
        // calibration authoritative when the edge pre-detector misses a live frame
        // (animations, pockets/rails with low contrast, or transient capture noise).
        // The detector remains diagnostic only; it must never strand the overlay in
        // SEARCHING TABLE when the confirmed fixed region is available.
        val fixedRegion = TableDetection(
            calibrationBounds.left,
            calibrationBounds.top,
            calibrationBounds.right,
            calibrationBounds.bottom,
            1.0f
        )
        return scan.copy(
            detection = mappedCandidate ?: fixedRegion,
            reason = if (mappedCandidate != null) {
                "FIXED ROI • GEOMETRY CANDIDATE"
            } else {
                "FIXED ROI ACTIVE • EDGE SCAN: ${scan.reason}"
            }
        )
    }

    /** Detect candidate balls from a downsampled copy of the confirmed fixed table ROI. */
    private fun detectBalls(image: Image): List<BallCandidate> {
        val plane = image.planes.firstOrNull() ?: return emptyList()
        val buffer = plane.buffer
        val roiLeft = (calibrationBounds.left * image.width).toInt().coerceIn(0, image.width - 1)
        val roiTop = (calibrationBounds.top * image.height).toInt().coerceIn(0, image.height - 1)
        val roiRight = (calibrationBounds.right * image.width).toInt().coerceIn(roiLeft + 1, image.width)
        val roiBottom = (calibrationBounds.bottom * image.height).toInt().coerceIn(roiTop + 1, image.height)
        val roiW = roiRight - roiLeft
        val roiH = roiBottom - roiTop
        // Preserve ball detail: at 320x160, balls can shrink below the detector's
        // minimum component diameter. A 2x downsample keeps roughly 480x240 ROI detail
        // on the confirmed 1600x720 display; the caller schedules detection adaptively.
        val scale = maxOf(1, minOf(2, maxOf(roiW / 480, roiH / 240)))
        val w = (roiW + scale - 1) / scale
        val h = (roiH + scale - 1) / scale
        val requiredPixels = w * h
        if (detectionPixelBuffer.size != requiredPixels) detectionPixelBuffer = IntArray(requiredPixels)
        val pixels = detectionPixelBuffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (y in 0 until h) for (x in 0 until w) {
            val sx = minOf(roiRight - 1, roiLeft + x * scale)
            val sy = minOf(roiBottom - 1, roiTop + y * scale)
            var redSum = 0
            var greenSum = 0
            var blueSum = 0
            var samples = 0
            // Use a small box average instead of taking only the top-left
            // source pixel. This reduces 2x sampling aliasing and preserves
            // ball colour/ring evidence near the minimum detectable diameter.
            for (dy in 0 until scale) for (dx in 0 until scale) {
                val sourceX = (sx + dx).coerceAtMost(roiRight - 1)
                val sourceY = (sy + dy).coerceAtMost(roiBottom - 1)
                val offset = sourceY * rowStride + sourceX * pixelStride
                redSum += buffer.get(offset).toInt() and 255
                greenSum += buffer.get(offset + 1).toInt() and 255
                blueSum += buffer.get(offset + 2).toInt() and 255
                samples++
            }
            val r = redSum / samples
            val g = greenSum / samples
            val b = blueSum / samples
            pixels[y * w + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
        return LiveBallDetector.detect(w, h, pixels)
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
        // One full-screen touchable overlay owns the entire gesture stream.
        // Touches outside the green frame are consumed here, never passed to the game.
        val flags = LayoutParams.FLAG_NOT_FOCUSABLE or
            LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val p=LayoutParams(captureWidth,captureHeight,type,flags,PixelFormat.TRANSLUCENT).apply {
            gravity=Gravity.TOP or Gravity.START
            x=0
            y=0
        }
        // Android 12+ restricts touch pass-through through untrusted overlays
        // whose combined obscuring opacity exceeds the system threshold. Keep this
        // transparent guide window below the single-window threshold; the separate
        // AI toggle remains touchable and intercepts only its own small hit area.
        p.alpha = 0.65f
        overlayParams=p
        overlayView=CaptureOverlayView(this,calibrationBounds,captureWidth,captureHeight,captureDensityDpi,resources.configuration.orientation)
        windowManager?.addView(overlayView,p)
        showFloatingToggle(type)
        // Fixed table ROI is used internally; no visible frame or touch handles are needed.
        removeCalibrationHandles()
    }

    private fun showFloatingToggle(type: Int) {
        removeFloatingToggle()
        val density = resources.displayMetrics.density
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((5f * density).toInt(), (5f * density).toInt(), (5f * density).toInt(), (5f * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xE51A2430.toInt())
                cornerRadius = 16f * density
                setStroke((1f * density).toInt(), 0xFF8493A5.toInt())
            }
        }
        fun chip(label: String, color: Int): TextView = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            setPadding((10f * density).toInt(), (8f * density).toInt(), (10f * density).toInt(), (8f * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(color)
                cornerRadius = 12f * density
            }
            isClickable = true
            isFocusable = false
        }

        val aiChip = chip(if (aiEnabled) "AI ON" else "AI OFF",
            if (aiEnabled) 0xFF16834A.toInt() else 0xFF343B46.toInt())
        val groupChip = chip("GROUP: ${playerGroup.name}", 0xFF344A63.toInt())
        val gap = (5f * density).toInt()
        panel.addView(aiChip)
        panel.addView(groupChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = gap })

        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            type,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12f * density).toInt()
            y = (48f * density).toInt()
        }

        aiChip.contentDescription = "Toggle PoolAimGuide AI analysis. Drag this control to move it."
        groupChip.contentDescription = "Change ball group: open table, solids, or stripes. Drag this control to move it."
        aiChip.setOnClickListener { setAiEnabled(!aiEnabled) }
        groupChip.setOnClickListener { cyclePlayerGroup() }

        val dragTouch = View.OnTouchListener { child, event ->
            val activeParams = floatingPanelParams
            val activePanel = floatingPanel
            if (activeParams == null || activePanel == null) return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    child.setTag(floatArrayOf(event.rawX, event.rawY,
                        activeParams.x.toFloat(), activeParams.y.toFloat(), 0f))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val state = child.getTag() as? FloatArray ?: return@OnTouchListener true
                    val dx = event.rawX - state[0]
                    val dy = event.rawY - state[1]
                    if (state[4] == 0f && (kotlin.math.abs(dx) > ViewConfiguration.get(this).scaledTouchSlop ||
                                kotlin.math.abs(dy) > ViewConfiguration.get(this).scaledTouchSlop)) state[4] = 1f
                    if (state[4] == 1f) {
                        val metrics = DisplayMetrics()
                        @Suppress("DEPRECATION")
                        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
                        activeParams.x = (state[2] + dx).toInt().coerceIn(0, (metrics.widthPixels - activePanel.width).coerceAtLeast(0))
                        activeParams.y = (state[3] + dy).toInt().coerceIn(0, (metrics.heightPixels - activePanel.height).coerceAtLeast(0))
                        try { windowManager?.updateViewLayout(activePanel, activeParams) }
                        catch (error: Exception) { Log.w(TAG, "Floating control drag update failed", error) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val state = child.getTag() as? FloatArray
                    if (state != null && state[4] == 0f) child.performClick()
                    child.setTag(null)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    child.setTag(null)
                    true
                }
                else -> true
            }
        }
        aiChip.setOnTouchListener(dragTouch)
        groupChip.setOnTouchListener(dragTouch)

        floatingToggle = aiChip
        floatingGroup = groupChip
        floatingPanel = panel
        floatingPanelParams = params
        try { windowManager?.addView(panel, params) }
        catch (error: Exception) {
            floatingToggle = null
            floatingGroup = null
            floatingPanel = null
            floatingPanelParams = null
            Log.e(TAG, "Could not add floating AI/group control", error)
        }
    }

    private fun cyclePlayerGroup() {
        playerGroup = when (playerGroup) {
            PlayerGroup.OPEN -> PlayerGroup.SOLIDS
            PlayerGroup.SOLIDS -> PlayerGroup.STRIPES
            PlayerGroup.STRIPES -> PlayerGroup.OPEN
        }
        latestAimGuide = null
        lastPlanSignature = null
        floatingGroup?.text = "GROUP: ${playerGroup.name}"
        overlayView?.updateFrame(frameCount, latestScan, datasetSampler.count, datasetSampler.isEnabled,
            trackedBalls.map { it.ball }, latestAimGuide, latestShotOutcome)
        Toast.makeText(this, "Ball group: ${playerGroup.name}", Toast.LENGTH_SHORT).show()
        Log.i(TAG, "Player group changed live: $playerGroup")
    }

    private fun setAiEnabled(enabled: Boolean) {
        aiEnabled = enabled
        lastDetectionAt = 0L
        lastBallDetectionAt = 0L
        ballMotionMonitor.reset()
        shotOutcomeTracker.reset()
        latestShotOutcome = null
        if (!enabled) {
            latestScan = null
            latestBalls = emptyList()
            trackedBalls = emptyList()
            latestAimGuide = null
            ballTracker.reset()
            detectionStabilizer.reset()
        }
        floatingToggle?.let { control ->
            control.text = if (enabled) "AI ON" else "AI OFF"
            (control.background as? android.graphics.drawable.GradientDrawable)?.setColor(
                if (enabled) 0xFF16834A.toInt() else 0xFF343B46.toInt()
            )
            control.invalidate()
        }
        overlayView?.updateFrame(frameCount, latestScan, datasetSampler.count, datasetSampler.isEnabled,
            trackedBalls.map { it.ball }, latestAimGuide)
        Log.i(TAG, "AI analysis ${if (enabled) "enabled" else "disabled"}")
    }

    private fun removeFloatingToggle() {
        floatingPanel?.let { view ->
            try { windowManager?.removeView(view) } catch (_: Exception) { }
        }
        floatingToggle = null
        floatingGroup = null
        floatingPanel = null
        floatingPanelParams = null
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

    /** Only five small hit-target windows receive input; the visual overlay is NOT_TOUCHABLE. */
    private fun addCalibrationHandles() {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        removeCalibrationHandles()
        for (edge in 0..4) {
            val handle = FrameHandleView(edge)
            handleViews.add(handle)
            try { wm.addView(handle, handleLayoutParams(edge)) }
            catch (error: Exception) { Log.e(CALIBRATION_TAG, "Could not add frame handle", error) }
        }
        positionCalibrationHandles()
        view.setTouchStatus("READY: frame handles only • game remains touchable")
        Log.i(CALIBRATION_TAG, "FIVE_HANDLE_WINDOWS_READY screen=${captureWidth}x${captureHeight}")
    }

    private fun handleLayoutParams(edge: Int): LayoutParams {
        val density = resources.displayMetrics.density
        val horizontal = edge == 0 || edge == 2
        val width = (if (edge == 4) 76f else if (horizontal) 116f else 36f) * density
        val height = (if (edge == 4) 76f else if (horizontal) 36f else 116f) * density
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) LayoutParams.TYPE_APPLICATION_OVERLAY else {
            @Suppress("DEPRECATION")
            LayoutParams.TYPE_PHONE
        }
        return LayoutParams(width.toInt(), height.toInt(), type,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
    }

    private fun removeCalibrationHandles() {
        val wm = windowManager
        handleViews.toList().forEach { handle ->
            try { wm?.removeView(handle) } catch (_: Exception) { }
        }
        handleViews.clear()
    }

    private fun positionCalibrationHandles(exceptIndex: Int = -1) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val density = resources.displayMetrics.density
        val w = (view.width.takeIf { it > 0 } ?: captureWidth).toFloat()
        val h = (view.height.takeIf { it > 0 } ?: captureHeight).toFloat()
        val l = calibrationBounds.left * w
        val t = calibrationBounds.top * h
        val r = calibrationBounds.right * w
        val b = calibrationBounds.bottom * h
        val centers = listOf((l+r)/2f to t, r to (t+b)/2f, (l+r)/2f to b, l to (t+b)/2f, (l+r)/2f to (t+b)/2f)
        handleViews.forEachIndexed { index, handle ->
            if (index == exceptIndex) return@forEachIndexed
            val p = handleLayoutParams(index)
            p.x = centers[index].first.toInt() - p.width / 2
            p.y = centers[index].second.toInt() - p.height / 2
            try {
                if (handle.isAttachedToWindow) wm.updateViewLayout(handle, p) else wm.addView(handle, p)
            } catch (error: Exception) { Log.w(CALIBRATION_TAG, "Handle position update failed index=$index", error) }
        }
    }

    private fun controlName(index:Int)=when(index){ 0->"TOP";1->"RIGHT";2->"BOTTOM";3->"LEFT"; in 5..10->"POCKET ${index-4}";else->"MOVE" }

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
        positionPocketHandles()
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
            val name=when(edge){0->"TOP";1->"RIGHT";2->"BOTTOM";3->"LEFT"; in 5..10->"P${edge-4}";else->"MOVE"}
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
                    if (edge in 5..10) updatePocketAnchor(edge - 5, dx, dy)
                    else updateCorner(edge,downBounds,dx,dy)
                    // Keep other handles attached to their current geometry.
                    if (edge in 5..10) positionPocketHandles(exceptIndex = edge - 5)
                    else positionCalibrationHandles(exceptIndex = edge)
                    overlayView?.setTouchStatus("TOUCH MOVE: ${controlName(edge)} raw=${e.rawX.toInt()},${e.rawY.toInt()} delta=${dx.toInt()},${dy.toInt()}")
                    return true
                }
                MotionEvent.ACTION_UP->{
                    Log.i(CALIBRATION_TAG,"TOUCH_UP control=${controlName(edge)} raw=${e.rawX},${e.rawY} finalFrame=${calibrationBounds}")
                    overlayView?.setTouchStatus("TOUCH UP: ${controlName(edge)} — coordinates updated")
                    positionCalibrationHandles()
                    positionPocketHandles()
                    saveCalibration()
                    pocketLayout.save(this@CaptureService)
                    overlayView?.setTouchStatus("FRAME UPDATED: ${controlName(edge)} • game touch enabled")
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
        if (overlayView == null) {
            Toast.makeText(this, "Start screen capture first.", Toast.LENGTH_LONG).show()
            return
        }
        addCalibrationHandles()
        addPocketCalibrationHandles()
        Toast.makeText(this, "Drag the four edge handles to fit the table, then drag P1-P6 onto pocket centres. Changes save automatically.", Toast.LENGTH_LONG).show()
    }

    private fun resetCalibration(){
        calibrationBounds.set(316f / 1600f, 171f / 720f, 1285f / 1600f, 654f / 720f)
        pocketLayout = PocketLayout.DEFAULT
        lastPlanSignature = null
        saveCalibration()
        pocketLayout.save(this)
        overlayView?.setBounds(calibrationBounds)
        removeCalibrationHandles()
        removePocketCalibrationHandles()
    }

    private fun loadCalibration() {
        val prefs = getSharedPreferences("poolaimguide_calibration", Context.MODE_PRIVATE)
        val values = listOf("left", "top", "right", "bottom").map { prefs.getFloat("roi_$it", Float.NaN) }
        if (values.all { it.isFinite() } && values[0] >= 0f && values[1] >= 0f &&
            values[2] <= 1f && values[3] <= 1f && values[2] - values[0] >= 0.08f &&
            values[3] - values[1] >= 0.08f) {
            calibrationBounds.set(values[0], values[1], values[2], values[3])
        }
    }

    private fun saveCalibration() {
        getSharedPreferences("poolaimguide_calibration", Context.MODE_PRIVATE).edit()
            .putFloat("roi_left", calibrationBounds.left)
            .putFloat("roi_top", calibrationBounds.top)
            .putFloat("roi_right", calibrationBounds.right)
            .putFloat("roi_bottom", calibrationBounds.bottom)
            .apply()
    }

    private fun updatePocketAnchor(index: Int, dxPx: Float, dyPx: Float) {
        val view = overlayView ?: return
        val w = (view.width.takeIf { it > 0 } ?: captureWidth).toFloat().coerceAtLeast(1f)
        val h = (view.height.takeIf { it > 0 } ?: captureHeight).toFloat().coerceAtLeast(1f)
        val anchors = pocketLayout.anchors.toMutableList()
        val old = anchors[index]
        anchors[index] = PocketAnchor(
            (old.x + dxPx / (calibrationBounds.width() * w)).coerceIn(0f, 1f),
            (old.y + dyPx / (calibrationBounds.height() * h)).coerceIn(0f, 1f)
        )
        pocketLayout = PocketLayout(anchors)
        lastPlanSignature = null
    }

    private fun addPocketCalibrationHandles() {
        val wm = windowManager ?: return
        removePocketCalibrationHandles()
        for (i in 0 until 6) {
            val handle = FrameHandleView(i + 5)
            pocketHandleViews += handle
            try { wm.addView(handle, handleLayoutParams(i + 5)) }
            catch (error: Exception) { Log.e(CALIBRATION_TAG, "Pocket handle add failed index=$i", error) }
        }
        positionPocketHandles()
    }

    private fun positionPocketHandles(exceptIndex: Int = -1) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val w = (view.width.takeIf { it > 0 } ?: captureWidth).toFloat()
        val h = (view.height.takeIf { it > 0 } ?: captureHeight).toFloat()
        pocketHandleViews.forEachIndexed { index, handle ->
            if (index == exceptIndex) return@forEachIndexed
            val anchor = pocketLayout.anchors[index]
            val p = handleLayoutParams(index + 5)
            p.x = (calibrationBounds.left * w + anchor.x * calibrationBounds.width() * w).toInt() - p.width / 2
            p.y = (calibrationBounds.top * h + anchor.y * calibrationBounds.height() * h).toInt() - p.height / 2
            try {
                if (handle.isAttachedToWindow) wm.updateViewLayout(handle, p) else wm.addView(handle, p)
            } catch (error: Exception) { Log.w(CALIBRATION_TAG, "Pocket handle position failed index=$index", error) }
        }
    }

    private fun removePocketCalibrationHandles() {
        val wm = windowManager
        pocketHandleViews.toList().forEach { try { wm?.removeView(it) } catch (_: Exception) { } }
        pocketHandleViews.clear()
    }

    private fun stopCapture() {
        if (stopping) return
        stopping = true
        try {
            removeCalibrationHandles()
            removePocketCalibrationHandles()
            removeFloatingToggle()
            overlayView?.let { view ->
                try { windowManager?.removeView(view) } catch (_: Exception) { }
            }
            overlayView = null
            latestScan = null
            detectionStabilizer.reset()
            datasetSampler.setEnabled(false)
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
        const val ACTION_SET_DATASET_SAMPLING = "com.poolguide.app.action.SET_DATASET_SAMPLING"
        const val EXTRA_DATASET_ENABLED = "dataset_sampling_enabled"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_PLAYER_GROUP = "player_group"
        private const val CHANNEL_ID = "poolguide_capture"
        private const val NOTIFICATION_ID = 202
        private const val TAG = "PoolAimGuideCapture"
        private const val CALIBRATION_TAG = "PoolGuideCalibration"
    }
}
