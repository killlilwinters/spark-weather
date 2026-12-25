package com.sunsetweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialPulseGateTest {
    private val gate = DialPulseGate(minGapMs = 55)

    @Test
    fun slowDragClicksOncePerTick() {
        val pulses = (1..11).map { gate.step(it - 1, it, nowMs = it * 120L) }
        assertEquals(List(11) { DialPulse.TICK }, pulses)
    }

    @Test
    fun midnightClicksStrongerInBothDirections() {
        assertEquals(DialPulse.DAY, gate.step(11, 12, 1_000))
        assertEquals(DialPulse.TICK, gate.step(12, 11, 2_000))
        assertEquals(DialPulse.DAY, gate.step(1, 0, 3_000))
        assertEquals(DialPulse.DAY, gate.step(-11, -12, 4_000))
        assertEquals(DialPulse.TICK, gate.step(-12, -11, 5_000))
        assertEquals(DialPulse.DAY, gate.step(-13, -9, 6_000))
    }

    @Test
    fun standingStillIsSilent() {
        assertEquals(DialPulse.NONE, gate.step(3, 3, 1_000))
    }

    @Test
    fun mediumDragClicksOnARegularSubsetThatKeepsMidnights() {
        // One tick every 48 ms is just too fast for single clicks, so every 2nd tick remains
        val clicked = (1..48).filter { gate.step(it - 1, it, it * 48L) != DialPulse.NONE }
        assertEquals((14..48 step 2).toList(), clicked.filter { it > 12 })
    }

    @Test
    fun flingClicksOnMidnightsWithWideGaps() {
        var tick = 1
        val pulses = mutableListOf<Pair<Long, DialPulse>>()
        for (frame in 1L..120L) {
            val next = tick + 2
            val pulse = gate.step(tick, next, frame * 16)
            tick = next
            if (pulse != DialPulse.NONE) pulses += frame * 16 to pulse
        }
        // The first move leaves rest, so it clicks; the 240 ticks after it span 20 midnights
        assertEquals(listOf(DialPulse.TICK) + List(20) { DialPulse.DAY }, pulses.map { it.second })
        assertTrue(pulses.drop(1).zipWithNext { a, b -> b.first - a.first }.all { it >= 90 })
    }

    @Test
    fun extremeFlingStillKeepsTheGap() {
        val pulses = (1..100).map { gate.step((it - 1) * 40, it * 40, it * 16L) }
        val times = pulses.mapIndexedNotNull { i, p -> if (p == DialPulse.NONE) null else (i + 1) * 16L }
        assertTrue(times.zipWithNext { a, b -> b - a }.all { it >= 55 })
    }
}
