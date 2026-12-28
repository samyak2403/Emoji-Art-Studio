package com.samyak.photofromemoji.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiMosaicEngineTest {

    @Test
    fun autoGridSizeAdaptsToPortraitAndSquareAspectRatios() {
        val (sqCols, sqRows) = EmojiMatcher.calculateAutoGridSize(1000, 1000)
        assertEquals(sqCols, sqRows)
        assertTrue(sqCols >= 140)

        val (pCols, pRows) = EmojiMatcher.calculateAutoGridSize(900, 1200)
        assertTrue(pRows > pCols)
        assertEquals(4f / 3f, pRows.toFloat() / pCols.toFloat(), 0.03f)
    }

    @Test
    fun quadrantMatcherPicksDirectionalEdgeEmoji() {
        val palette = floatArrayOf(
            10f, 0f, 0f,  90f, 0f, 0f,  10f, 0f, 0f,  90f, 0f, 0f,
            90f, 0f, 0f,  10f, 0f, 0f,  90f, 0f, 0f,  10f, 0f, 0f,
            50f, 0f, 0f,  50f, 0f, 0f,  50f, 0f, 0f,  50f, 0f, 0f
        )
        val targetLeftDarkRightBright = floatArrayOf(
            12f, 0f, 0f,  88f, 0f, 0f,  11f, 0f, 0f,  89f, 0f, 0f
        )
        val picked = EmojiMatcher.findBestQuadrantIndex(
            targetQuadLab = targetLeftDarkRightBright,
            targetOffset = 0,
            paletteQuadLab = palette,
            tileCount = 3,
            cellX = 5,
            cellY = 8
        )
        assertEquals(0, picked)
    }

    @Test
    fun pictorialLibraryPaletteExcludesNoisyFlagsAndSymbols() {
        val glyphs = EmojiPalette.glyphs
        assertTrue(glyphs.size > 2400)
        assertTrue("😂" in glyphs)
        assertTrue("🥑" in glyphs)
        assertTrue("❤️" in glyphs)
        assertFalse("🇺🇸" in glyphs)
        assertFalse("🚾" in glyphs)
        assertFalse("🚻" in glyphs)
        assertFalse("♑" in glyphs)
    }

    @Test
    fun trueColorMatrixMatchesTargetRgbAndBoostsBrightHighlights() {
        val m = FloatArray(20)
        val brightPeach = (0xFF shl 24) or (240 shl 16) or (180 shl 8) or 150
        EmojiMatcher.computeTrueColorMatrix(brightPeach, 100, 100, 100, 0.78f, m)
        val outR = m[0] * 100f + m[1] * 100f + m[2] * 100f
        val outG = m[5] * 100f + m[6] * 100f + m[7] * 100f
        val outB = m[10] * 100f + m[11] * 100f + m[12] * 100f
        assertEquals(240f, outR, 6f)
        assertEquals(180f, outG, 6f)
        assertEquals(150f, outB, 6f)
        assertEquals(1f, m[18], 0.001f)

        // Low-coverage emoji (0.48) receives extra brightness compensation vs high-coverage (0.85)
        val mLowCov = FloatArray(20)
        val mHighCov = FloatArray(20)
        val midSkin = (0xFF shl 24) or (195 shl 16) or (142 shl 8) or 112
        EmojiMatcher.computeTrueColorMatrix(midSkin, 195, 142, 112, 0.48f, mLowCov)
        EmojiMatcher.computeTrueColorMatrix(midSkin, 195, 142, 112, 0.85f, mHighCov)
        val rLow = mLowCov[0] * 195f + mLowCov[1] * 142f + mLowCov[2] * 112f
        val rHigh = mHighCov[0] * 195f + mHighCov[1] * 142f + mHighCov[2] * 112f
        assertTrue("Low-coverage skin tile must brighten to compensate black surround", rLow > rHigh)

        // Warm skin cell prefers skin-hue emoji over equal-lightness neutral gray object
        val skinVsGrayPalette = floatArrayOf(
            // Tile 0: neutral gray building (L=72, a=0, b=0)
            72f, 0f, 0f,  72f, 0f, 0f,  72f, 0f, 0f,  72f, 0f, 0f,
            // Tile 1: warm peach skin emoji (L=70, a=13, b=21)
            70f, 13f, 21f,  70f, 13f, 21f,  70f, 13f, 21f,  70f, 13f, 21f
        )
        val skinTarget = floatArrayOf(
            72f, 12f, 20f,  72f, 12f, 20f,  72f, 12f, 20f,  72f, 12f, 20f
        )
        assertEquals(1, EmojiMatcher.findBestQuadrantIndex(skinTarget, 0, skinVsGrayPalette, 2, 0, 0))

        // Deep shadow melts cleanly to near-zero
        EmojiMatcher.computeTrueColorMatrix(0xFF020202.toInt(), 180, 140, 100, 0.78f, m)
        val darkOut = m[0] * 180f + m[1] * 140f + m[2] * 100f
        assertTrue("Deep shadow should fade near 0 (got $darkOut)", darkOut <= 4f)
    }

    @Test
    fun hueInvariantExposureNeverClipsWarmSkinIntoGreenishShift() {
        val m = FloatArray(20)
        // Warm golden-peach skin close to bright highlight + slightly lower coverage than reference
        val skin = (0xFF shl 24) or (220 shl 16) or (156 shl 8) or 120
        EmojiMatcher.computeTrueColorMatrix(
            targetArgb = skin,
            fgR = 140,
            fgG = 140,
            fgB = 140,
            coverage = 0.36f,
            outMatrix = m,
            referenceCoverage = 0.46f
        )
        val outR = m[0] * 140f + m[1] * 140f + m[2] * 140f
        val outG = m[5] * 140f + m[6] * 140f + m[7] * 140f
        val outB = m[10] * 140f + m[11] * 140f + m[12] * 140f
        assertTrue("Red must not overflow 255", outR <= 255.1f)
        assertEquals(156f / 220f, outG / outR, 0.005f)
        assertEquals(120f / 220f, outB / outR, 0.005f)
    }

    @Test
    fun cleanPortraitPaletteFocusesOnSimpleShapes() {
        val clean = EmojiPalette.cleanPortraitGlyphs
        assertTrue(clean.size >= 80)
        assertTrue("❤️" in clean)
        assertTrue("😊" in clean)
        assertTrue("🔴" in clean)
        assertTrue("⭐" in clean)
        assertFalse("🇺🇸" in clean)
        assertFalse("💩" in clean)
        assertFalse("💀" in clean)
        assertFalse("💯" in clean)
        assertFalse("🥑" in clean)
    }
}
