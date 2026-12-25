package com.sparkweather.app.detail

import com.sparkweather.app.TestAppStrings
import com.sparkweather.app.compassShortRes
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.WeatherDetailData
import com.sparkweather.core.model.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DetailSummariesTest {
    private val en = TestAppStrings.english()
    private val zone: ZoneId = ZoneOffset.UTC
    private val date = LocalDate.of(2026, 12, 25)
    private val summaries = DetailSummaries(UnitFormat(en), zone, is24Hour = true, strings = en)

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
            "0° now and cloudy. Wind is making it feel colder, about -4°. " +
                "Today's temperature range is from -1° to 2° and feels like -4° to -1°.",
            text
        )
    }

    @Test
    fun temperatureForAnotherDayNamesItsHoursAndTheFeel() {
        assertEquals(
            "Saturday's low will be -1° between 04:00 and 05:00, and the high will be 2° between 14:00 and 15:00. " +
                "The temperature range will feel like -4° to -1°. Wind will make it feel colder than the actual temperature.",
            summaries.temperature(fullDay(offset = 1), null)
        )
    }

    @Test
    fun outlookNamesTheNextChangeOrThatThereIsNone() {
        val day = fullDay()
        val same = List(12) { hour(it + 2) { copy(icon = HourlyIconKind.CLOUDY) } }
        assertTrue(summaries.temperature(day, day.hours[1], same).contains("Cloudy conditions tonight, continuing through the morning."))
        val snow = same.take(3) + hour(5) { copy(icon = HourlyIconKind.SNOW) }
        assertTrue(summaries.temperature(day, day.hours[1], snow).contains("Snow expected around 05:00."))
    }

    @Test
    fun yesterdayIsInThePastTense() {
        val text = summaries.temperature(fullDay(offset = -1), null)
        assertTrue(text, text.contains("Yesterday's low was -1°"))
        assertTrue(text, text.contains("The temperature range felt like"))
    }

    @Test
    fun everySummaryAdmitsWhenThereIsNoData() {
        val empty = day()
        assertEquals("Temperature data isn't available for this day.", summaries.temperature(empty, null))
        assertEquals("Precipitation data isn't available for this day.", summaries.precipitation(empty, null, null, true))
        assertEquals("Wind data isn't available for this day.", summaries.wind(empty, null))
        assertEquals("UV data isn't available for this day.", summaries.uv(empty))
        assertEquals("Humidity data isn't available for this day.", summaries.humidity(empty))
        assertEquals("Visibility data isn't available for this day.", summaries.visibility(empty))
        assertEquals("Pressure data isn't available for this day.", summaries.pressure(empty, null))
        assertEquals("There's no air quality forecast for this day.", summaries.airQuality(empty, null))
    }

    @Test
    fun aCurrentHourWithNoValuesAddsNothing() {
        val day = fullDay()
        val blank = hour(0)
        assertEquals(summaries.wind(day, null), summaries.wind(day, blank))
        assertEquals(summaries.pressure(day, null), summaries.pressure(day, blank))
    }

    @Test
    fun missingValuesDropOnlyTheirOwnClause() {
        val day = day(hours = List(24) { hour(it) { copy(windMs = 3f) } })
        assertEquals("Today, wind speeds are 3 m/s.", summaries.wind(day, null))
    }

    @Test
    fun precipitationCombinesPastDayAndOutlook() {
        val day = fullDay().copy(precipMm = 1.4f)
        assertEquals(
            "There has been 3 mm of precipitation in the last 24 hours. Today's total precipitation will be 1 mm. " +
                "In the next 24 hours, expect less than 1 mm of precipitation.",
            summaries.precipitation(day, 3f, 0.4f, isToday = true)
        )
    }

    @Test
    fun traceAmountsReadAsLessThanAndDryReadsDry() {
        assertEquals("Today will be dry.", summaries.precipitation(fullDay(), null, null, isToday = true))
        val trace = summaries.precipitation(fullDay(), 0.2f, null, isToday = true)
        assertTrue(trace, trace.startsWith("There has been less than 1 mm of precipitation in the last 24 hours."))
    }

    @Test
    fun snowIsMentionedWithItsDepth() {
        val day = day(offset = 3, hours = List(24) { hour(it) { copy(precipMm = 0.5f, snowCm = 0.25f) } })
        val text = summaries.precipitation(day, null, null, isToday = false)
        assertEquals(
            "Monday's total precipitation will include 6 cm of snowfall with a total of 12 mm of liquid equivalent precipitation.",
            text
        )
    }

    @Test
    fun windNamesDirectionSpeedAndGusts() {
        val day = fullDay()
        assertEquals(
            "Wind is currently 4 m/s from the east-southeast. Today, wind speeds are 4 to 5 m/s, " +
                "with gusts up to 9 m/s.",
            summaries.wind(day, day.hours[0])
        )
    }

    @Test
    fun speedsFollowTheWindUnit() {
        val kmh = DetailSummaries(UnitFormat(en, wind = WindUnit.KMH), zone, is24Hour = true, strings = en)
        assertTrue(kmh.wind(fullDay(), null).contains("14 to 18 km/h, with gusts up to 32 km/h"))
    }

    @Test
    fun temperaturesFollowFahrenheit() {
        val fahrenheit = DetailSummaries(UnitFormat(en, useFahrenheit = true), zone, is24Hour = false, strings = en)
        val text = fahrenheit.temperature(fullDay(offset = 2), null)
        assertTrue(text, text.startsWith("Sunday's low will be 30° between 4 AM and 5 AM, and the high will be 36° between 2 PM and 3 PM."))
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
        assertTrue(text, text.startsWith("Pressure is currently 1\u2009019 hPa and falling. Today, the average pressure will be"))
    }

    @Test
    fun comparisonHandlesAMissingYesterday() {
        assertEquals("There's no data from yesterday to compare with.", summaries.comparison(ComparisonMetric.UV, 1f, null, 1f))
        assertEquals("The peak UV index today is similar to yesterday.", summaries.comparison(ComparisonMetric.UV, 1.4f, 1f, 1f))
        assertEquals("The peak UV index today is higher than yesterday.", summaries.comparison(ComparisonMetric.UV, 3f, 1f, 1f))
        assertEquals("Visibility today is greater than yesterday.", summaries.comparison(ComparisonMetric.VISIBILITY, 10f, 5f, 2f))
        assertEquals("The peak UV index today is lower than yesterday.", summaries.comparison(ComparisonMetric.UV, 0f, 1f, 1f))
    }

    @Test
    fun averagesCopeWithNoForecastHighOrHistory() {
        val normals = ClimateNormals(
            locationId = "x", date = "2026-12-25", firstYear = 1970, lastYear = 2025,
            avgHighC = -1f, avgLowC = -6f, normalLowC = -14f, normalHighC = 3f,
            last30DaysMm = emptyList(), average30DaysMm = emptyList(), months = emptyList()
        )
        val temperature = summaries.averageTemperature(normals, null)
        assertTrue(temperature, temperature.startsWith("For 25 December, the normal temperature range is -14° to 3°, and the average high is -1°."))
        assertFalse(temperature.contains("Today's high"))
        assertEquals("Precipitation history isn't available.", summaries.averagePrecipitation(normals))
    }

    @Test
    fun averagePrecipitationNamesItsThirtyDays() {
        val normals = ClimateNormals(
            locationId = "x", date = "2026-12-25", firstYear = 1970, lastYear = 2025,
            avgHighC = -1f, avgLowC = -6f, normalLowC = -14f, normalHighC = 3f,
            last30DaysMm = List(31) { it * 33f / 30 }, average30DaysMm = List(31) { it * 42f / 30 }, months = emptyList()
        )
        assertEquals(
            "Historically, the average total precipitation for 25 November through 25 December is 42 mm. " +
                "Today, the total for the last 30 days is 33 mm.",
            summaries.averagePrecipitation(normals)
        )
    }

    @Test
    fun humidityAndVisibilityReadTheWholeDay() {
        assertEquals("Today, the average humidity is 90%. The dew point is -1°.", summaries.humidity(fullDay()))
        assertEquals(
            "On Saturday, the lowest visibility will be perfectly clear at 24 km, and the highest will be " +
                "perfectly clear at 24 km.",
            summaries.visibility(fullDay(offset = 1))
        )
    }

    @Test
    fun unitsShowDashesForMissingValues() {
        val units = UnitFormat(en)
        listOf(
            units.temp(null), units.speed(null), units.precipAmount(null), units.snowDepth(null),
            units.pressureText(null), units.distanceText(null)
        ).forEach { assertEquals(NO_VALUE, it) }
        assertEquals("0 mm", units.precipAmount(0f))
        assertEquals("<1 mm", units.precipAmount(0.3f))
        assertEquals("0.04 in", UnitFormat(en, precip = PrecipUnit.INCH).precipAmount(1f))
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
        assertEquals("N", en.get(compassShortRes(359f)))
        assertEquals("ESE", en.get(compassShortRes(112f)))
    }
}
