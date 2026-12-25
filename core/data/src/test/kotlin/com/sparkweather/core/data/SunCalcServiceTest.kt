package com.sparkweather.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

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

    @Test
    fun theNextMoonEventIsAheadAndTurnsFromRisingToSetting() {
        // 25 December in Los Angeles: sets at 8:39, rises at 19:00, sets again at 9:22 the day after
        fun next(at: String) = losAngeles(at).let {
            Instant.ofEpochSecond(it.nextMoonEventEpochSec!!).toString().substring(0, 15) to it.nextMoonEventIsSet
        }
        assertEquals("2026-12-25T16:3" to true, next("2026-12-25T12:00:00Z"))
        assertEquals("2026-12-26T03:0" to false, next("2026-12-25T20:00:00Z"))
        assertEquals("2026-12-26T17:2" to true, next("2026-12-26T08:00:00Z"))
    }

    @Test
    fun cardMoonLeansLikeTheSheetsMoon() {
        val at = Instant.parse("2026-12-26T05:00:00Z")
        val sheet = MoonAstronomy(34.0522, -118.2437, ZoneId.of("America/Los_Angeles"))
        val expected = sheet.geometry(at.epochSecond).axisAngleRad -
            sheet.parallacticAngleRad(at.epochSecond).toFloat()
        assertEquals(expected, losAngeles("2026-12-26T05:00:00Z").moonTiltRad!!, 0.001f)
    }
}
