package com.samyak.emojiartstudio.engine

import kotlin.math.cbrt
import kotlin.math.pow

/**
 * Fast, exact sRGB -> CIELAB (D65) color conversion and perceptual distance math.
 */
object ColorSpace {

    private val srgbToLinear = FloatArray(256) { i ->
        val s = i / 255f
        if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    private const val REF_X = 0.95047f
    private const val REF_Y = 1.00000f
    private const val REF_Z = 1.08883f

    const val LIGHTNESS_WEIGHT = 1.45f

    fun argbToLab(argb: Int, outLab: FloatArray) {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        rgbToLab(r, g, b, outLab)
    }

    fun rgbToLab(r: Int, g: Int, b: Int, outLab: FloatArray) {
        val lr = srgbToLinear[r.coerceIn(0, 255)]
        val lg = srgbToLinear[g.coerceIn(0, 255)]
        val lb = srgbToLinear[b.coerceIn(0, 255)]

        val x = (lr * 0.4124564f + lg * 0.3575761f + lb * 0.1804375f) / REF_X
        val y = (lr * 0.2126729f + lg * 0.7151522f + lb * 0.0721750f) / REF_Y
        val z = (lr * 0.0193339f + lg * 0.1191920f + lb * 0.9503041f) / REF_Z

        val fx = pivotXyz(x)
        val fy = pivotXyz(y)
        val fz = pivotXyz(z)

        outLab[0] = (116f * fy - 16f).coerceIn(0f, 100f)
        outLab[1] = 500f * (fx - fy)
        outLab[2] = 200f * (fy - fz)
    }

    private fun pivotXyz(t: Float): Float {
        return if (t > 0.008856f) {
            cbrt(t.toDouble()).toFloat()
        } else {
            7.787f * t + 16f / 116f
        }
    }

    fun weightedDistanceSq(
        l1: Float, a1: Float, b1: Float,
        l2: Float, a2: Float, b2: Float
    ): Float {
        val dl = l1 - l2
        val da = a1 - a2
        val db = b1 - b2
        return LIGHTNESS_WEIGHT * dl * dl + da * da + db * db
    }
}
