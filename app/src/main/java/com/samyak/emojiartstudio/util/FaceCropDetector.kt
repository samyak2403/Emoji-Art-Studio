package com.samyak.emojiartstudio.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.media.FaceDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/**
 * Offline FOSS face detector backed by Android's built-in [android.media.FaceDetector].
 * Detects upright frontal faces and expands the crop around the eye midpoint to frame
 * hair, face, and neck. Tilted, profile, or faceless photos safely return null so the
 * crop screen falls back to the full photo for manual adjustment.
 */
object FaceCropDetector {

    private const val MAX_FACES = 5
    private const val MAX_WORK_DIMENSION = 720
    private const val MIN_CONFIDENCE = 0.30f

    suspend fun detectHairFaceNeckRect(bitmap: Bitmap): NormalizedCropRect? =
        withContext(Dispatchers.Default) {
            runCatching {
                if (bitmap.isRecycled || bitmap.width < 2 || bitmap.height < 2) {
                    return@runCatching null
                }

                val rgb565 = createRgb565WorkBitmap(bitmap) ?: return@runCatching null
                try {
                    val workW = rgb565.width
                    val workH = rgb565.height
                    val faces = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
                    val foundCount = FaceDetector(workW, workH, MAX_FACES).findFaces(rgb565, faces)
                    if (foundCount <= 0) return@runCatching null

                    val bestFace = faces
                        .take(foundCount)
                        .filterNotNull()
                        .filter { it.confidence() >= MIN_CONFIDENCE && it.eyesDistance() > 0f }
                        .maxByOrNull { it.eyesDistance() * it.confidence() }
                        ?: return@runCatching null

                    val mid = PointF()
                    bestFace.getMidPoint(mid)
                    val eyeDist = bestFace.eyesDistance()

                    // Expand generously around the eye midpoint to include hair volume, full face, and neck.
                    val halfWidth = eyeDist * 1.75f
                    val topOffset = eyeDist * 1.95f
                    val bottomOffset = eyeDist * 2.45f

                    val left = ((mid.x - halfWidth) / workW).coerceIn(0f, 1f)
                    val right = ((mid.x + halfWidth) / workW).coerceIn(0f, 1f)
                    val top = ((mid.y - topOffset) / workH).coerceIn(0f, 1f)
                    val bottom = ((mid.y + bottomOffset) / workH).coerceIn(0f, 1f)

                    if (right - left < 0.08f || bottom - top < 0.08f) return@runCatching null
                    NormalizedCropRect(left = left, top = top, right = right, bottom = bottom)
                } finally {
                    if (!rgb565.isRecycled) rgb565.recycle()
                }
            }.getOrNull()
        }

    /**
     * [android.media.FaceDetector] strictly requires [Bitmap.Config.RGB_565] and an even width.
     */
    private fun createRgb565WorkBitmap(source: Bitmap): Bitmap? {
        val srcW = source.width
        val srcH = source.height
        val maxSide = maxOf(srcW, srcH)
        val scale = if (maxSide > MAX_WORK_DIMENSION) {
            MAX_WORK_DIMENSION.toFloat() / maxSide
        } else {
            1f
        }

        // Round width down to the nearest even integer >= 2 as required by FaceDetector.
        val rawW = (srcW * scale).roundToInt().coerceAtLeast(2)
        val targetW = if (rawW % 2 == 0) rawW else (rawW - 1).coerceAtLeast(2)
        val targetH = (srcH * (targetW.toFloat() / srcW)).roundToInt().coerceAtLeast(2)

        val workBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
        val canvas = Canvas(workBitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(source, null, RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()), paint)
        return workBitmap
    }
}
