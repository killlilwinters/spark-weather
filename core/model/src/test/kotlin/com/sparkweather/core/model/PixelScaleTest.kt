package com.sparkweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PixelScaleTest {
    @Test
    fun aNewInstallShowsTwoAndAHalf() {
        val default = AppPreferences().pixelSizePx
        assertEquals("2.5x", PixelScale.label(default))
        assertEquals(default, PixelScale.atPosition(PixelScale.position(default)), 0f)
    }

    @Test
    fun neverGoesFinerThanOne() {
        assertEquals("1x", PixelScale.label(PixelScale.atPosition(0f)))
        assertEquals("1x", PixelScale.label(PixelScale.atPosition(-1f)))
    }

    @Test
    fun endsAtFourTimesTheFinest() {
        assertEquals("4x", PixelScale.label(PixelScale.atPosition(1f)))
        assertEquals("4x", PixelScale.label(PixelScale.clean(100f)))
    }

    @Test
    fun everyStopIsWholeAndSurvivesTheSlider() {
        for (step in 0..100) {
            val px = PixelScale.atPosition(step / 100f)
            assertEquals(0f, px % 1f, 0f)
            assertEquals(px, PixelScale.atPosition(PixelScale.position(px)), 0f)
        }
    }

    @Test
    fun isNamedAfterTheFinest() {
        assertEquals("1.5x", PixelScale.label(3f))
        assertEquals("2.5x", PixelScale.label(5f))
        assertEquals("3x", PixelScale.label(6f))
    }
}
