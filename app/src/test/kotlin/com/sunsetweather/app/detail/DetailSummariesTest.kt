package com.sunsetweather.app.detail

import com.sunsetweather.core.model.ClimateNormals
import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.HourPoint
import com.sunsetweather.core.model.HourlyIconKind
import com.sunsetweather.core.model.PrecipUnit
import com.sunsetweather.core.model.WeatherDetailData
import com.sunsetweather.core.model.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DetailSummariesTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val date = LocalDate.of(2026, 12, 25)
    private val summaries = DetailSummaries(UnitFormat(), zone, is24Hour = true)

    private fun hour(index: Int, point: HourPoint.() -> HourPoint = { this }) = HourPoint(
        epochSec = date.atStartOfDay(zone).toEpochSecond() + index * SECONDS_PER_HOUR
    ).point()

    private fun day(
        offset: Int = 0,
        hours: List<HourPoint> = List(24) { hour(it) },
        precipMm: Float? = null
    ) = DetailDay(date = date.plusDays(offset.toLong()).toString(), dayOffset = offset, hours = hours, precipMm = precipMm)

    private fun fullDay(offset: Int = 0) = day(
        offset,
        List(24) { h ->
            hour(h) {
                copy(
                    tempC = if (h == 14) 2f else if (h == 4) -1f else 0f,
                    feelsLikeC = if (h == 14) -1f else -4f,
                    icon = HourlyIconKind.CLOUDY,
                    precipMm = 0f,
                    snowCm = 0f,
                    windMs = 4f + h % 2,
                    gustMs = 9f,
                    windDirDeg = 112f,
                    uvIndex = if (h == 12) 1f else 0f,
                    humidityPct = 90,
                    dewPointC = -1f,
                    visibilityKm = 24f,
                    pressureHpa = 1024f - h * 0.5f,
                    europeanAqi = 32
                )
            }
        }
    )

    @Test
    fun temperatureForTodayLeadsWithTheCurrentHour() {
        val day = fullDay()
        val text = summaries.temperature(day, day.hours[1])
        assertEquals(
            "It's 0° now and cloudy. It feels colder, about -4°. Today's temperature runs from -1° to 2°. " +
                "It will feel like -4° to -1°.",
            text
        )
    }

    @Test
    fun temperatureForAnotherDayNamesTheWarmestHour() {
        val text = summaries.temperature(fullDay(offset = 1), null)
        assertTrue(text, text.startsWith("Tomorrow's temperature runs from -1° to 2°, warmest around 14:00."))
    }

    @Test
    fun yesterdayIsInThePastTense() {
        val text = summaries.temperature(fullDay(offset = -1), null)
        assertTrue(text, text.contains("Yesterday's temperature ran from"))
        assertTrue(text, text.contains("It felt like"))
    }

    @Test
    fun everySummaryAdmitsWhenThereIsNoData() {
        val empty = day()
        assertEquals("Temperature data isn't available for this day.", summaries.temperature(empty, null))
        assertEquals("Precipitation data isn't available for this day.", summaries.precipitation(empty, null, null, true))
        assertEquals("Wind data isn't available for this day.", summaries.wind(empty, null))
        assertEquals("UV data isn't available for this day.", summaries.uv(empty))
        assertEquals("Humidity data isn't available for this day.", summaries.humidity(empty, null))
        assertEquals("Visibility data isn't available for this day.", summaries.visibility(empty, null))
        assertEquals("Pressure data isn't available for this day.", summaries.pressure(empty, null))
        assertEquals("There's no air quality forecast for this day.", summaries.airQuality(empty, null))
    }

    @Test
    fun aCurrentHourWithNoValuesAddsNothing() {
        val day = fullDay()
        val blank = hour(0)
        assertEquals(summaries.wind(day, null).substringBefore(" The wind"), summaries.wind(day, blank))
        assertFalse(summaries.humidity(day, blank).contains("right now"))
    }

    @Test
    fun missingValuesDropOnlyTheirOwnClause() {
        val day = day(hours = List(24) { hour(it) { copy(windMs = 3f) } })
        assertEquals("Today's wind speeds are steady at 3 m/s.", summaries.wind(day, null))
    }

    @Test
    fun precipitationCombinesPastDayAndOutlook() {
        val day = fullDay().copy(precipMm = 1.4f)
        assertEquals(
            "3 mm of precipitation fell in the past 24 hours. Today totals 1 mm of precipitation. " +
                "Expect less than 1 mm over the next 24 hours.",
            summaries.precipitation(day, 3f, 0.4f, isToday = true)
        )
    }

    @Test
    fun traceAmountsReadAsLessThanAndDryReadsDry() {
        assertEquals("Today looks dry.", summaries.precipitation(fullDay(), null, null, isToday = true))
        val trace = summaries.precipitation(fullDay(), 0.2f, null, isToday = true)
        assertTrue(trace, trace.startsWith("Less than 1 mm of precipitation fell"))
    }

    @Test
    fun snowIsMentionedWithItsDepth() {
        val day = day(offset = 3, hours = List(24) { hour(it) { copy(precipMm = 0.5f, snowCm = 0.25f) } })
        val text = summaries.precipitation(day, null, null, isToday = false)
        assertTrue(text, text.endsWith("should bring 12 mm of precipitation, including 6.0 cm of snow."))
    }

    @Test
    fun windNamesDirectionSpeedAndGusts() {
        val day = fullDay()
        assertEquals(
            "Wind is 4 m/s from the east-southeast right now. Today's wind speeds are 4 to 5 m/s, " +
                "with gusts up to 9 m/s.",
            summaries.wind(day, day.hours[0])
        )
    }

    @Test
    fun speedsFollowTheWindUnit() {
        val kmh = DetailSummaries(UnitFormat(wind = WindUnit.KMH), zone, is24Hour = true)
        assertTrue(kmh.wind(fullDay(), null).contains("14 to 18 km/h, with gusts up to 32 km/h"))
    }

    @Test
    fun temperaturesFollowFahrenheit() {
        val fahrenheit = DetailSummaries(UnitFormat(useFahrenheit = true), zone, is24Hour = false)
        val text = fahrenheit.temperature(fullDay(offset = 2), null)
        assertTrue(text, text.contains("from 30° to 36°, warmest around 2 PM."))
    }

    @Test
    fun highUvGivesProtectionHours() {
        val day = day(hours = List(24) { hour(it) { copy(uvIndex = if (it in 10..15) 6f else 0f) } })
        assertEquals(
            "Peaks at 6 (High) around 10:00. Sun protection is advised from 10:00 to 16:00.",
            summaries.uv(day)
        )
        assertEquals("Low levels all day.", summaries.uv(fullDay()))
    }

    @Test
    fun pressureReportsTheTrend() {
        val day = fullDay()
        val text = summaries.pressure(day, day.hours[10])
        assertTrue(text, text.startsWith("Pressure is 1019 hPa now and falling."))
    }

    @Test
    fun comparisonHandlesAMissingYesterday() {
        assertEquals("There's no data from yesterday to compare with.", summaries.comparison("The peak", 1f, null, 1f))
        assertEquals("The peak today is about the same as yesterday.", summaries.comparison("The peak", 1.4f, 1f, 1f))
        assertEquals("The peak today is higher than yesterday.", summaries.comparison("The peak", 3f, 1f, 1f))
        assertEquals("The peak today is lower than yesterday.", summaries.comparison("The peak", 0f, 1f, 1f))
    }

    @Test
    fun averagesCopeWithNoForecastHighOrHistory() {
        val normals = ClimateNormals(
            locationId = "x", date = "2026-12-25", firstYear = 1970, lastYear = 2025,
            avgHighC = -1f, avgLowC = -6f, normalLowC = -14f, normalHighC = 3f,
            last30DaysMm = emptyList(), average30DaysMm = emptyList(), months = emptyList()
        )
        val temperature = summaries.averageTemperature(normals, null)
        assertTrue(temperature, temperature.startsWith("For 25 December, temperatures usually fall between -14° and 3°"))
        assertFalse(temperature.contains("Today's high"))
        assertEquals("Precipitation history isn't available.", summaries.averagePrecipitation(normals))
    }

    @Test
    fun unitsShowDashesForMissingValues() {
        val units = UnitFormat()
        listOf(
            units.temp(null), units.speed(null), units.precipAmount(null), units.snowDepth(null),
            units.pressureText(null), units.distanceText(null)
        ).forEach { assertEquals(NO_VALUE, it) }
        assertEquals("0 mm", units.precipAmount(0f))
        assertEquals("<1 mm", units.precipAmount(0.3f))
        assertEquals("0.04 in", UnitFormat(precip = PrecipUnit.INCH).precipAmount(1f))
        assertEquals("0°", units.temp(-0.3f))
    }

    @Test
    fun totalsRefuseToUnderstateAGappyWindow() {
        val hours = List(24) { hour(it) { if (it < 10) copy(precipMm = 1f) else this } }
        assertNull(hours.totalOf(20) { it.precipMm })
        assertEquals(10f, hours.totalOf { it.precipMm })
    }

    @Test
    fun last24HoursEndWithTheHourInProgress() {
        val data = WeatherDetailData(
            "x", "UTC", 0L,
            listOf(day(offset = -1, hours = List(24) { hour(it - 24) }), day())
        )
        val now = date.atStartOfDay(zone).toEpochSecond() + 90 * 60
        assertEquals(24, data.last24h(now).size)
        assertEquals(hour(1).epochSec, data.last24h(now).last().epochSec)
        assertEquals(hour(2).epochSec, data.next24h(now).first().epochSec)
        assertEquals(hour(1).epochSec, data.hourAt(now)?.epochSec)
    }

    @Test
    fun beaufortAndCompassBoundaries() {
        assertEquals(0, beaufortOf(0.4f).force)
        assertEquals(1, beaufortOf(0.5f).force)
        assertEquals(3, beaufortOf(5.4f).force)
        assertEquals(4, beaufortOf(5.5f).force)
        assertEquals(12, beaufortOf(40f).force)
        assertEquals("N", compassShort(359f))
        assertEquals("ESE", compassShort(112f))
        assertEquals("", compassShort(null))
    }
}
