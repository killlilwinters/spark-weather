package com.sunsetweather.core.data

import com.sunsetweather.core.model.SunDayState
import com.sunsetweather.core.model.SunDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SunDetailsCalculatorTest {
    private fun sun(latitude: Double, longitude: Double, zone: String, date: String): SunDetails =
        SunDetailsCalculator().compute(latitude, longitude, ZoneId.of(zone), LocalDate.parse(date))

    private fun kyiv(date: String) = sun(50.4501, 30.5234, "Europe/Kyiv", date)
    private fun reykjavik(date: String) = sun(64.1466, -21.9426, "Atlantic/Reykjavik", date)
    private fun tromso(date: String) = sun(69.6492, 18.9553, "Europe/Oslo", date)

    private fun local(epochSec: Long?, zone: String): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSec!!), ZoneId.of(zone))

    private fun assertNear(expected: String, actual: LocalDateTime) {
        val difference = java.time.Duration.between(LocalDateTime.parse(expected), actual).abs()
        assertTrue("expected $expected, was $actual", difference.toMinutes() <= 3)
    }

    @Test
    fun ordinaryWinterDay() {
        val sun = kyiv("2026-12-25")
        assertEquals(SunDayState.NORMAL, sun.state)
        assertNear("2026-12-25T07:56", local(sun.sunriseEpochSec, "Europe/Kyiv"))
        assertNear("2026-12-25T16:00", local(sun.sunsetEpochSec, "Europe/Kyiv"))
        assertTrue(sun.firstLightEpochSec!! < sun.sunriseEpochSec!!)
        assertTrue(sun.lastLightEpochSec!! > sun.sunsetEpochSec!!)
        assertEquals(sun.sunsetEpochSec!! - sun.sunriseEpochSec!!, sun.daylightSec)
        assertEquals(145, sun.curve.size)
        assertTrue(sun.curve.maxOf { it.elevationDeg } in 15f..17f)
        assertEquals((1..12).toList(), sun.months.map { it.month })
        assertTrue(sun.months[5].avgDaylightSec > sun.months[11].avgDaylightSec)
        assertTrue(sun.longestDaylightDate.startsWith("2026-06-"))
        assertTrue(sun.longestDaylightSec in 16 * 3600L..17 * 3600L)
    }

    @Test
    fun curveFollowsDstDays() {
        assertEquals(151, kyiv("2026-10-25").curve.size)
        assertEquals(139, kyiv("2026-03-29").curve.size)
    }

    @Test
    fun reykjavikSunsetAfterMidnight() {
        val sun = reykjavik("2026-06-21")
        assertEquals(SunDayState.NORMAL, sun.state)
        assertNear("2026-06-21T02:55", local(sun.sunriseEpochSec, "Atlantic/Reykjavik"))
        assertNear("2026-06-22T00:04", local(sun.sunsetEpochSec, "Atlantic/Reykjavik"))
        assertEquals(SunDayState.POLAR_DAY, sun.twilightState)
        assertNull(sun.firstLightEpochSec)
        assertNull(sun.lastLightEpochSec)
        assertTrue(sun.daylightSec in 21 * 3600L..22 * 3600L)
        // The June average sunset is just around midnight, not the middle of the day.
        val june = sun.months[5].avgSunsetMinute!!
        assertTrue("$june", june > 23 * 60 || june < 60)
    }

    @Test
    fun tromsoPolarDay() {
        val sun = tromso("2026-06-21")
        assertEquals(SunDayState.POLAR_DAY, sun.state)
        assertNull(sun.sunriseEpochSec)
        assertNull(sun.sunsetEpochSec)
        assertEquals(86_400L, sun.daylightSec)
        assertEquals(86_400L, sun.longestDaylightSec)
        assertTrue(sun.longestDaylightDate.startsWith("2026-05-"))
        assertNull(sun.months[5].avgSunriseMinute)
        assertEquals(30, sun.months[5].polarDayCount)
        assertTrue(sun.curve.all { it.elevationDeg > 0f })
    }

    @Test
    fun tromsoPolarNightStillHasCivilTwilight() {
        val sun = tromso("2026-12-21")
        assertEquals(SunDayState.POLAR_NIGHT, sun.state)
        assertEquals(SunDayState.NORMAL, sun.twilightState)
        assertNull(sun.sunriseEpochSec)
        assertNull(sun.sunsetEpochSec)
        assertNotNull(sun.firstLightEpochSec)
        assertNotNull(sun.lastLightEpochSec)
        assertEquals(0L, sun.daylightSec)
        assertNull(sun.months[11].avgSunsetMinute)
        assertTrue(sun.months[11].polarNightCount >= 29)
    }
}
