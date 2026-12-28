package com.samyak.photofromemoji.model

/**
 * Compact, bitmap-free floating-heart particle cloud sampled from the user's cropped photo
 * for the live processing assembly animation and seamless lock-in reveal.
 */
class ProcessingParticles(
    val aspectRatio: Float,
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
    val scales: FloatArray
) {
    val count: Int get() = targetNormX.size
}
