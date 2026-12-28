package com.samyak.emojiartstudio.model

import android.graphics.Bitmap

/**
 * Precomputed multicolor heart banner plus deterministic floating-dust particle data
 * for the Home Screen's 2.5-second assembly animation and subtle post-settle shimmer.
 */
class BannerAsset(
    val bitmap: Bitmap,
    val cols: Int,
    val rows: Int,
    val targetNormX: FloatArray,
    val targetNormY: FloatArray,
    val colors: IntArray,
    val startOffsetX: FloatArray,
    val startOffsetY: FloatArray,
    val arcCurveX: FloatArray,
    val arcCurveY: FloatArray,
    val delays: FloatArray,
    val scales: FloatArray,
    val shimmerIndices: IntArray,
    val shimmerPhases: FloatArray
) {
    val particleCount: Int get() = targetNormX.size
}
