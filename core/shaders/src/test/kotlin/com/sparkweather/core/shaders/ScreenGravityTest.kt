package com.sparkweather.core.shaders

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one source of gravity: its axes, its calm, and when it listens. */
class ScreenGravityTest {
    private var turns = 0
    private var isOn = false
    private val source = object : ScreenGravity.Source {
        override fun turn(on: Boolean, to: ScreenGravity) {
            isOn = on
            turns++
        }
    }
    private val gravity = ScreenGravity(source).apply { isInFront = true }
    private val g = ScreenGravity.G
    private var now = 1_000_000_000L

    private fun read(): ScreenGravity.Down? {
        now += 16_666_667L
        return gravity.read(now)
    }

    private fun assertDown(x: Float, y: Float, z: Float, down: ScreenGravity.Down?, within: Float = 1e-3f) {
        assertNotNull(down)
        assertEquals(x, down!!.x, within)
        assertEquals(y, down.y, within)
        assertEquals(z, down.z, within)
    }

    @Test
    fun itListensOnlyWhileSomebodyNeedsItAndTheAppIsInFront() {
        assertTrue(!isOn)
        repeat(3) { gravity.listen("rain", true) }
        assertTrue(isOn)
        assertEquals(1, turns)
        gravity.listen("drops", true)
        gravity.listen("rain", false)
        assertTrue(isOn)
        gravity.isInFront = false
        assertTrue(!isOn)
        gravity.isInFront = true
        assertTrue(isOn)
        gravity.listen("drops", false)
        assertTrue(!isOn)
        // The Lab's pose needs no sensor
        gravity.listen("rain", true)
        gravity.override = ScreenGravity.Pose(0f, 0f)
        assertTrue(!isOn)
        gravity.override = null
        assertTrue(isOn)
    }

    @Test
    fun switchedOffItNeitherListensNorKnowsAnything() {
        gravity.listen("rain", true)
        gravity.hear(0.5f, 0.8f, 0f)
        assertNotNull(read())
        gravity.isEnabled = false
        assertTrue(!isOn)
        assertNull(read())
        // Not even what the Lab says counts
        gravity.override = ScreenGravity.Pose(30f, 0f)
        assertNull(read())
        gravity.override = null
        gravity.isEnabled = true
        assertTrue(isOn)
        gravity.hear(0f, 1f, 0f)
        assertDown(0f, 1f, 0f, read())
    }

    @Test
    fun allThreeAxesAreThoseOfThePictureHoweverItIsTurned() {
        // What the sensor says with each edge of the phone up in turn, and the picture turned along
        for ((turn, push) in listOf(0 to (0f to g), 1 to (g to 0f), 2 to (0f to -g), 3 to (-g to 0f))) {
            val held = ScreenGravity(null)
            held.hearSensor(push.first, push.second, 0f, turn)
            assertDown(0f, 1f, 0f, held.read(now))
        }
        val held = ScreenGravity(null)
        // Left edge lower: the push against gravity points to the right one, and things fall left
        held.hearSensor(g * 0.6f, g * 0.8f, 0f, 0)
        assertDown(-0.6f, 0.8f, 0f, held.read(now))
        // On its back, and with the screen facing the ground
        ScreenGravity(null).let { it.hearSensor(0f, 0f, g, 0); assertDown(0f, 0f, -1f, it.read(now)) }
        ScreenGravity(null).let { it.hearSensor(0f, 0f, -g, 2); assertDown(0f, 0f, 1f, it.read(now)) }
    }

    @Test
    fun nullUntilItIsKnown() {
        assertNull(read())
        gravity.listen("rain", true)
        assertNull(read())
        // The first word counts at once
        gravity.hear(0.5f, 0.8f, 0.3f)
        assertDown(0.5f, 0.8f, 0.3f, read())
        // A sensor that falls silent
        repeat(50) { assertNotNull(read()) }
        repeat(20) { read() }
        assertNull(read())
        gravity.hear(0f, 1f, 0f)
        assertDown(0f, 1f, 0f, read())
        // What was heard before a pause is out of date after it
        gravity.isInFront = false
        assertNull(read())
        gravity.isInFront = true
        assertNull(read())
    }

    @Test
    fun aTurnNeverOvershootsAndATremblingHandIsNotSeen() {
        gravity.listen("rain", true)
        gravity.hear(0f, 1f, 0f)
        var before = 0f
        repeat(120) {
            gravity.hear(0.6f, 0.8f, 0f)
            val x = read()!!.x
            assertTrue("$x", x in before..0.6f)
            before = x
        }
        assertEquals(0.6f, before, 1e-3f)
        // Two degrees at 9 Hz
        var low = 1f
        var high = 0f
        repeat(240) {
            gravity.hear(0.6f + 0.035f * sin(it * 0.94f), 0.8f, 0f)
            val x = read()!!.x
            if (it > 60) { low = minOf(low, x); high = maxOf(high, x) }
        }
        assertTrue("$low..$high", high - low < 0.012f)
    }

    @Test
    fun readTwiceInAFrameIsTheSame() {
        gravity.listen("rain", true)
        gravity.hear(0f, 1f, 0f)
        read()
        gravity.hear(1f, 0f, 0f)
        val once = read()!!.x
        assertEquals(once, gravity.read(now)!!.x, 0f)
        assertEquals(once, gravity.read(now - 5_000_000L)!!.x, 0f)
    }

    @Test
    fun theLabHoldsThePhoneAnyWayWithoutASensor() {
        val lab = ScreenGravity(null)
        lab.override = ScreenGravity.Pose(lean = -30f, pitch = 0f)
        assertDown(-0.5f, sqrt(0.75f), 0f, lab.read(now))
        lab.override = ScreenGravity.Pose(lean = 0f, pitch = 90f)
        repeat(200) { now += 16_666_667L; lab.read(now) }
        assertDown(0f, 0f, 1f, lab.read(now))
        lab.override = ScreenGravity.Pose(lean = 20f, pitch = -45f)
        repeat(200) { now += 16_666_667L; lab.read(now) }
        val down = lab.read(now)!!
        assertTrue(abs(down.x - 0.342f) < 0.002f && abs(down.y + down.z) < 0.002f && down.z < -0.6f)
    }
}
