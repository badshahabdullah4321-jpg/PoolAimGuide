package com.poolguide.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.Spinner
import android.widget.LinearLayout
import android.widget.TextView
import com.poolguide.app.capture.CaptureService
import com.poolguide.app.capture.DatasetArchiveExporter

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var selectedPlayerGroup: String = "OPEN"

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
            text = "FIXED TABLE REGION\n\nLandscape reference: 1600 x 720 px. LEFT 316, TOP 171, RIGHT 1285, BOTTOM 654. The app applies these coordinates automatically."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        }
        val groupLabel = TextView(this).apply {
            text = "Your ball group (choose after the break is assigned)"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
        val groupSelector = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                listOf("Open table / not assigned", "Solids", "Stripes")
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                    selectedPlayerGroup = when (position) {
                        1 -> "SOLIDS"
                        2 -> "STRIPES"
                        else -> "OPEN"
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {
                    selectedPlayerGroup = "OPEN"
                }
            }
        }
        val startButton = Button(this).apply {
            text = "Start screen capture + overlay"
            setOnClickListener { beginCapturePermissionFlow() }
        }
        val calibrateButton = Button(this).apply {
            text = "Calibrate table + 6 pockets"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_CALIBRATE))
                status.text = "Calibration handles will appear over the game. Drag the four table edges and P1-P6 onto pocket centres; each release saves automatically."
            }
        }
        val resetCalibrationButton = Button(this).apply {
            text = "Reset calibration"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_RESET_CALIBRATION))
                status.text = "Table and pocket calibration reset to defaults."
            }
        }
        val stopButton = Button(this).apply {
            text = "Stop capture"
            setOnClickListener {
                startService(Intent(this@MainActivity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
                status.text = "Capture stopped."
            }
        }
        var samplingEnabled = false
        val samplingButton = Button(this).apply {
            text = "Start training-frame sampling"
            setOnClickListener {
                samplingEnabled = !samplingEnabled
                val command = Intent(this@MainActivity, CaptureService::class.java).apply {
                    action = CaptureService.ACTION_SET_DATASET_SAMPLING
                    putExtra(CaptureService.EXTRA_DATASET_ENABLED, samplingEnabled)
                }
                startService(command)
                text = if (samplingEnabled) "Stop training-frame sampling" else "Start training-frame sampling"
                status.text = if (samplingEnabled) "Sampling requested: table-only frames are saved locally at 1 per second, up to 200." else "Training-frame sampling stopped. Saved images remain in Pictures/PoolAimGuideDataset."
            }
        }
        val exportButton = Button(this).apply {
            text = "Export training frames (ZIP)"
            setOnClickListener {
                isEnabled = false
                status.text = "Preparing ZIP from locally saved table frames…"
                Thread {
                    try {
                        val archive = DatasetArchiveExporter.createArchive(this@MainActivity)
                        runOnUiThread {
                            isEnabled = true
                            status.text = "ZIP ready: " + archive.imageCount + " training frames. Choose ChatGPT or another app in the share menu."
                            startActivity(Intent.createChooser(
                                DatasetArchiveExporter.shareIntent(archive),
                                "Share PoolAimGuide dataset"
                            ))
                        }
                    } catch (error: Exception) {
                        runOnUiThread {
                            isEnabled = true
                            status.text = error.message ?: "Could not export training frames."
                        }
                    }
                }.start()
            }
        }
        val note = TextView(this).apply {
            text = "The calibrated table region is used internally for geometry scanning. No green frame or manual adjustment is required. Guidance only: you aim and shoot manually. Training-frame sampling is optional, saves only the fixed table crop locally, and stops after 200 frames."
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(heading)
        root.addView(status)
        root.addView(groupLabel)
        root.addView(groupSelector)
        root.addView(startButton)
        root.addView(calibrateButton)
        root.addView(resetCalibrationButton)
        root.addView(stopButton)
        root.addView(samplingButton)
        root.addView(exportButton)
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
        requestNotificationPermissionThenCapture()
    }

    private fun requestNotificationPermissionThenCapture() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            status.text = "Allow notifications so Android can show the active screen-capture service."
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        requestScreenCapture()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            // Capture can still run if the user declines, but Android may hide its notification.
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                status.text = "Notifications allowed. Continue with screen-capture approval."
            } else {
                status.text = "Notifications denied. Capture can start, but Android may hide its status notification."
            }
            requestScreenCapture()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY) {
            if (Settings.canDrawOverlays(this)) requestNotificationPermissionThenCapture()
            else status.text = "Overlay permission not granted. Enable it and try again."
        } else if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, CaptureService::class.java).apply {
                    action = CaptureService.ACTION_START
                    putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(CaptureService.EXTRA_RESULT_DATA, data)
                    putExtra(CaptureService.EXTRA_PLAYER_GROUP, selectedPlayerGroup)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                else startService(serviceIntent)
                status.text = "Capture starting. The fixed table region is applied automatically; no green-frame adjustment is needed."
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
        private const val REQUEST_NOTIFICATIONS = 4103
    }
}
