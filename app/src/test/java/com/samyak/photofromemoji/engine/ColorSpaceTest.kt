package com.samyak.photofromemoji.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSpaceTest {

    @Test
    fun blackMapsToZeroLightness() {
        val lab = FloatArray(3)
        ColorSpace.rgbToLab(0, 0, 0, lab)
        assertEquals(0f, lab[0], 0.1f)
        assertEquals(0f, lab[1], 0.1f)
        assertEquals(0f, lab[2], 0.1f)
    }

    @Test
    fun whiteMapsToFullLightness() {
        val lab = FloatArray(3)
        ColorSpace.rgbToLab(255, 255, 255, lab)
        assertEquals(100f, lab[0], 0.2f)
        assertEquals(0f, lab[1], 0.2f)
        assertEquals(0f, lab[2], 0.2f)
    }

    @Test
    fun warmRedCloserToOrangeThanBlue() {
        val red = FloatArray(3)
        val orange = FloatArray(3)
        val blue = FloatArray(3)
        ColorSpace.rgbToLab(220, 40, 30, red)
        ColorSpace.rgbToLab(240, 130, 30, orange)
        ColorSpace.rgbToLab(30, 70, 220, blue)

        val dWarm = ColorSpace.weightedDistanceSq(red[0], red[1], red[2], orange[0], orange[1], orange[2])
        val dCool = ColorSpace.weightedDistanceSq(red[0], red[1], red[2], blue[0], blue[1], blue[2])
        assertTrue(dWarm < dCool)
    }
}
