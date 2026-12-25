package com.sunsetweather.core.data

import com.sunsetweather.core.model.DefaultLocations
import com.sunsetweather.core.model.HourlyIconKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** Reykjavik in December: the sun rises within the hour that is still dark in the hourly data. */
class SnapshotNowTest {
    private fun snapshot(azimuth: Float) = OpenMeteoClient().toSnapshot(
        DefaultLocations.kyiv,
        OpenMeteoForecastDto(
            timezone = "Atlantic/Reykjavik",
            current = OpenMeteoCurrentDto(time = "2026-12-25T11:45", temperature = 2f, isDay = 1, weatherCode = 0),
            hourly = OpenMeteoHourlyDto(
                time = listOf("2026-12-25T11:00", "2026-12-25T12:00"),
                temperature = listOf(5f, 3f),
                weatherCode = listOf(0, 0),
                isDay = listOf(0, 1)
            ),
            daily = OpenMeteoDailyDto(time = listOf("2026-12-25"))
        ),
        DefaultLocations.fallbackSnapshot().astronomy.copy(solarElevationDeg = 1f, solarAzimuthDeg = azimuth),
        null,
        0L
    )

    @Test
    fun aLowSunIsNamedByWhetherItRisesOrSets() {
        assertEquals("Sunrise", snapshot(azimuth = 160f).current.conditionLabel)
        assertEquals("Sunset", snapshot(azimuth = 200f).current.conditionLabel)
    }

    @Test
    fun theNowColumnMatchesTheHeader() {
        val now = snapshot(azimuth = 160f).hourly.first()
        assertEquals(HourlyIconKind.SUN, now.icon)
        assertEquals(2, now.tempC)
    }
}
