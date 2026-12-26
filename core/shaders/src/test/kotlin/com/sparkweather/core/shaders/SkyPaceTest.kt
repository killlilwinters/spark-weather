package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyPaceTest {
    private val pace = SkyPace()

    private fun sky(y: Float, light: Float = 1f, shown: Float = 1f) = SkyFrame().apply {
        discX = 0.6f
        discY = y
        discLight = light
        discShown = shown
    }

    private fun follow(y: Float, crosses: Boolean = true, light: Float = 1f, shown: Float = 1f): Boolean {
        pace.follow(crosses, sky(y, light, shown))
        return pace.isHurried
    }

    @Test
    fun aSettingSunIsPaintedMoreOftenInFewerBands() {
        follow(0.2f)
        assertTrue(follow(0.22f))
        assertEquals(2, pace.bands(isMoving = true, refreshRate = 60f))
        assertEquals(3, pace.bands(isMoving = true, refreshRate = 90f))
        assertEquals(4, pace.bands(isMoving = true, refreshRate = 120f))
        assertEquals(0L, pace.pauseMs(0L))
        // Also on its way after the finger has gone, and never the whole sky in one frame
        assertEquals(2, pace.bands(isMoving = false, refreshRate = 60f))
    }

    @Test
    fun aHeldPageKeepsTheUsualPace() {
        follow(0.2f)
        follow(0.25f)
        assertFalse(follow(0.25f))
        assertEquals(SkyBands.countFor(60f), pace.bands(isMoving = true, refreshRate = 60f))
        assertEquals(1, pace.bands(isMoving = false, refreshRate = 60f))
        assertEquals(SKY_TICK_MS - 10L, pace.pauseMs(10L))
        assertEquals(0L, pace.pauseMs(50L))
    }

    @Test
    fun aSlowFingerAddsUp() {
        follow(0.2f)
        val hurried = (1..10).count { follow(0.2f + it * SkyPace.DISC_STEP * 0.4f) }
        assertTrue("$hurried", hurried in 2..5)
    }

    @Test
    fun nothingIsHurriedWithoutADiscToSee() {
        follow(0.2f)
        assertFalse(follow(0.3f, crosses = false))
        follow(0.2f)
        assertFalse(follow(0.3f, light = 0f))
        follow(0.2f)
        assertFalse(follow(0.3f, shown = 0f))
        // The moon takes over far from where the sun was: that is no movement
        follow(0.8f)
        follow(0.8f, light = 0f)
        assertFalse(follow(0.2f))
    }
}
