package com.sparkweather.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** The main screen's Moon card must say the same as the Moon sheet. */
class SunCalcServiceTest {
    private fun losAngeles(at: String) =
        SunCalcService().compute(34.0522, -118.2437, "Europe/Kyiv", Instant.parse(at))

    @Test
    fun theDayAfterFullMoonIsWaningGibbous() {
        val info = losAngeles("2026-12-25T05:00:00Z")
        assertEquals("Waning Gibbous", info.moonPhaseName)
        assertEquals(28, info.nextFullMoonDays)
    }

    @Test
    fun fullMoonNamesItsWholeDay() {
        assertEquals("Full Moon", losAngeles("2026-12-24T18:00:00Z").moonPhaseName)
    }

    @Test
    fun aDayWithoutMoonriseDoesNotBorrowTheNextOne() {
        assertEquals("--:--", losAngeles("2026-12-30T10:00:00Z").moonriseTime)
    }

    @Test
    fun theNextMoonEventIsAheadAndMatchesTheIPhone() {
        // 25 December in Los Angeles: sets at 9:01, rises at 17:13, sets again at 9:33 the day after
        fun next(at: String) = losAngeles(at).let {
            Instant.ofEpochSecond(it.nextMoonEventEpochSec!!).toString().substring(0, 15) to it.nextMoonEventIsSet
        }
        assertEquals("2026-12-25T07:0" to true, next("2026-12-24T23:06:00Z"))
        assertEquals("2026-12-25T15:1" to false, next("2026-12-25T10:00:00Z"))
        assertEquals("2026-12-26T07:3" to true, next("2026-12-25T18:00:00Z"))
    }
}
