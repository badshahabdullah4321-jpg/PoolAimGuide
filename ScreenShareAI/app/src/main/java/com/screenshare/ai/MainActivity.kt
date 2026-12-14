package com.screenshare.ai

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var apiKey: EditText
    private lateinit var question: EditText
    private lateinit var answer: TextView
    private lateinit var shareButton: Button
    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val intent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, result.data)
            }
            startForegroundService(intent)
            shareButton.text = "Stop screen sharing"
            shareButton.setOnClickListener { stopSharing() }
            answer.text = "Screen sharing is active. Switch to any app, then return here to ask about the latest captured screen."
        } else answer.text = "Screen sharing permission was not granted."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 36, 28, 24) }
        root.addView(TextView(this).apply { text = "ScreenShare AI"; textSize = 26f })
        root.addView(TextView(this).apply { text = "Share only what you choose using Android's system picker. The AI receives a frame only when you tap Ask."; textSize = 14f })
        apiKey = EditText(this).apply { hint = "Gemini API key (kept on this device)"; inputType = 129 }
        root.addView(apiKey)
        shareButton = Button(this).apply { text = "Start screen sharing"; setOnClickListener { startSharing() } }
        root.addView(shareButton)
        question = EditText(this).apply { hint = "Ask what is happening on the shared screen" }
        root.addView(question)
        root.addView(Button(this).apply { text = "Ask AI about latest frame"; setOnClickListener { askAi() } })
        answer = TextView(this).apply { text = "Not sharing. Start screen sharing first."; textSize = 16f }
        root.addView(ScrollView(this).apply { addView(answer) })
        setContentView(root)
    }

    private fun startSharing() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun stopSharing() {
        startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
        shareButton.text = "Start screen sharing"
        shareButton.setOnClickListener { startSharing() }
        answer.text = "Screen sharing stopped."
    }

    private fun askAi() {
        val key = apiKey.text.toString().trim()
        val prompt = question.text.toString().trim().ifBlank { "Describe what is visible on this screen." }
        val frame = ScreenCaptureService.latestJpeg
        if (key.isBlank()) { answer.text = "Enter your Gemini API key first."; return }
        if (frame == null) { answer.text = "No screen frame yet. Start sharing and wait a moment."; return }
        answer.text = "Analyzing the latest frame…"
        thread {
            val result = runCatching {
                val encoded = Base64.getEncoder().encodeToString(frame)
                val parts = JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", encoded)))
                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + key)
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000
                    doOutput = true; setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val responseCode = connection.responseCode
                val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                if (responseCode !in 200..299) error("Gemini API $responseCode: $response")
                JSONObject(response).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }.getOrElse { "Could not analyze the frame: ${it.message ?: "Unknown error"}" }
            runOnUiThread { answer.text = result }
        }
    }
}
