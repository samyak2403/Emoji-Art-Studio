package com.samyak.emojiartstudio.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/**
 * Safely decodes user-selected images into bounded software ARGB_8888 bitmaps
 * with EXIF orientation applied. Prevents OOM crashes on high-megapixel photos.
 */
object ImageLoader {

    private const val MAX_WORKING_DIMENSION = 2400

    suspend fun decodeScaledBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = MAX_WORKING_DIMENSION
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decodeWithImageDecoder(context, uri, maxDimension)
            } else {
                decodeLegacy(context, uri, maxDimension)
            }
        }
    }

    private fun decodeWithImageDecoder(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val largest = maxOf(w, h)
            if (largest > maxDimension) {
                val scale = maxDimension.toFloat() / largest.toFloat()
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1)
                )
            }
        }
    }

    private fun decodeLegacy(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to open image stream")

        // Pass 1: Read bounds only (decodeByteArray intentionally returns null with inJustDecodeBounds).
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) error("Invalid image dimensions")

        // Pass 2: Decode with safe power-of-two sample size.
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(rawW, rawH, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("Unable to decode image")

        // Read EXIF orientation from the already-loaded bytes.
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyOrientationAndCap(decoded, orientation, maxDimension)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = maxOf(width, height)
        while (largest / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun applyOrientationAndCap(
        source: Bitmap,
        orientation: Int,
        maxDim: Int
    ): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }

        val currentMax = maxOf(source.width, source.height)
        if (currentMax > maxDim) {
            val scale = maxDim.toFloat() / currentMax.toFloat()
            matrix.postScale(scale, scale)
        }

        if (matrix.isIdentity) return source

        val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (transformed != source) {
            source.recycle()
        }
        return transformed
    }
}
