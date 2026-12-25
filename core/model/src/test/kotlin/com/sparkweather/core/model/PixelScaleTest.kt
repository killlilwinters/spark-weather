package com.sparkweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PixelScaleTest {
    @Test
    fun startsAtTheDesignedLookAndNeverGoesFiner() {
        val default = AppPreferences().pixelSizePx
        assertEquals("1x", PixelScale.label(default))
        assertEquals(0f, PixelScale.position(default), 0f)
        assertEquals(default, PixelScale.atPosition(0f), 0f)
        assertEquals(default, PixelScale.atPosition(-1f), 0f)
    }

    @Test
    fun endsAtFourTimesTheDesignedLook() {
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
    fun isNamedAfterTheDesignedLook() {
        assertEquals("1.5x", PixelScale.label(3f))
        assertEquals("2.5x", PixelScale.label(5f))
        assertEquals("3x", PixelScale.label(6f))
    }
}
