package com.sparkweather.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** The main screen's Moon card must say the same as the Moon sheet. */
class SunCalcServiceTest {
    private fun losAngeles(at: String) =
        SunCalcService().compute(34.0522, -118.2437, "America/Los_Angeles", Instant.parse(at))

    @Test
    fun theDayAfterFullMoonIsWaningGibbous() {
        val info = losAngeles("2026-12-25T05:00:00Z")
        assertEquals("Waning Gibbous", info.moonPhaseName)
        // From the 24th in Los Angeles to 22 January
        assertEquals(29, info.nextFullMoonDays)
    }

    @Test
    fun fullMoonNamesItsWholeDay() {
        assertEquals("Full Moon", losAngeles("2026-12-23T18:00:00Z").moonPhaseName)
    }

    @Test
    fun aDayWithoutMoonriseDoesNotBorrowTheNextOne() {
        assertEquals("--:--", losAngeles("2026-12-30T20:00:00Z").moonriseTime)
    }
}
