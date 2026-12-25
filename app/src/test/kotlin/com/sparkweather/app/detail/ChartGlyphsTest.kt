package com.sparkweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartGlyphsTest {
    @Test
    fun windComesFromTheNearestOfEightDirections() {
        val from = mapOf(0f to 0, 22f to 0, 23f to 1, 90f to 2, 100f to 2, 292f to 6, 337f to 7, 338f to 0, 360f to 0)
        for ((deg, eighth) in from) assertEquals("$deg", eighth, ChartGlyphs.eighth(deg))
    }
}
