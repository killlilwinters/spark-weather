package com.sunsetweather.core.data

import com.sunsetweather.core.model.DefaultLocations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

/** What the main screen's small charts are drawn from. */
class SnapshotHoursTest {
    private val times = (0 until 72).map { LocalDateTime.parse("2026-12-24T00:00").plusHours(it.toLong()) }

    /** Now is 13:20 on the second of three days; the sun is up from 08:00 to 15:59. */
    private val snapshot = OpenMeteoClient().toSnapshot(
        DefaultLocations.kyiv,
        OpenMeteoForecastDto(
            timezone = "Europe/Kyiv",
            current = OpenMeteoCurrentDto(time = "2026-12-25T13:15", windSpeed = 4f),
            hourly = OpenMeteoHourlyDto(
                time = times.map { it.toString() },
                windSpeed = times.map { 1f + it.hour / 10f },
                windGusts = times.map { 5f + it.hour / 10f },
                precipitation = times.map { if (it.hour == 6 || it.hour == 7) 0.4f else 0f },
                snowfall = times.map { if (it.hour == 7) 0.1f else 0f },
                isDay = times.map { if (it.hour in 8..15) 1 else 0 }
            ),
            daily = OpenMeteoDailyDto(
                time = listOf("2026-12-24", "2026-12-25", "2026-12-26"),
                windMax = listOf(3.3f, 3.3f, 3.3f),
                precipSum = listOf(0f, 0.8f, 0.2f)
            )
        ),
        DefaultLocations.fallbackSnapshot().astronomy,
        null,
        0L
    )

    @Test
    fun aDayCarriesItsOwnHours() {
        val today = snapshot.daily.first()
        assertEquals(24, today.hours.windMs.size)
        assertEquals(1f, today.hours.windMs.first(), 0f)
        assertEquals(12, today.hours.precipMm.size)
        assertEquals(0.8f, today.hours.precipMm[3], 0.001f)
        assertEquals(0f, today.hours.precipMm[4], 0f)
        assertEquals(listOf(3), today.hours.isSnow.indices.filter { today.hours.isSnow[it] })
        assertEquals((4..7).toList(), today.hours.isDay.indices.filter { today.hours.isDay[it] })
        assertEquals(0.8f, today.precipExactMm!!, 0.001f)
    }

    @Test
    fun theDaysLowestWindIsMeasuredNotGuessed() {
        assertEquals(1, snapshot.daily.first().windMinMs)
        assertEquals(3, snapshot.daily.first().windMaxMs)
    }

    @Test
    fun hoursKnowWhenTheyAre() {
        assertEquals(Instant.parse("2026-12-25T11:00:00Z").epochSecond, snapshot.hourly.first().epochSec)
        assertEquals(3600L, snapshot.hourly[1].epochSec - snapshot.hourly[0].epochSec)
        assertEquals(2.3f, snapshot.hourly.first().windExactMs!!, 0.001f)
    }

    @Test
    fun sunEventsAreTodaysAndTomorrowsInOrder() {
        val at = Instant.parse("2026-12-25T11:20:00Z")
        val kyiv = SunCalcService().sunEvents(50.45, 30.52, "Europe/Kyiv", at)
        assertEquals(listOf(true, false, true, false), kyiv.map { it.isSunrise })
        assertEquals(kyiv.sortedBy { it.epochSec }, kyiv)
        assertTrue(kyiv[0].epochSec < at.epochSecond && kyiv[1].epochSec > at.epochSecond)
        // Longyearbyen has no sun in December
        assertTrue(SunCalcService().sunEvents(78.22, 15.65, "Arctic/Longyearbyen", at).isEmpty())
    }
}
