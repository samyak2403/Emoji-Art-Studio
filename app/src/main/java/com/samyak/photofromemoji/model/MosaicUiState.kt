package com.samyak.photofromemoji.model

import android.graphics.Bitmap
import com.samyak.photofromemoji.util.NormalizedCropRect

sealed interface MosaicUiState {
    data object Empty : MosaicUiState

    data class Cropping(
        val sourceBitmap: Bitmap,
        val detectedFaceRect: NormalizedCropRect? = null,
        val isDetectingFace: Boolean = true,
        val faceNotFound: Boolean = false,
        val previousResult: MosaicResult? = null,
        val previousSource: Bitmap? = null
    ) : MosaicUiState

    data class Generating(
        val progress: Float,
        val statusLabel: String,
        val sourceBitmap: Bitmap? = null,
        val previewParticles: ProcessingParticles? = null,
        val previousResult: MosaicResult? = null
    ) : MosaicUiState

    data class Ready(
        val sourceBitmap: Bitmap,
        val result: MosaicResult,
        val isLoupeEnabled: Boolean = false,
        val isExporting: Boolean = false
    ) : MosaicUiState

    data class Error(
        val message: String,
        val previousResult: MosaicResult? = null
    ) : MosaicUiState
}
