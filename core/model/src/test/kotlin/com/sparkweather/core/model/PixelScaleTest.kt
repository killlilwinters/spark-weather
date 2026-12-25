package com.sparkweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PixelScaleTest {
    private val densities = listOf(1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f, 4f)

    @Test
    fun startsAtTheDesignedLookAndNeverGoesFiner() {
        val default = AppPreferences().pixelSizePx
        assertEquals(2f, default, 0f)
        for (density in densities) {
            val scale = PixelScale.forDensity(density)
            assertEquals(0f, scale.position(default), 0f)
            assertEquals(default, scale.atPosition(0f), 0f)
            assertEquals(default, scale.atPosition(-1f), 0f)
        }
    }

    @Test
    fun stopsBeforeRoundThingsTurnSquare() {
        assertEquals(5f, PixelScale.forDensity(2.75f).atPosition(1f), 0f)
        assertEquals(6f, PixelScale.forDensity(3.5f).atPosition(1f), 0f)
        for (density in densities) assert(PixelScale.forDensity(density).atPosition(1f) / density < 2.2f)
    }

    @Test
    fun everyStopIsWholeAndSurvivesTheSlider() {
        for (density in densities) {
            val scale = PixelScale.forDensity(density)
            for (step in 0..100) {
                val px = scale.atPosition(step / 100f)
                assertEquals(0f, px % 1f, 0f)
                assertEquals(px, scale.atPosition(scale.position(px)), 0f)
            }
        }
    }

    @Test
    fun isNamedAfterTheDesignedLook() {
        assertEquals("1x", PixelScale.label(2f))
        assertEquals("1.5x", PixelScale.label(3f))
        assertEquals("2.5x", PixelScale.label(5f))
    }
}
