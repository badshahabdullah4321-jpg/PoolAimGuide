package com.poolguide.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
        }
        val heading = TextView(this).apply {
            text = "PoolAimGuide"
            textSize = 28f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "STEP 1 READY\n\nClean Android foundation installed.\nNo screen capture or aiming features are active in this step."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 28, 0, 28)
        }
        val checkButton = Button(this).apply {
            text = "Run basic UI check"
            setOnClickListener {
                status.text = "STEP 1 UI CHECK PASSED\n\nThe app launched and button interaction works."
            }
        }
        val resetButton = Button(this).apply {
            text = "Reset check"
            setOnClickListener {
                status.text = "STEP 1 READY\n\nClean Android foundation installed.\nNo screen capture or aiming features are active in this step."
            }
        }
        root.addView(heading)
        root.addView(status)
        root.addView(checkButton)
        root.addView(resetButton)
        setContentView(root)
    }
}
