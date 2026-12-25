package com.sunsetweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSwitchMotionTest {
    /** Runs until nothing moves; returns the number of frames. */
    private fun GlassSwitchMotion.settle(target: Float, isPressed: Boolean = false): Int {
        var frames = 1
        while (advance(target, isPressed, isDragged = false, isCalm = false, seconds = 1 / 60f)) {
            assertTrue("never settles", frames++ < 120)
        }
        return frames
    }

    @Test
    fun `a tap lifts the thumb, carries it over and lands it exactly`() {
        val motion = GlassSwitchMotion(isOn = false)
        var highest = 0f
        repeat(8) {
            motion.advance(1f, isPressed = false, isDragged = false, isCalm = false, seconds = 1 / 60f)
            highest = maxOf(highest, motion.lifted)
        }
        assertTrue("a lens on the way", highest > 0.6f)
        motion.settle(1f)
        assertEquals(1f, motion.position, 0f)
        assertEquals("no shader at rest", 0f, motion.lifted, 0f)
    }

    @Test
    fun `holding still needs no frames but keeps the lens up`() {
        val motion = GlassSwitchMotion(isOn = true)
        motion.settle(1f, isPressed = true)
        assertEquals(1f, motion.lifted, 0f)
    }

    @Test
    fun `turning back on the way keeps the speed`() {
        val motion = GlassSwitchMotion(isOn = false)
        repeat(5) { motion.advance(1f, isPressed = false, isDragged = false, isCalm = false, seconds = 1 / 60f) }
        val before = motion.position
        motion.advance(0f, isPressed = false, isDragged = false, isCalm = false, seconds = 0.002f)
        assertTrue(motion.position > before)
        motion.settle(0f)
        assertEquals(0f, motion.position, 0f)
    }

    @Test
    fun `release goes by place, unless it was a flick`() {
        assertFalse(GlassSwitchMotion.landsOn(0.4f, 0f))
        assertTrue(GlassSwitchMotion.landsOn(0.6f, 0f))
        assertTrue(GlassSwitchMotion.landsOn(0.2f, 6f))
        assertFalse(GlassSwitchMotion.landsOn(0.8f, -6f))
    }

    @Test
    fun `the thumb gives a little past its ends`() {
        assertEquals(0.5f, GlassSwitchMotion.resisted(0.5f), 0f)
        assertTrue(GlassSwitchMotion.resisted(9f) in 1.1f..1.16f)
        assertTrue(GlassSwitchMotion.resisted(-9f) in -0.16f..-0.1f)
    }
}
