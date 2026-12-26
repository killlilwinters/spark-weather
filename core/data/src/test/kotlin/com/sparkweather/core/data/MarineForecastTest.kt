package com.sparkweather.core.data

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherCondition
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private val marineJson = Json { ignoreUnknownKeys = true }

class MarineForecastTest {
    private val marine = marineJson.decodeFromString(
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

    @Test fun gpsDriftReusesTheOriginalLookupButCannotCrossTheSeaCutoff() {
        val origin = DefaultLocations.losAngeles.copy(latitude = 34.0, longitude = -118.5)
        val hours = MarineForecast.Hours(List(168) { it * 3600L }, List(168) { 0.8f })
        val sea = MarineForecast(33.74, origin.longitude, hours)
        val waves = sea.near(origin.latitude, origin.longitude, 1000L)
        assertTrue(waves.reusableAt(origin.copy(latitude = 34.00004), 2000L))
        assertFalse(waves.reusableAt(origin.copy(latitude = 34.02), 2000L)) // still nearby but >30 km from sea
        assertFalse(waves.reusableAt(origin.copy(latitude = 33.9), 2000L))
        assertFalse(waves.reusableAt(origin, 1000L + 3 * 3_600_000L))
        val empty = sea.near(34.02, origin.longitude, 1000L)
        assertTrue(empty.reusableAt(origin.copy(latitude = 34.021), 23 * 3_600_000L))
        assertFalse(empty.reusableAt(origin, 2000L))
        assertFalse(empty.reusableAt(origin.copy(latitude = 34.02), 1000L + 24 * 3_600_000L))
    }

    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val beach = DefaultLocations.losAngeles.copy(latitude = 34.0, longitude = -118.5)
    private val farBeach = beach.copy(id = "far", latitude = 36.6, longitude = -121.9)

    /** A full forecast from the start of the hour [now] is in, asked for [ageMs] ago. */
    private fun wavesAt(place: SavedLocation, ageMs: Long = 0L, height: Float = 0.8f) =
        MarineForecast(place.latitude, place.longitude, MarineForecast.Hours(List(168) { now / 1000 + it * 3600L }, List(168) { height }))
            .near(place.latitude, place.longitude, now - ageMs)

    private fun weather(place: SavedLocation, waves: WaveForecast?) =
        DefaultLocations.fallbackSnapshot(place, WeatherCondition.CLEAR_DAY).copy(fetchedAtEpochMs = now, waves = waves)

    @Test fun storedHoursAreShownPastThreeHoursForAsLongAsTheyLast() {
        val snapshot = weather(beach, wavesAt(beach))
        val late = snapshot.readAt(now + 20 * hour)
        assertFalse(late.waves!!.isRecentAt(now + 20 * hour)) // Time to ask again, not to hide them
        assertEquals(0.8f, late.waves!!.heightAt(now / 1000 + 20 * 3600))
        assertTrue(late.waves!!.coversHour(now / 1000 + 167 * 3600))
        // Past the stored hours there is nothing, never a made-up figure
        assertNull(late.waves!!.heightAt(now / 1000 + 168 * 3600))
        assertFalse(late.waves!!.coversHour(now / 1000 + 168 * 3600))
        // The age of the waves is no reason to read the weather anew
        assertEquals(snapshot.copy(waves = null).millisUntilReadingChanges(now), snapshot.millisUntilReadingChanges(now))
    }

    @Test fun anHourWithoutAReadingIsNotCovered() {
        val waves = WaveForecast(123, 3600, listOf(0.5f, null, 0.7f, 0.8f))
        assertFalse(waves.coversHour(0)) // Before the first
        assertTrue(waves.coversHour(3600))
        assertFalse(waves.coversHour(7200)) // The gap, although later hours follow
        assertTrue(waves.coversHour(10800))
        assertFalse(waves.coversHour(18000)) // After the last
        // A city's hour in a half-hour zone needs both samples it lies in
        assertFalse(waves.coversHour(5400))
        assertTrue(waves.coversHour(12600))
        assertFalse(waves.coversHour(16200))
    }

    @Test fun aFailureAndAHoldKeepTheStoredWaves() = runBlocking {
        val stored = wavesAt(beach, ageMs = 5 * hour)
        val requests = MarineRequests(clock = { now })
        assertEquals(stored, requests.wavesFor(beach, stored, isAsked = false) { throw IOException("timeout") })
        // Held now: not asked again, and still kept
        assertEquals(stored, requests.wavesFor(beach, stored, isAsked = false) { error("must wait") })
        // But not those of a coast the place has left
        assertNull(requests.wavesFor(farBeach, stored, isAsked = false) { throw IOException("timeout") })
    }

    @Test fun recentWavesAreNotAskedForAgain() = runBlocking {
        val stored = wavesAt(beach, ageMs = 2 * hour)
        assertEquals(stored, MarineRequests(clock = { now }).wavesFor(beach, stored, isAsked = true) { error("asked") })
    }

    @Test fun aRefusalOfTheServerOutlivesARestartAndHoldsEveryCity() = runBlocking {
        var time = now
        var until = 0L
        fun start() = MarineRequests(until, { time }) { until = it }
        val refusal = OpenMeteoHttpException(429, "hourly limit", retryAfterMs = 2 * hour)
        assertNull(start().wavesFor(beach, null, isAsked = false) { throw refusal })
        assertEquals(now + 2 * hour, until)
        time = until - 1
        assertNull(start().wavesFor(farBeach, null, isAsked = false) { error("must wait") })
        time = until
        val fresh = wavesAt(farBeach)
        assertEquals(fresh, start().wavesFor(farBeach, null, isAsked = false) { fresh })
    }

    @Test fun aTimeoutIsNotStoredAndHoldsBackNoOtherCity() = runBlocking {
        var until = 0L
        val requests = MarineRequests(clock = { now }) { until = it }
        requests.wavesFor(beach, null, isAsked = false) { throw IOException("timeout") }
        assertEquals(0L, until)
        val fresh = wavesAt(farBeach)
        assertEquals(fresh, requests.wavesFor(farBeach, null, isAsked = false) { fresh })
    }

    @Test fun whatTheUserAsksForWaitsForNothing() = runBlocking {
        val requests = MarineRequests(clock = { now })
        val fresh = wavesAt(beach)
        requests.wavesFor(beach, null, isAsked = false) { throw OpenMeteoHttpException(429, "no") }
        assertNull(requests.wavesFor(beach, null, isAsked = false) { error("must wait") })
        assertEquals(fresh, requests.wavesFor(beach, null, isAsked = true) { fresh })
    }

    @Test fun aMovedPlaceLosesTheOldCoastAndItsHold() = runBlocking {
        val snapshot = weather(beach, wavesAt(beach))
        assertEquals(snapshot, snapshot.withWavesOf(beach.copy(latitude = 34.01)))
        assertNull(snapshot.withWavesOf(farBeach).waves)

        val requests = MarineRequests(clock = { now })
        requests.wavesFor(beach, null, isAsked = false) { throw IOException("timeout") }
        requests.moved(beach.id)
        val fresh = wavesAt(farBeach)
        assertEquals(fresh, requests.wavesFor(farBeach.copy(id = beach.id), null, isAsked = false) { fresh })
    }

    @Test fun whoeverWritesLaterLosesNeitherWeatherNorWaves() {
        val old = wavesAt(beach, ageMs = 4 * hour)
        val new = wavesAt(beach, height = 1.2f)
        assertEquals(new, weather(beach, old).withNewestWaves(new).waves)
        assertEquals(new, weather(beach, new).withNewestWaves(old).waves)
        assertEquals(old, weather(beach, null).withNewestWaves(old).waves)
        assertEquals(old, weather(beach, old).withNewestWaves(null).waves)
        // The weather is of the new place already, the stored waves are not
        assertNull(weather(farBeach, null).withNewestWaves(old).waves)
    }

    @Test fun rejectDistantOrMissingSeaCells() {
        assertTrue(marine.near(43.5, 27.91, 123).metres.isEmpty())
        val missing = marine.copy(hourly = marine.hourly.copy(wave_height = listOf(null, null, null)))
        assertTrue(missing.near(43.21, 27.91, 123).metres.isEmpty())
    }
}
