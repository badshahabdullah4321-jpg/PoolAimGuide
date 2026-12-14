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
            text = "LIVE TABLE-FRAME SETUP\n\nScreen reference: 720 x 1600 px (your last measurement). Start capture, open 8 Ball Pool in landscape, then show the frame."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        }
        val startButton = Button(this).apply {
            text = "Start screen capture + overlay"
            setOnClickListener { beginCapturePermissionFlow() }
        }
        val frameButton = Button(this).apply {
            text = "Show / adjust green frame"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_CALIBRATE))
                status.text = "FRAME ACTIVE\n\nDrag the green TOP/RIGHT/BOTTOM/LEFT bars to resize, or the centre MOVE control to move the frame. Live touch and pixel-coordinate diagnostics appear on the overlay. Calibration is not saved on the phone."
            }
        }
        val resetButton = Button(this).apply {
            text = "Reset frame to default"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_RESET_CALIBRATION))
                status.text = "Default frame restored. Adjust the green frame edges."
            }
        }
        val stopButton = Button(this).apply {
            text = "Stop capture"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
                status.text = "Capture stopped."
            }
        }
        val note = TextView(this).apply {
            text = "Drag the green TOP/RIGHT/BOTTOM/LEFT edge bars to fit the INSIDE playing surface. Drag the centre MOVE control to reposition the whole frame. Read the live pixel coordinates on the overlay and send me the final LEFT, TOP, RIGHT and BOTTOM values. This build does not save calibration on the phone."
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(heading)
        root.addView(status)
        root.addView(startButton)
        root.addView(frameButton)
        root.addView(resetButton)
        root.addView(stopButton)
        root.addView(note)
        setContentView(root)
    }

    private fun beginCapturePermissionFlow() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivityForResult(intent, REQUEST_OVERLAY)
            status.text = "Allow PoolAimGuide to display over other apps, then return here."
            return
        }
        requestScreenCapture()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY) {
            if (Settings.canDrawOverlays(this)) requestScreenCapture()
            else status.text = "Overlay permission not granted. Enable it and try again."
        } else if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, CaptureService::class.java).apply {
                    action = CaptureService.ACTION_START
                    putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(CaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                else startService(serviceIntent)
                status.text = "Capture starting. After the overlay appears, return to PoolAimGuide and tap Show / adjust green frame."
            } else status.text = "Screen capture not approved. Tap Start screen capture + overlay to try again."
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        status.text = "Waiting for screen-capture approval…"
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_OVERLAY = 4101
        private const val REQUEST_CAPTURE = 4102
    }
}
