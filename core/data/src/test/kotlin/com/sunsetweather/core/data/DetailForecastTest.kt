package com.sunsetweather.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class DetailForecastTest {
    private val zone = ZoneId.of("Europe/Kyiv")

    private fun forecast(name: String) = testJson.decodeFromString<DetailForecastDto>(fixture(name))

    private fun at(date: String, time: String = "12:00") =
        ZonedDateTime.parse("${date}T$time+02:00[Europe/Kyiv]").toInstant().toEpochMilli()

    @Test
    fun groupsCapturedForecastIntoElevenLocalDays() {
        val aqi = testJson.decodeFromString<HourlyAqiDto>(fixture("aqi_kyiv.json")).byEpochSec()
        val data = buildDetailData(kyiv, forecast("forecast_kyiv.json"), aqi, CAPTURED_AT_MS)

        assertEquals((-1..9).toList(), data.days.map { it.dayOffset })
        assertEquals("2026-12-24", data.days.first().date)
        assertEquals("2027-01-03", data.days.last().date)
        data.days.forEach { day ->
            assertEquals(24, day.hours.size)
            assertEquals(0, Instant.ofEpochSecond(day.hours.first().epochSec).atZone(zone).hour)
        }
        val today = data.day(0)!!
        assertNotNull(today.highC)
        assertNotNull(today.hours[12].pressureHpa)
        assertNotNull(today.hours[12].visibilityKm)
        assertNotNull(today.hours[12].europeanAqi)
        // The air-quality forecast is shorter than the weather forecast.
        assertNull(data.day(9)!!.hours[12].europeanAqi)
    }

    @Test
    fun missingValuesStayNull() {
        // The DST captures hold only temperature and precipitation.
        val data = buildDetailData(kyiv, forecast("forecast_kyiv_dst_autumn.json"), emptyMap(), at("2026-10-25"))
        val hour = data.day(0)!!.hours[12]
        assertNotNull(hour.tempC)
        assertNull(hour.icon)
        assertNull(hour.windMs)
        assertNull(hour.humidityPct)
        assertNull(hour.visibilityKm)
        assertNull(hour.rainMm)
        assertNull(hour.europeanAqi)
        assertNull(hour.precipChancePct)
    }

    @Test
    fun explicitNullsInTheResponseStayNull() {
        val json = """{"timezone":"Europe/Kyiv","utc_offset_seconds":7200,
            "hourly":{"time":[1798149600,1798153200],"temperature_2m":[1.5,null],"precipitation":[null,0.2],
            "rain":[null,0.2],"showers":[null,null]},
            "daily":{"time":[1798149600],"temperature_2m_max":[null],"precipitation_sum":[null]}}"""
        val day = buildDetailData(kyiv, testJson.decodeFromString(json), emptyMap(), CAPTURED_AT_MS).day(0)!!
        assertNull(day.hours[1].tempC)
        assertNull(day.hours[0].precipMm)
        assertNull(day.hours[0].rainMm)
        assertEquals(0.2f, day.hours[1].rainMm!!, 0.001f)
        assertNull(day.highC)
        assertNull(day.lowC)
        assertNull(day.precipMm)
    }

    @Test
    fun autumnDstDayHas25Hours() {
        val data = buildDetailData(kyiv, forecast("forecast_kyiv_dst_autumn.json"), emptyMap(), at("2026-10-25"))
        assertEquals(25, data.day(0)!!.hours.size)
        assertEquals(24, data.day(-1)!!.hours.size)
        assertEquals(24, data.day(1)!!.hours.size)
        assertNotNull(data.day(0)!!.highC)
        assertNotNull(data.day(1)!!.highC)
    }

    @Test
    fun springDstDayHas23Hours() {
        val data = buildDetailData(kyiv, forecast("forecast_kyiv_dst_spring.json"), emptyMap(), at("2026-03-29"))
        assertEquals(23, data.day(0)!!.hours.size)
        assertEquals(24, data.day(1)!!.hours.size)
    }

    @Test
    fun cachedDaysAreRelabelledAsDaysPass() {
        val data = buildDetailData(kyiv, forecast("forecast_kyiv.json"), emptyMap(), CAPTURED_AT_MS)
        val later = data.rebasedTo("my_location", at("2026-12-27"))!!
        assertEquals("2026-12-27", later.day(0)!!.date)
        assertEquals(-1, later.days.first().dayOffset)
        assertEquals(7, later.days.last().dayOffset)
        assertEquals("my_location", later.locationId)
        assertEquals(data.fetchedAtEpochMs, later.fetchedAtEpochMs)
        assertNull(data.rebasedTo(kyiv.id, at("2027-02-01")))
    }
}
