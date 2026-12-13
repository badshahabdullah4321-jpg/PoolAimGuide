package com.poolguide.app
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import com.poolguide.app.capture.CaptureService
class MainActivity : Activity() {
 private val requestCode = 4102
 private lateinit var status: TextView
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; setPadding(28,36,28,36) }
  status = TextView(this).apply { text="PoolAimGuide test build\n\n1. Allow display over other apps.\n2. Start screen capture.\n3. Switch to 8 Ball Pool.\n\nGuides are estimates; verify every shot."; textSize=17f; gravity=Gravity.CENTER }
  root.addView(status)
  root.addView(Button(this).apply { text="Grant overlay permission"; setOnClickListener {
   if (!Settings.canDrawOverlays(this@MainActivity)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
   else Toast.makeText(this@MainActivity,"Overlay permission already enabled",Toast.LENGTH_SHORT).show()
  } })
  root.addView(Button(this).apply { text="Start aim guide"; setOnClickListener { requestCapture() } })
  root.addView(Button(this).apply { text="Stop aim guide"; setOnClickListener { stopService(Intent(this@MainActivity,CaptureService::class.java)); status.text="Aim guide stopped." } })
  setContentView(root)
 }
 private fun requestCapture() {
  if (!Settings.canDrawOverlays(this)) { Toast.makeText(this,"First grant overlay permission.",Toast.LENGTH_LONG).show(); startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))); return }
  val manager=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
  startActivityForResult(manager.createScreenCaptureIntent(),requestCode)
 }
 @Deprecated("Deprecated by Android; retained for API compatibility")
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
  super.onActivityResult(requestCode,resultCode,data)
  if(requestCode==this.requestCode && resultCode==RESULT_OK && data!=null) {
   val service=Intent(this,CaptureService::class.java).apply { putExtra(CaptureService.EXTRA_RESULT_CODE,resultCode); putExtra(CaptureService.EXTRA_RESULT_DATA,data) }
   if(android.os.Build.VERSION.SDK_INT>=26) startForegroundService(service) else startService(service)
   status.text="Capture running. Switch to 8 Ball Pool. Tap Stop from this app to end."
  }
 }
}
