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
    fun `every touch turns the switch over`() {
        for (wasOn in listOf(false, true)) {
            assertEquals("held, or pulled against its own end", !wasOn, GlassSwitchMotion.letGo(wasOn, false, wasOn))
            assertEquals("carried over", !wasOn, GlassSwitchMotion.letGo(wasOn, true, !wasOn))
            assertEquals("carried over and back", wasOn, GlassSwitchMotion.letGo(wasOn, true, wasOn))
        }
    }

    @Test
    fun `the thumb can be pulled past its ends, ever less`() {
        assertEquals(0.5f, GlassSwitchMotion.resisted(0.5f), 0f)
        val pulled = List(40) { GlassSwitchMotion.resisted(1f + it / 10f) }
        assertTrue(pulled.zipWithNext().all { (a, b) -> b > a && b - a <= 0.05f })
        assertTrue(pulled.last() in 1.55f..1.64f)
        for (pull in listOf(0.1f, 1f, 9f)) {
            assertEquals(GlassSwitchMotion.resisted(1f + pull) - 1f, -GlassSwitchMotion.resisted(-pull), 0.0001f)
        }
    }

    /** Drags the thumb in even steps of a 60 Hz screen and returns the colours it shows on the way. */
    private fun GlassSwitchMotion.drag(from: Float, to: Float, frames: Int): List<Float> = List(frames) { i ->
        advance(from + (to - from) * (i + 1) / frames, isPressed = true, isDragged = true, isCalm = false, seconds = 1 / 60f)
        colour
    }

    @Test
    fun `a slow drag keeps the colour until the thumb is there`() {
        val motion = GlassSwitchMotion(isOn = false)
        assertTrue(motion.drag(0f, 0.87f, 200).all { it == 0f })
        motion.drag(0.87f, 1f, 30)
        motion.settle(1f, isPressed = true)
        assertEquals("changed under the finger", 1f, motion.colour, 0f)

        assertTrue(motion.drag(1f, 0.05f, 200).all { it == 1f })
        motion.drag(0.05f, 0f, 30)
        motion.settle(0f, isPressed = true)
        assertEquals(0f, motion.colour, 0f)
    }

    @Test
    fun `hovering in the middle and turning back change no colour`() {
        for (isOn in listOf(false, true)) {
            val motion = GlassSwitchMotion(isOn)
            val end = if (isOn) 1f else 0f
            motion.drag(end, 0.5f, 60)
            repeat(5) {
                assertTrue(motion.drag(0.5f, 0.8f, 20).all { it == end })
                assertTrue(motion.drag(0.8f, 0.2f, 40).all { it == end })
                assertTrue(motion.drag(0.2f, 0.5f, 20).all { it == end })
            }
            motion.drag(0.5f, end, 60)
            motion.settle(end)
            assertEquals(end, motion.colour, 0f)
        }
    }

    @Test
    fun `once begun the colour takes its own time`() {
        val motion = GlassSwitchMotion(isOn = false)
        motion.drag(0f, 0.87f, 120)
        val shown = motion.drag(0.87f, 1f, 10) + motion.drag(1f, 0.5f, 40)
        val change = shown.filter { it > 0f && it < 1f }
        assertEquals("0.3 s", 17f, change.size.toFloat(), 1f)
        assertTrue("without a step", shown.zipWithNext().all { (a, b) -> b - a in 0f..0.09f })
        assertEquals("and stays although the thumb has left", 1f, shown.last(), 0f)
    }

    @Test
    fun `let go in the middle the colour follows as the thumb arrives`() {
        val on = GlassSwitchMotion(isOn = false)
        on.drag(0f, 0.6f, 60)
        while (on.position < 0.89f) {
            on.advance(1f, isPressed = false, isDragged = false, isCalm = false, seconds = 1 / 60f)
            if (on.position < 0.9f) assertEquals(0f, on.colour, 0f)
        }
        on.settle(1f)
        assertEquals(1f, on.colour, 0f)

        // Coloured by touching the right end, then let go on the left half
        val back = GlassSwitchMotion(isOn = false)
        back.drag(0f, 1f, 60)
        back.settle(1f, isPressed = true)
        back.drag(1f, 0.4f, 60)
        assertEquals(1f, back.colour, 0f)
        back.settle(0f)
        assertEquals(0f, back.colour, 0f)
    }

    @Test
    fun `without motion the colour still arrives`() {
        val motion = GlassSwitchMotion(isOn = true)
        var frames = 0
        while (motion.advance(0f, isPressed = false, isDragged = false, isCalm = true, seconds = 1 / 60f)) assertTrue(frames++ < 60)
        assertEquals(0f, motion.colour, 0f)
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
