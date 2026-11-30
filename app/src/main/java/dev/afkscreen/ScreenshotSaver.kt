package dev.afkscreen

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ScreenshotSaver {
    suspend fun savePng(context: Context, compressedImage: ByteArray): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val bitmap = BitmapFactory.decodeByteArray(compressedImage, 0, compressedImage.size)
                    ?: throw IllegalStateException("The backend returned an unreadable screenshot.")
                try {
                    val name = "AFK-Screen-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.png"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AFK Screen")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore did not create an image entry.")
                    try {
                        val output = resolver.openOutputStream(uri)
                            ?: throw IllegalStateException("Could not open the screenshot output stream.")
                        output.use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                                "PNG screenshot encoding failed."
                            }
                        }
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        Result.success("Saved screenshot to Pictures/AFK Screen/$name")
                    } catch (error: Exception) {
                        resolver.delete(uri, null, null)
                        throw error
                    }
                } finally {
                    bitmap.recycle()
                }
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
}
