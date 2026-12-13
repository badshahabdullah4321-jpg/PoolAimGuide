package com.poolguide.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.poolguide.app.capture.CaptureService

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var waitingForOverlayPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val heading = TextView(this).apply {
            text = "PoolAimGuide"
            textSize = 28f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "PHASE 1 — FULL SCREEN DIMENSIONS\n\nStart capture first. We will measure the complete screen in pixels before creating any table frame."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        }
        val startButton = Button(this).apply {
            text = "Start screen capture + overlay"
            setOnClickListener { beginCapturePermissionFlow() }
        }
        val recalibrateButton = Button(this).apply {
            text = "Table frame setup — next phase"
            isEnabled = false
            setOnClickListener {
                startService(Intent(this@MainActivity,CaptureService::class.java).setAction(CaptureService.ACTION_CALIBRATE))
                status.text = "MANUAL CALIBRATION ENABLED\n\nDrag the four yellow corners, then tap SAVE FRAME."
            }
        }
        val saveButton = Button(this).apply {
            text = "Save frame — next phase"
            isEnabled = false
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_SAVE_CALIBRATION))
                status.text = "CALIBRATION SAVED\n\\nCoordinates are stored on this device for reuse."
            }
        }
        val resetButton = Button(this).apply {
            text = "Reset frame — next phase"
            isEnabled = false
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_RESET_CALIBRATION))
                status.text = "DEFAULT FRAME RESTORED\\n\\nAdjust the four handles, then save."
            }
        }
        val stopButton = Button(this).apply {
            text = "Stop capture"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
                status.text = "CAPTURE STOP REQUESTED\n\nThe overlay and screen capture are being stopped."
            }
        }
        val note = TextView(this).apply {
            text = "For this phase, no frame or detection runs. The overlay reports full screen/capture pixels, overlay dimensions, density and orientation. We will use these measurements as the coordinate foundation."
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(heading)
        root.addView(status)
        root.addView(startButton)
        root.addView(recalibrateButton)
        root.addView(saveButton)
        root.addView(resetButton)
        root.addView(stopButton)
        root.addView(note)
        setContentView(root)
    }

    private fun beginCapturePermissionFlow() {
        if (!Settings.canDrawOverlays(this)) {
            waitingForOverlayPermission = true
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivityForResult(intent, REQUEST_OVERLAY)
            status.text = "OVERLAY PERMISSION NEEDED\n\nAllow PoolAimGuide to display over other apps, then return here."
            return
        }
        requestScreenCapture()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY) {
            waitingForOverlayPermission = false
            if (Settings.canDrawOverlays(this)) {
                requestScreenCapture()
            } else {
                status.text = "OVERLAY PERMISSION NOT GRANTED\n\nEnable it in Android settings and try again."
            }
        } else if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, CaptureService::class.java).apply {
                    action = CaptureService.ACTION_START
                    putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(CaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                else startService(serviceIntent)
                status.text = "STARTING CAPTURE…\n\nWait for the CAPTURE ACTIVE overlay to appear."
            } else {
                status.text = "SCREEN CAPTURE NOT APPROVED\n\nTap Start screen capture + overlay to try again."
            }
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        status.text = "WAITING FOR SCREEN-CAPTURE APPROVAL…"
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_OVERLAY = 4101
        private const val REQUEST_CAPTURE = 4102
    }
}
