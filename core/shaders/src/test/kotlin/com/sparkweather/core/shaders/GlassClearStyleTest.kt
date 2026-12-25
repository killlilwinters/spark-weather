package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassClearStyleTest {
    @Test
    fun coarsePixelsAreSoftEnough() {
        val fine = GlassClearStyle.softness(0f, 0.57f)
        val middle = GlassClearStyle.softness(0f, 1f)
        val coarse = GlassClearStyle.softness(0f, 1.43f)
        assertTrue(fine > middle && middle > coarse)
        assertEquals(0.04f, coarse, 1e-4f)
    }

    @Test
    fun softnessIsAShareAtEverySetting() {
        for (tint in 0..10) for (cell in 1..30) {
            assertTrue(GlassClearStyle.softness(tint / 10f, cell / 10f) in 0f..1f)
        }
    }
}
