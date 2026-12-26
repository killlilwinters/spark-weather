package com.sparkweather.core.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarineForecastTest {
    private val marine = Json { ignoreUnknownKeys = true }.decodeFromString(
        MarineForecast.serializer(),
        """{"latitude":43.125,"longitude":27.958344,"timezone":"GMT",
            "hourly":{"time":[3600,7200,10800],"wave_height":[0.64,null,0.0]}}"""
    )

    @Test fun coastalHoursKeepGapsAndCalmWater() {
        val waves = marine.near(43.21, 27.91, 123)
        assertNull(waves.heightAt(3599))
        assertEquals(0.64f, waves.heightAt(7199))
        assertNull(waves.heightAt(7200))
        assertEquals(0f, waves.heightAt(10800))
        assertNull(waves.heightAt(14400))
    }

    @Test fun rejectDistantOrMissingSeaCells() {
        assertTrue(marine.near(43.5, 27.91, 123).metres.isEmpty())
        val missing = marine.copy(hourly = marine.hourly.copy(wave_height = listOf(null, null, null)))
        assertTrue(missing.near(43.21, 27.91, 123).metres.isEmpty())
    }
}
