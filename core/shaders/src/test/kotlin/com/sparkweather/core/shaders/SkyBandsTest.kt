package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyBandsTest {
    @Test
    fun bandsCoverEveryRowOnce() {
        for (rows in listOf(1, 2, 7, 1080, 1600)) for (count in 1..SkyBands.MAX_BANDS) {
            val bands = SkyBands.split(rows, count)
            assertEquals((0 until rows).toList(), bands.flatten())
            val heights = bands.map { it.count() }
            assertTrue(heights.max() - heights.min() <= 1)
        }
    }

    @Test
    fun aTickHasOneBandForEachOfItsFrames() {
        assertEquals(3, SkyBands.countFor(60f))
        assertEquals(4, SkyBands.countFor(90f))
        assertEquals(5, SkyBands.countFor(120f))
        // The last band is painted before the next tick is due
        for (rate in listOf(60f, 90f, 120f, 144f)) {
            assertTrue((SkyBands.countFor(rate) - 1) * 1000f / rate < SKY_TICK_MS)
        }
    }
}
