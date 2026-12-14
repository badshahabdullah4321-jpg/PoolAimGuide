package com.poolguide.app.capture

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Bundles only the opt-in table-crop training images and opens Android's share sheet.
 * No network upload is performed by this class.
 */
object DatasetArchiveExporter {
    data class Result(val uri: Uri, val imageCount: Int)

    fun createArchive(context: Context): Result {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Dataset export requires Android 10 or newer."
        }

        val resolver = context.contentResolver
        val imagesUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} = ? AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        val args = arrayOf(Environment.DIRECTORY_PICTURES + "/PoolAimGuideDataset/")

        val archiveName = "PoolAimGuideDataset_${System.currentTimeMillis()}.zip"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, archiveName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PoolAimGuide")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val archiveUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Android could not create the ZIP file.")

        var count = 0
        try {
            resolver.openOutputStream(archiveUri, "w")?.use { output ->
                ZipOutputStream(output).use { zip ->
                    resolver.query(imagesUri, projection, selection, args, MediaStore.Images.Media.DATE_ADDED + " ASC")
                        ?.use { cursor ->
                            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                            while (cursor.moveToNext()) {
                                val id = cursor.getLong(idColumn)
                                val name = cursor.getString(nameColumn) ?: "frame_${id}.jpg"
                                val source = Uri.withAppendedPath(imagesUri, id.toString())
                                resolver.openInputStream(source)?.use { input ->
                                    zip.putNextEntry(ZipEntry(name))
                                    input.copyTo(zip)
                                    zip.closeEntry()
                                    count++
                                }
                            }
                        } ?: error("Could not read the training-frame folder.")
                }
            } ?: error("Could not write the ZIP file.")

            check(count > 0) { "No training frames found. Collect some frames first." }
            val ready = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(archiveUri, ready, null, null)
            return Result(archiveUri, count)
        } catch (error: Exception) {
            resolver.delete(archiveUri, null, null)
            throw error
        }
    }

    fun shareIntent(result: Result): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, result.uri)
            putExtra(Intent.EXTRA_TITLE, "Share PoolAimGuide training frames")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
}
