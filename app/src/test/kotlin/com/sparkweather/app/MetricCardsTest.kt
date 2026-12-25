package com.sparkweather.app

import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.SunEvent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricCardsTest {
    private val day = LocalDate.of(2026, 12, 25)
    private fun at(hour: Int, minute: Int = 0, plusDays: Long = 0) =
        day.plusDays(plusDays).atTime(LocalTime.of(hour, minute)).toEpochSecond(ZoneOffset.UTC)

    private val events = listOf(
        SunEvent(at(7, 33), true), SunEvent(at(15, 39), false),
        SunEvent(at(7, 34, 1), true), SunEvent(at(15, 40, 1), false)
    )

    private fun astronomy(rise: String = "07:33", set: String = "15:39", elevation: Float = 0f) = AstronomyInfo(
        solarElevationDeg = elevation, solarAzimuthDeg = 0f, sunriseTime = rise, sunsetTime = set,
        sunriseEpochSec = 0, sunsetEpochSec = 0, nowEpochSec = 0, moonPhase = 0f, moonIlluminationPct = 0,
        moonPhaseName = "", nextFullMoonDays = 0, moonriseTime = "", moonsetTime = ""
    )

    private val en = TestAppStrings.english()

    private fun card(now: Long, astronomy: AstronomyInfo = astronomy(), events: List<SunEvent> = this.events) =
        SunCard.of(astronomy, events, ZoneOffset.UTC, now, is24Hour = false, strings = en)

    @Test
    fun theSunCardNamesWhatComesNext() {
        card(at(1, 5)).let {
            assertEquals("7:33AM", it.time)
            assertEquals("Sunset: 3:39PM", it.note)
            assertFalse(it.isUp)
        }
        card(at(12)).let {
            assertEquals("3:39PM", it.time)
            assertEquals("Sunrise: 7:33AM", it.note)
            assertTrue(it.isUp)
        }
        // In the evening it is tomorrow's sunrise, a minute later than today's
        card(at(20)).let {
            assertEquals("7:34AM", it.time)
            assertEquals("Sunset: 3:40PM", it.note)
        }
    }

    @Test
    fun withoutEventsTheStoredTimesAreUsed() {
        assertEquals("3:39PM", card(at(12), events = emptyList()).time)
        assertEquals("7:33AM", card(at(20), events = emptyList()).time)
    }

    @Test
    fun theCurveCrossesTheHorizonAtSunriseAndSunset() {
        val card = card(at(12))
        assertEquals(card.horizon, card.height((7 * 60 + 33) / 1440f), 1e-3f)
        assertEquals(card.horizon, card.height((15 * 60 + 39) / 1440f), 1e-3f)
        assertTrue("a short day has a high horizon", card.horizon > 0.3f)
        assertTrue("noon is above it", card.height(card.now) > card.horizon)
        assertTrue("night is below it", card(at(1)).let { it.height(it.now) < it.horizon })
    }

    @Test
    fun aDayWithoutSunriseMakesUpNoTimes() {
        val night = card(at(12), astronomy("--:--", "--:--", elevation = -5f), emptyList())
        assertEquals("--:--", night.time)
        assertEquals("Down all day long", night.note)
        assertTrue(night.height(night.now) <= 1f && night.horizon > 0.5f)
        assertEquals("Up all day long", card(at(12), astronomy("--:--", "--:--", elevation = 5f), emptyList()).note)
    }

    @Test
    fun aSunsetAfterMidnightKeepsTheNoonInTheAfternoon() {
        val card = card(at(12), astronomy("03:00", "00:30"), emptyList())
        assertEquals((180 + 1470) / 2 / 1440f, card.noon, 1e-3f)
        assertTrue(card.isUp)
    }

    @Test
    fun theSunPathIsDrawnWithTheSunOnIt() {
        val card = card(at(12))
        val raster = CellRaster(172, 64, 1f).apply { sunPath(card) }
        assertTrue(raster.pixels.any { it == ForecastChartStyle.SNOW })
        val sun = (0 until 172).filter { x -> (0 until 64).any { raster.pixels[it * 172 + x] == ForecastChartStyle.SNOW } }
        assertEquals(86.0, sun.average(), 1.5)
    }

    @Test
    fun thePillKeepsItsDistanceFromTheTickAndStaysOnTheBar() {
        assertNull(FeltBar.pillCentre(140f, 30f, 0f))
        val colder = FeltBar.pillCentre(140f, 30f, -3f)!!
        assertEquals("the iPhone's 44 pt for 3 degrees", 44f, 140f - colder, 0.5f)
        assertEquals(140f - colder, FeltBar.pillCentre(140f, 30f, 3f)!!, 1e-3f)
        assertEquals(15f, FeltBar.pillCentre(140f, 30f, -40f)!!, 1e-3f)
        assertTrue(FeltBar.pillCentre(140f, 30f, -1f)!! + 15f < 137f)
    }

    @Test
    fun theNotesFollowTheFigures() {
        assertEquals("Low levels all day.", MetricNotes.uv(0.5f, 0.9f, en))
        assertEquals("Peak today: 3", MetricNotes.uv(0.5f, 2.6f, en))
        assertEquals("Peak today: 6", MetricNotes.uv(6.4f, 6f, en))
        assertEquals("<1\u00a0mm expected tomorrow.", MetricNotes.precipitation(0.2f, UnitFormat(en), en))
        assertEquals("None expected tomorrow.", MetricNotes.precipitation(0f, UnitFormat(en), en))
        assertEquals("", MetricNotes.precipitation(null, UnitFormat(en), en))
        assertEquals("0.20\u00a0in expected tomorrow.", MetricNotes.precipitation(5f, UnitFormat(en, precip = PrecipUnit.INCH), en))
    }

    @Test
    fun storedTimesFollowThePhonesClock() {
        assertEquals("9:01AM", clockLabel("09:01", is24Hour = false))
        assertEquals("09:01", clockLabel("09:01", is24Hour = true))
        assertEquals("12:15AM", clockLabel("00:15", is24Hour = false))
        assertEquals("--:--", clockLabel("--:--", is24Hour = false))
    }

    @Test
    fun aPhoneOn24HoursCountsTheStripTo23() {
        fun hour(label: String, epoch: Long) = com.sparkweather.core.model.HourlyForecastItem(
            label, 0, 0, "None", 1, 2, 0f, com.sparkweather.core.model.HourlyIconKind.CLOUDY, epochSec = epoch
        )
        val hours = listOf(hour("Now", at(14)), hour("3PM", at(15)), hour("1AM", at(1, 0, 1)), hour("4PM", 0))
        assertEquals(listOf("Now", "15", "01", "4PM"), hours.on24HourClock(ZoneOffset.UTC).map { it.time })
    }

    @Test
    fun theMoonCardNamesWhateverComesNext() {
        val zone = java.time.ZoneId.of("America/Los_Angeles")
        val astronomy = com.sparkweather.core.model.DefaultLocations.fallbackSnapshot().astronomy
            .copy(nextMoonEventEpochSec = 1_798_211_580L, nextMoonEventIsSet = false)
        assertEquals("Moonrise: 7:13AM", moonEventText(astronomy, zone, is24Hour = false, strings = en))
        assertEquals("Moonset: 07:13", moonEventText(astronomy.copy(nextMoonEventIsSet = true), zone, is24Hour = true, strings = en))
        assertEquals("", moonEventText(astronomy.copy(nextMoonEventEpochSec = null), zone, is24Hour = true, strings = en))
    }
}
