package com.samyak.photofromemoji.engine

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

object EmojiMatcher {

    private const val TARGET_TOTAL_CELLS = 23_500.0
    private const val MIN_COLS = 112
    private const val MAX_COLS = 164
    private const val MIN_ROWS = 96
    private const val MAX_ROWS = 260

    // Tight variety tolerance prevents adjacent skin tiles from jumping across mismatched shades.
    const val QUAD_VARIETY_TOLERANCE_SQ = 56f
    const val FLOATS_PER_TILE = 12
    private const val CHROMA_WEIGHT = 1.65f

    fun calculateAutoGridSize(sourceWidth: Int, sourceHeight: Int): Pair<Int, Int> {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        val aspect = safeH.toDouble() / safeW.toDouble()
        val idealCols = sqrt(TARGET_TOTAL_CELLS / aspect).roundToInt()
        val cols = idealCols.coerceIn(MIN_COLS, MAX_COLS)
        val rows = (cols * aspect).roundToInt().coerceIn(MIN_ROWS, MAX_ROWS)
        return cols to rows
    }

    /**
     * Hue-invariant tone normalization: scales R, G, and B by the same luminance ratio
     * (capped before 255 channel clipping) so fair, olive, tan, and brown skin hues never shift.
     */
    fun autoEnhanceArgbPixels(pixels: IntArray, width: Int, height: Int) {
        val total = width * height
        if (total <= 4 || pixels.size < total) return

        val hist = IntArray(256)
        val rBuf = IntArray(total)
        val gBuf = IntArray(total)
        val bBuf = IntArray(total)
        val lumBuf = IntArray(total)

        for (i in 0 until total) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            val r: Int
            val g: Int
            val b: Int
            if (a == 255) {
                r = (p ushr 16) and 0xFF
                g = (p ushr 8) and 0xFF
                b = p and 0xFF
            } else {
                r = (((p ushr 16) and 0xFF) * a) / 255
                g = (((p ushr 8) and 0xFF) * a) / 255
                b = ((p and 0xFF) * a) / 255
            }
            rBuf[i] = r
            gBuf[i] = g
            bBuf[i] = b
            val lum = ((r * 77 + g * 150 + b * 29) ushr 8).coerceIn(0, 255)
            lumBuf[i] = lum
            hist[lum]++
        }

        val lowTarget = (total * 0.015f).toInt()
        val highTarget = (total * 0.99f).toInt()
        var acc = 0
        var pLow = 0
        var pHigh = 255
        var foundLow = false
        for (v in 0..255) {
            acc += hist[v]
            if (!foundLow && acc >= lowTarget) {
                pLow = v
                foundLow = true
            }
            if (acc >= highTarget) {
                pHigh = v
                break
            }
        }

        val span = (pHigh - pLow).coerceAtLeast(1)
        val gain = (255f / span.toFloat()).coerceIn(1f, 1.22f)
        val offset = if (gain > 1.01f) pLow * 0.55f else 0f

        val lut = IntArray(256) { v ->
            ((v - offset) * gain).roundToInt().coerceIn(0, 255)
        }

        for (i in 0 until total) {
            val oldLum = lumBuf[i]
            if (oldLum <= 0) continue
            val r = rBuf[i]
            val g = gBuf[i]
            val b = bBuf[i]
            val maxCh = maxOf(r, g, b, 1)
            val ratio = (lut[oldLum].toFloat() / oldLum.toFloat())
                .coerceAtMost(255f / maxCh.toFloat())
            rBuf[i] = (r * ratio).roundToInt().coerceIn(0, 255)
            gBuf[i] = (g * ratio).roundToInt().coerceIn(0, 255)
            bBuf[i] = (b * ratio).roundToInt().coerceIn(0, 255)
            lumBuf[i] = ((rBuf[i] * 77 + gBuf[i] * 150 + bBuf[i] * 29) ushr 8).coerceIn(0, 255)
        }

        // Hue-preserving luminance micro-clarity (adds luminance delta equally without shifting R:G:B hue)
        for (y in 0 until height) {
            val rowOff = y * width
            val upOff = if (y > 0) (y - 1) * width else rowOff
            val dnOff = if (y < height - 1) (y + 1) * width else rowOff
            for (x in 0 until width) {
                val idx = rowOff + x
                val lf = if (x > 0) idx - 1 else idx
                val rt = if (x < width - 1) idx + 1 else idx
                val blurLum = (lumBuf[lf] + lumBuf[rt] + lumBuf[upOff + x] + lumBuf[dnOff + x]) ushr 2
                val delta = ((lumBuf[idx] - blurLum) * 28) / 256

                val outR = (rBuf[idx] + delta).coerceIn(0, 255)
                val outG = (gBuf[idx] + delta).coerceIn(0, 255)
                val outB = (bBuf[idx] + delta).coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
    }

    /**
     * Coverage-compensated per-channel + luminance ColorMatrix (`FloatArray(20)`):
     *  - Preserves multi-color emoji features via 72% per-channel diagonal gain (`tC / fgC`)
     *    + 28% luminance shading instead of flattening emojis to monochrome gray
     *  - Compensates for emoji alpha `coverage` so 50%-coverage hands/faces match the exact
     *    perceived brightness of 85%-coverage tiles on `#000000` black (no blotchy dark skin!)
     */
    fun computeTrueColorMatrix(
        targetArgb: Int,
        fgR: Int,
        fgG: Int,
        fgB: Int,
        coverage: Float = 0.78f,
        outMatrix: FloatArray
    ) {
        val tR = ((targetArgb ushr 16) and 0xFF).toFloat()
        val tG = ((targetArgb ushr 8) and 0xFF).toFloat()
        val tB = (targetArgb and 0xFF).toFloat()

        val maxTarget = maxOf(tR, tG, tB)
        // Softly taper coverage boost near 255 so fair skin highlights never clip harsh white.
        val rawCovBoost = (0.78f / coverage.coerceIn(0.36f, 0.88f)).coerceIn(0.95f, 1.42f)
        val headroom = ((255f - maxTarget * 0.75f) / 110f).coerceIn(0.15f, 1f)
        val covBoost = 1f + (rawCovBoost - 1f) * headroom

        val adjTR = (tR * covBoost).coerceAtMost(255f)
        val adjTG = (tG * covBoost).coerceAtMost(255f)
        val adjTB = (tB * covBoost).coerceAtMost(255f)

        val safeFgR = fgR.coerceAtLeast(28).toFloat()
        val safeFgG = fgG.coerceAtLeast(28).toFloat()
        val safeFgB = fgB.coerceAtLeast(28).toFloat()
        val fgLum = (0.2126f * safeFgR + 0.7152f * safeFgG + 0.0722f * safeFgB).coerceAtLeast(28f)

        // 72% per-channel gain preserves internal emoji color contrast; 28% luminance unifies off-hue details.
        val diagWeight = 0.72f
        val lumWeight = 0.28f

        val dR = diagWeight * (adjTR / safeFgR)
        val dG = diagWeight * (adjTG / safeFgG)
        val dB = diagWeight * (adjTB / safeFgB)

        val lR = lumWeight * (adjTR / fgLum)
        val lG = lumWeight * (adjTG / fgLum)
        val lB = lumWeight * (adjTB / fgLum)

        outMatrix.fill(0f)
        outMatrix[0] = dR + lR * 0.2126f
        outMatrix[1] = lR * 0.7152f
        outMatrix[2] = lR * 0.0722f

        outMatrix[5] = lG * 0.2126f
        outMatrix[6] = dG + lG * 0.7152f
        outMatrix[7] = lG * 0.0722f

        outMatrix[10] = lB * 0.2126f
        outMatrix[11] = lB * 0.7152f
        outMatrix[12] = dB + lB * 0.0722f

        outMatrix[18] = 1f
    }

    fun averageQuadArgb(p0: Int, p1: Int, p2: Int, p3: Int): Int {
        val r = (((p0 ushr 16) and 0xFF) + ((p1 ushr 16) and 0xFF) + ((p2 ushr 16) and 0xFF) + ((p3 ushr 16) and 0xFF) + 2) ushr 2
        val g = (((p0 ushr 8) and 0xFF) + ((p1 ushr 8) and 0xFF) + ((p2 ushr 8) and 0xFF) + ((p3 ushr 8) and 0xFF) + 2) ushr 2
        val b = ((p0 and 0xFF) + (p1 and 0xFF) + (p2 and 0xFF) + (p3 and 0xFF) + 2) ushr 2
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun findBestQuadrantIndex(
        targetQuadLab: FloatArray,
        targetOffset: Int,
        paletteQuadLab: FloatArray,
        tileCount: Int,
        cellX: Int,
        cellY: Int
    ): Int {
        require(tileCount > 0) { "Palette must not be empty" }

        val t0L = targetQuadLab[targetOffset]
        val t0A = targetQuadLab[targetOffset + 1]
        val t0B = targetQuadLab[targetOffset + 2]
        val t1L = targetQuadLab[targetOffset + 3]
        val t1A = targetQuadLab[targetOffset + 4]
        val t1B = targetQuadLab[targetOffset + 5]
        val t2L = targetQuadLab[targetOffset + 6]
        val t2A = targetQuadLab[targetOffset + 7]
        val t2B = targetQuadLab[targetOffset + 8]
        val t3L = targetQuadLab[targetOffset + 9]
        val t3A = targetQuadLab[targetOffset + 10]
        val t3B = targetQuadLab[targetOffset + 11]

        var idx0 = 0; var idx1 = 0; var idx2 = 0; var idx3 = 0
        var d0 = Float.MAX_VALUE
        var d1 = Float.MAX_VALUE
        var d2 = Float.MAX_VALUE
        var d3 = Float.MAX_VALUE

        val lw = 1.25f
        val cw = CHROMA_WEIGHT
        var pOff = 0
        for (i in 0 until tileCount) {
            val dl0 = t0L - paletteQuadLab[pOff]
            val da0 = t0A - paletteQuadLab[pOff + 1]
            val db0 = t0B - paletteQuadLab[pOff + 2]
            var d = lw * dl0 * dl0 + cw * (da0 * da0 + db0 * db0)

            if (d < d3) {
                val dl1 = t1L - paletteQuadLab[pOff + 3]
                val da1 = t1A - paletteQuadLab[pOff + 4]
                val db1 = t1B - paletteQuadLab[pOff + 5]
                d += lw * dl1 * dl1 + cw * (da1 * da1 + db1 * db1)

                if (d < d3) {
                    val dl2 = t2L - paletteQuadLab[pOff + 6]
                    val da2 = t2A - paletteQuadLab[pOff + 7]
                    val db2 = t2B - paletteQuadLab[pOff + 8]
                    d += lw * dl2 * dl2 + cw * (da2 * da2 + db2 * db2)

                    if (d < d3) {
                        val dl3 = t3L - paletteQuadLab[pOff + 9]
                        val da3 = t3A - paletteQuadLab[pOff + 10]
                        val db3 = t3B - paletteQuadLab[pOff + 11]
                        d += lw * dl3 * dl3 + cw * (da3 * da3 + db3 * db3)

                        if (d < d0) {
                            d3 = d2; idx3 = idx2
                            d2 = d1; idx2 = idx1
                            d1 = d0; idx1 = idx0
                            d0 = d; idx0 = i
                        } else if (d < d1) {
                            d3 = d2; idx3 = idx2
                            d2 = d1; idx2 = idx1
                            d1 = d; idx1 = i
                        } else if (d < d2) {
                            d3 = d2; idx3 = idx2
                            d2 = d; idx2 = i
                        } else {
                            d3 = d; idx3 = i
                        }
                    }
                }
            }
            pOff += FLOATS_PER_TILE
        }

        val edgeGradient = maxOf(abs(t0L - t3L), abs(t1L - t2L))
        val tolerance = if (edgeGradient > 18f) QUAD_VARIETY_TOLERANCE_SQ * 0.30f else QUAD_VARIETY_TOLERANCE_SQ
        val threshold = d0 + tolerance

        val validCandidates = when {
            tileCount >= 4 && d3 <= threshold -> 4
            tileCount >= 3 && d2 <= threshold -> 3
            tileCount >= 2 && d1 <= threshold -> 2
            else -> 1
        }
        if (validCandidates == 1) return idx0

        val hash = ((cellX * 73856093) xor (cellY * 19349663)) and 0x7FFFFFFF
        return when (hash % validCandidates) {
            0 -> idx0
            1 -> idx1
            2 -> idx2
            else -> idx3
        }
    }
}
