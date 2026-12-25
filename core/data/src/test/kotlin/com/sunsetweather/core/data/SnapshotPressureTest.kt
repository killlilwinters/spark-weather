package com.sunsetweather.core.data

import com.sunsetweather.core.model.DefaultLocations
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/** The main screen's cards read the same sea-level pressure as the sheets. */
class SnapshotPressureTest {
    @Test
    fun usesSeaLevelPressureAndSkipsYesterdayInDailyRows() {
        // Yesterday and today; now is 01:00 today and pressure falls one hectopascal an hour.
        val times = (0 until 48).map { LocalDateTime.parse("2026-12-24T00:00").plusHours(it.toLong()).toString() }
        val forecast = OpenMeteoForecastDto(
            timezone = "Europe/Kyiv",
            current = OpenMeteoCurrentDto(time = "2026-12-25T01:00", pressure = 1000f),
            hourly = OpenMeteoHourlyDto(
                time = times,
                pressure = times.indices.map { 1025f - it },
                precipitation = times.map { 1f }
            ),
            daily = OpenMeteoDailyDto(
                time = listOf("2026-12-24", "2026-12-25", "2026-12-26"),
                tempMax = listOf(10f, 3f, 4f),
                tempMin = listOf(5f, -2f, 0f)
            )
        )
        val snapshot = OpenMeteoClient().toSnapshot(
            DefaultLocations.kyiv, forecast, DefaultLocations.fallbackSnapshot().astronomy, null, 0L
        )
        assertEquals(1000, snapshot.current.pressureHpa)
        assertEquals("Falling", snapshot.current.pressureTrend)
        assertEquals(24f, snapshot.current.precip24hMm, 0.001f)
        assertEquals(listOf("Today", "Sat"), snapshot.daily.map { it.day })
        assertEquals(3, snapshot.current.highC)
        assertEquals(-2, snapshot.current.lowC)
    }
}
