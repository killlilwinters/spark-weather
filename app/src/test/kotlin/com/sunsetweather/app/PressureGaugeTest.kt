package com.sunsetweather.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PressureGaugeTest {
    @Test
    fun `matches the angle measured on iOS`() {
        assertEquals(24f, PressureGauge.needleDeg(1024f), 0.5f)
        assertEquals(0f, PressureGauge.needleDeg(1013.25f), 0.01f)
    }

    @Test
    fun `needle stays on the ring`() {
        assertEquals(-126f, PressureGauge.needleDeg(870f), 0f)
        assertEquals(126f, PressureGauge.needleDeg(1085f), 0f)
    }

    @Test
    fun `only ticks near the needle glow`() {
        assertTrue(PressureGauge.glow(24f, 24f) > PressureGauge.glow(30f, 24f))
        assertEquals(0f, PressureGauge.glow(48f, 24f), 0f)
    }
}
