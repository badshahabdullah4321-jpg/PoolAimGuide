package com.poolguide.app.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.graphics.RectF
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Explicitly enabled, local-only training-frame sampler.
 * Saves only the user-confirmed table ROI, never the full screen.
 */
class DatasetFrameSampler(private val context: Context) {
    companion object {
        const val MAX_FRAMES = 200
        private const val INTERVAL_MS = 1_000L
        private const val OUTPUT_WIDTH = 640
        private const val OUTPUT_HEIGHT = 320
        private const val TAG = "PoolGuideDataset"
    }

    private var enabled = false
    private var lastSavedAt = 0L
    private var savedCount = 0

    val isEnabled: Boolean get() = enabled
    val count: Int get() = savedCount

    fun setEnabled(value: Boolean) {
        enabled = value && savedCount < MAX_FRAMES
        if (enabled) lastSavedAt = 0L
    }

    fun sample(image: Image, normalizedRoi: RectF, elapsedRealtime: Long): Int {
        if (!enabled || savedCount >= MAX_FRAMES) {
            enabled = false
            return savedCount
        }
        if (lastSavedAt != 0L && elapsedRealtime - lastSavedAt < INTERVAL_MS) return savedCount
        lastSavedAt = elapsedRealtime

        val bitmap = try {
            cropToBitmap(image, normalizedRoi)
        } catch (error: Exception) {
            Log.w(TAG, "Could not prepare training frame", error)
            return savedCount
        }

        try {
            if (saveBitmap(bitmap)) {
                savedCount += 1
                if (savedCount >= MAX_FRAMES) enabled = false
                Log.i(TAG, "Saved table-only training frame $savedCount/$MAX_FRAMES")
            }
        } finally {
            bitmap.recycle()
        }
        return savedCount
    }

    private fun cropToBitmap(image: Image, roi: RectF): Bitmap {
        require(image.planes.isNotEmpty()) { "RGBA image has no planes" }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val left = (roi.left * image.width).toInt().coerceIn(0, image.width - 1)
        val top = (roi.top * image.height).toInt().coerceIn(0, image.height - 1)
        val right = (roi.right * image.width).toInt().coerceIn(left + 1, image.width)
        val bottom = (roi.bottom * image.height).toInt().coerceIn(top + 1, image.height)
        val cropWidth = right - left
        val cropHeight = bottom - top
        val pixels = IntArray(OUTPUT_WIDTH * OUTPUT_HEIGHT)

        for (y in 0 until OUTPUT_HEIGHT) {
            val sourceY = top + ((y.toLong() * cropHeight) / OUTPUT_HEIGHT).toInt()
            for (x in 0 until OUTPUT_WIDTH) {
                val sourceX = left + ((x.toLong() * cropWidth) / OUTPUT_WIDTH).toInt()
                val offset = sourceY * plane.rowStride + sourceX * plane.pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                pixels[y * OUTPUT_WIDTH + x] = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return Bitmap.createBitmap(pixels, OUTPUT_WIDTH, OUTPUT_HEIGHT, Bitmap.Config.ARGB_8888)
    }

    private fun saveBitmap(bitmap: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Log.w(TAG, "Dataset export requires Android 10 or newer")
            return false
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "PoolAimGuide_$stamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PoolAimGuideDataset")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore refused image creation")
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)) {
                    throw IllegalStateException("JPEG encoding failed")
                }
            } ?: throw IllegalStateException("Could not open image output stream")
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, ready, null, null)
            true
        } catch (error: Exception) {
            uri?.let { context.contentResolver.delete(it, null, null) }
            Log.e(TAG, "Training frame save failed", error)
            false
        }
    }
}
