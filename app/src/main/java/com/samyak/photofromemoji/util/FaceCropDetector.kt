package com.samyak.photofromemoji.util

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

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
 * Bundled offline ML Kit face detector that locks onto the largest face and expands
 * the crop generously to frame hair, face, and neck for crisp emoji portraits.
 */
object FaceCropDetector {

    private val detector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun detectHairFaceNeckRect(bitmap: Bitmap): NormalizedCropRect? =
        withContext(Dispatchers.Default) {
            runCatching {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val faces = suspendCancellableCoroutine { cont ->
                    detector.process(inputImage)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                        .addOnCanceledListener {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                }
                val largest = faces.maxByOrNull { f ->
                    f.boundingBox.width().toLong() * f.boundingBox.height().toLong()
                } ?: return@runCatching null

                val box = largest.boundingBox
                val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
                val imgH = bitmap.height.toFloat().coerceAtLeast(1f)
                val fw = box.width().toFloat().coerceAtLeast(1f)
                val fh = box.height().toFloat().coerceAtLeast(1f)

                // Expand generously upward for hair volume, downward for neck, and symmetrically for ears/hair.
                val left = ((box.left - fw * 0.44f) / imgW).coerceIn(0f, 1f)
                val right = ((box.right + fw * 0.44f) / imgW).coerceIn(0f, 1f)
                val top = ((box.top - fh * 0.62f) / imgH).coerceIn(0f, 1f)
                val bottom = ((box.bottom + fh * 0.44f) / imgH).coerceIn(0f, 1f)

                if (right - left < 0.08f || bottom - top < 0.08f) return@runCatching null
                NormalizedCropRect(left = left, top = top, right = right, bottom = bottom)
            }.getOrNull()
        }
}
