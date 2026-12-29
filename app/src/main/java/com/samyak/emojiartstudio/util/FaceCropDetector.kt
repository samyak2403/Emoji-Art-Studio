package com.samyak.emojiartstudio.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.media.FaceDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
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
 * Uses Android's built-in offline FaceDetector to lock onto the largest frontal face
 * and expand the crop to frame hair, face, and neck for emoji portraits.
 */
object FaceCropDetector {

    private const val MAX_DETECT_DIMENSION = 720
    private const val MAX_FACES = 5
    private const val MIN_CONFIDENCE = 0.3f

    suspend fun detectHairFaceNeckRect(bitmap: Bitmap): NormalizedCropRect? =
        withContext(Dispatchers.Default) {
            runCatching {
                val detectBitmap = prepareRgb565EvenBitmap(bitmap) ?: return@runCatching null
                try {
                    val detector = FaceDetector(detectBitmap.width, detectBitmap.height, MAX_FACES)
                    val faces = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
                    val count = detector.findFaces(detectBitmap, faces)
                    if (count <= 0) return@runCatching null

                    val largest = faces
                        .asSequence()
                        .take(count)
                        .filterNotNull()
                        .filter { it.confidence() >= MIN_CONFIDENCE && it.eyesDistance() > 0f }
                        .maxByOrNull { it.eyesDistance() }
                        ?: return@runCatching null

                    val mid = PointF()
                    largest.getMidPoint(mid)
                    val eyeDist = largest.eyesDistance()

                    val boxLeft = mid.x - eyeDist * 1.15f
                    val boxRight = mid.x + eyeDist * 1.15f
                    val boxTop = mid.y - eyeDist * 1.0f
                    val boxBottom = mid.y + eyeDist * 1.75f

                    val imgW = detectBitmap.width.toFloat().coerceAtLeast(1f)
                    val imgH = detectBitmap.height.toFloat().coerceAtLeast(1f)
                    val fw = (boxRight - boxLeft).coerceAtLeast(1f)
                    val fh = (boxBottom - boxTop).coerceAtLeast(1f)

                    // Expand upward for hair volume, downward for neck, and symmetrically for ears/hair.
                    val left = ((boxLeft - fw * 0.44f) / imgW).coerceIn(0f, 1f)
                    val right = ((boxRight + fw * 0.44f) / imgW).coerceIn(0f, 1f)
                    val top = ((boxTop - fh * 0.62f) / imgH).coerceIn(0f, 1f)
                    val bottom = ((boxBottom + fh * 0.44f) / imgH).coerceIn(0f, 1f)

                    if (right - left < 0.08f || bottom - top < 0.08f) return@runCatching null
                    NormalizedCropRect(left = left, top = top, right = right, bottom = bottom)
                } finally {
                    if (detectBitmap !== bitmap) detectBitmap.recycle()
                }
            }.getOrNull()
        }

    /**
     * FaceDetector requires RGB_565 and an even width; downscale large images for speed.
     */
    private fun prepareRgb565EvenBitmap(source: Bitmap): Bitmap? {
        if (source.width < 2 || source.height < 2) return null
        val maxDim = max(source.width, source.height)
        val scale = if (maxDim > MAX_DETECT_DIMENSION) {
            MAX_DETECT_DIMENSION.toFloat() / maxDim.toFloat()
        } else {
            1f
        }
        var targetW = (source.width * scale).roundToInt().coerceAtLeast(2)
        if (targetW % 2 != 0) targetW -= 1
        val targetH = (source.height * scale).roundToInt().coerceAtLeast(2)

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            source,
            null,
            android.graphics.Rect(0, 0, targetW, targetH),
            paint
        )
        return out
    }
}
