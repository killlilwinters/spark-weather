package com.sparkweather.core.shaders

import com.sparkweather.core.model.PixelScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Rain and snow in the sky move alike on the screen whatever the size of the cells. */
class FallUnitTest {
    @Test
    fun theApprovedLookIsThatOfTheDefaultSize() {
        // One unit is one cell there, so nothing about it changes
        assertEquals(PixelScale.DEFAULT, FALL_UNIT_PX, 0f)
    }

    @Test
    fun nothingThatFallsIsMeasuredInCells() {
        val falling = WEATHER_SKY_AGSL.substringAfter("float2 fallAt = cell * uUnit;")
        assertFalse(Regex("""\bcell\b""").containsMatchIn(falling.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")))
    }
}
