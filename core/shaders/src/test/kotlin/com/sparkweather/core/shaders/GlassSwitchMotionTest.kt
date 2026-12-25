package com.sparkweather.core.shaders

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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

    /** A switch that follows [goal] on a clock of its own. */
    private class Following(goal: SwitchGoal) {
        var goal by mutableStateOf(goal)
        val motion = GlassSwitchMotion(goal.target > 0.5f)
        val clock = BroadcastFrameClock()
        var drawn = 0
        private var nanos = 0L

        /** One frame of the screen, with what the finger did before it. */
        suspend fun frame(next: SwitchGoal = goal) {
            goal = next
            Snapshot.sendApplyNotifications()
            repeat(5) { yield() }
            nanos += 16_666_667L
            clock.sendFrame(nanos)
            repeat(5) { yield() }
        }
    }

    private fun following(goal: SwitchGoal, block: suspend Following.() -> Unit) = runBlocking {
        val shown = Following(goal)
        val job = launch(shown.clock) { shown.motion.follow({ shown.goal }, isCalm = false, onFrame = { shown.drawn++ }) }
        repeat(5) { yield() }
        shown.block()
        job.cancel()
    }

    @Test
    fun `the thumb keeps up with a finger that moves in every frame`() = following(SwitchGoal(1f, false, false)) {
        repeat(3) { frame() }
        var before = motion.position
        for (i in 1..100) {
            frame(SwitchGoal(1f - i / 100f, isPressed = true, isDragged = true))
            // The first frames wake the loop and get the thumb under way
            if (i > 4) assertTrue("stood still in frame $i", motion.position < before)
            if (i > 20) assertTrue("fell behind in frame $i", abs(motion.position - goal.target) < 0.05f)
            before = motion.position
        }
        assertTrue("a lens under the finger", motion.lifted > 0.9f)
    }

    @Test
    fun `it follows to and fro about the middle without a stop`() = following(SwitchGoal(1f, false, false)) {
        repeat(30) { frame(SwitchGoal(0.5f, isPressed = true, isDragged = true)) }
        // From the 10th on, where the swing passes the middle
        for (i in 10 until 210) {
            val swing = abs(i % 40 - 20) / 20f - 0.5f
            frame(SwitchGoal(0.5f + 0.2f * swing, isPressed = true, isDragged = true))
            assertTrue(abs(motion.position - goal.target) < 0.05f)
        }
    }

    @Test
    fun `at rest it asks for no frames and it wakes again`() = following(SwitchGoal(0f, false, false)) {
        repeat(5) { frame() }
        assertFalse("sleeps", clock.hasAwaiters)
        val atRest = drawn
        repeat(5) { frame() }
        assertEquals(atRest, drawn)

        repeat(90) { frame(SwitchGoal(1f, isPressed = false, isDragged = false)) }
        assertEquals(1f, motion.position, 0f)
        assertEquals(0f, motion.lifted, 0f)
        assertFalse(clock.hasAwaiters)
    }
}
