package com.autolog.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

object ImageUtils {

    class ImageReadException(val userMessage: String) : Exception(userMessage)

    fun prepareJpegForUpload(context: Context, uri: Uri): ByteArray = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = context.contentResolver.openInputStream(uri)
        if (boundsStream == null) {
            throw ImageReadException(
                "Это фото недоступно на устройстве. Сохраните его в память телефона и попробуйте снова"
            )
        }
        boundsStream.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= 1600 || bounds.outHeight / (sampleSize * 2) >= 1600) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decodeStream = context.contentResolver.openInputStream(uri)
        if (decodeStream == null) {
            throw ImageReadException(
                "Это фото недоступно на устройстве. Сохраните его в память телефона и попробуйте снова"
            )
        }
        val source = decodeStream.use {
            BitmapFactory.decodeStream(it, null, options)
        }
        if (source == null) {
            throw ImageReadException(
                "Формат этого фото не поддерживается. Выберите фото в JPEG или PNG"
            )
        }

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val rotation = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val rotated = if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }

        val maxSide = maxOf(rotated.width, rotated.height)
        val finalBitmap = if (maxSide > 1600) {
            val scale = 1600f / maxSide
            Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * scale).toInt().coerceAtLeast(1),
                (rotated.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            rotated
        }

        val output = ByteArrayOutputStream()
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)
        output.toByteArray()
    }.getOrThrow()
}
