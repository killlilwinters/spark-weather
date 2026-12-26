package com.sparkweather.app.detail

import com.sparkweather.app.TestAppStrings
import com.sparkweather.core.model.DistanceUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class WaveHeightTest {
    private val metric = UnitFormat(TestAppStrings.english())
    private val imperial = UnitFormat(TestAppStrings.english(), distance = DistanceUnit.MI)

    @Test
    fun heightsFollowTheUnitOfDistances() {
        assertEquals("0.64 m", metric.waveHeight(0.64f))
        assertEquals("0.5 m", metric.waveHeight(0.5f))
        assertEquals("10 m", metric.waveHeight(10f))
        assertEquals("0 m", metric.waveHeight(0f))
        assertEquals("2.1 ft", imperial.waveHeight(0.64f))
        assertEquals("3.3 ft", imperial.waveHeight(1f))
        assertEquals("0 ft", imperial.waveHeight(0f))
        assertEquals(NO_VALUE, metric.waveHeight(null))
        assertEquals(NO_VALUE, imperial.waveHeight(null))
    }

    @Test
    fun aRangeIsOneFigureWhenBothReadTheSame() {
        assertEquals("0.6–1.2 m", metric.waveRange(0.6f, 1.2f))
        assertEquals("2–3.9 ft", imperial.waveRange(0.6f, 1.2f))
        assertEquals("0.8 m", metric.waveRange(0.8f, 0.8f))
        // 2.62 and 2.66 ft: apart in meters, the same on screen in feet
        assertEquals("0.8–0.81 m", metric.waveRange(0.8f, 0.81f))
        assertEquals("2.6 ft", imperial.waveRange(0.79f, 0.8f))
        assertEquals("0.8 m", metric.waveRange(0.801f, 0.804f))
    }

    @Test
    fun otherLanguagesHaveTheirOwnSeparatorAndUnit() {
        val french = TestAppStrings.forFolder("values-fr", Locale.FRANCE)
        assertEquals("0,64 m", UnitFormat(french).waveHeight(0.64f))
        assertEquals("2–3,9 pi", UnitFormat(french, distance = DistanceUnit.MI).waveRange(0.6f, 1.2f))
        val ukrainian = TestAppStrings.ukrainian()
        assertEquals("1,5 м", UnitFormat(ukrainian).waveHeight(1.5f))
    }

    @Test
    fun theUnitIsSetSmallLikeOtherMeasures() {
        val rules = UnitTextRules.from(TestAppStrings.english())
        assertEquals("0.6" to " m", rules.splitUnit("0.6 m"))
        assertEquals("2.1" to " ft", rules.splitUnit("2.1 ft"))
        assertEquals("4 m/s" to "", rules.splitUnit("4 m/s"))
    }
}
