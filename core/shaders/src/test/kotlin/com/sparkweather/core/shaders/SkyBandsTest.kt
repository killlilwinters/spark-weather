package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun finishedBandsMatchOnlyTheirOwnTickAndNeverFreezeLaterRestingTicks() {
        val state = SkyBandState()
        val swipeTick = 1_000_000_000L
        state.begin(gridW = 540, gridH = 1080, count = 3, tick = swipeTick)
        assertTrue(state.markPainted())
        assertFalse(state.isReady)
        assertFalse(state.isReadyFor(swipeTick))
        assertTrue(state.markPainted())
        assertFalse(state.isReady)
        assertTrue(state.markPainted())
        assertTrue(state.isReady)
        assertTrue(state.isReadyFor(swipeTick))

        // After a swipe ends, the next tick runs at rest (single-frame): the old bands must not
        // be reused for it, even before giveUp() runs.
        val restTick = 1_038_000_000L
        assertFalse(state.isReadyFor(restTick))
        assertTrue(state.giveUp())
        assertFalse(state.isReady)
        assertFalse(state.isReadyFor(swipeTick))
        assertFalse(state.isReadyFor(restTick))
    }

    @Test
    fun startingNewBandsOrGivingUpClearsReadyState() {
        val state = SkyBandState()
        state.begin(gridW = 540, gridH = 1080, count = 2, tick = 10L)
        assertTrue(state.markPainted())
        assertTrue(state.markPainted())
        assertTrue(state.isReadyFor(10L))

        // Starting the next banded tick clears readiness until all its bands finish
        state.begin(gridW = 540, gridH = 1080, count = 2, tick = 20L)
        assertFalse(state.isReady)
        assertFalse(state.isReadyFor(10L))
        assertFalse(state.isReadyFor(20L))

        // Giving up mid-paint stops remaining bands from claiming completion
        assertTrue(state.markPainted())
        assertTrue(state.giveUp())
        assertFalse(state.markPainted())
        assertFalse(state.isReady)
    }
}
