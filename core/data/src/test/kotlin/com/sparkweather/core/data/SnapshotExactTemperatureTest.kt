package com.sparkweather.core.data

import com.sparkweather.core.model.DefaultLocations
import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotExactTemperatureTest {
    @Test
    fun aRoundedZeroKeepsItsFrost() {
        val current = OpenMeteoClient().toSnapshot(
            DefaultLocations.losAngeles,
            OpenMeteoForecastDto(
                timezone = "America/Los_Angeles",
                current = OpenMeteoCurrentDto(time = "2026-12-25T11:45", temperature = -0.4f, isDay = 1, weatherCode = 0),
                hourly = OpenMeteoHourlyDto(time = listOf("2026-12-25T11:00"), temperature = listOf(-0.4f), weatherCode = listOf(0), isDay = listOf(1)),
                daily = OpenMeteoDailyDto(time = listOf("2026-12-25"))
            ),
            DefaultLocations.fallbackSnapshot().astronomy, null, 0L
        ).current
        assertEquals(0, current.tempC)
        assertEquals(-0.4f, current.tempExactC!!, 0f)
    }
}
