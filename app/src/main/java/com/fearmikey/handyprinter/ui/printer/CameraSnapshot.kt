package com.fearmikey.handyprinter.ui.printer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Folder under the shared Pictures collection that camera snapshots go to. */
internal const val SNAPSHOT_RELATIVE_PATH = "Pictures/HandyPrinter"

/**
 * Snapshots need MediaStore's RELATIVE_PATH / IS_PENDING (Android 10+), which write to shared
 * storage without a storage permission. Below that the button is hidden.
 */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
internal fun snapshotSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/** `HandyPrinter_<printer>_<yyyyMMdd_HHmmss>.jpg`, with the printer name reduced to safe characters. */
internal fun snapshotFileName(printerName: String, timeMillis: Long, locale: Locale = Locale.ROOT): String {
    val name = printerName.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(40)
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", locale).format(Date(timeMillis))
    return if (name.isEmpty()) "HandyPrinter_$stamp.jpg" else "HandyPrinter_${name}_$stamp.jpg"
}

/**
 * Writes [bitmap] as a JPEG to Pictures/HandyPrinter. The row stays pending (hidden from other
 * apps) until the file is complete and is deleted again if writing fails. Returns the new image's
 * content URI, or null on failure.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal suspend fun saveSnapshot(context: Context, bitmap: Bitmap, displayName: String): Uri? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, SNAPSHOT_RELATIVE_PATH)
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: return@withContext null
    try {
        val written = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } ?: false
        check(written) { "JPEG encoding failed" }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        uri
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        null
    }
}
