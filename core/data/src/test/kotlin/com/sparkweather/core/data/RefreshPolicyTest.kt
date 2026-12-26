package com.sparkweather.core.data

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.HourlyForecastItem
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.WeatherSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private const val MINUTE = 60_000L

class RefreshPolicyTest {
    private val place = DefaultLocations.losAngeles
    private val now = 1_800_000_000_000L
    private val refusal = OpenMeteoHttpException(429, "Open-Meteo rate limit reached (HTTP 429, host)")
    private val offline = IOException("Unable to resolve host")

    private fun hour(wmoCode: Int?) =
        HourlyForecastItem("Now", 10, 0, "", 2, 3, 0f, HourlyIconKind.CLOUDY, wmoCode = wmoCode)

    private fun fetchedAgo(ageMs: Long, wmoCode: Int? = 3): WeatherSnapshot =
        DefaultLocations.fallbackSnapshot(place).copy(
            fetchedAtEpochMs = now - ageMs,
            isLive = true,
            hourly = listOf(hour(wmoCode))
        )

    private fun dueIn(stored: WeatherSnapshot?, heldUntil: Long = 0L) =
        millisUntilRefresh(place, stored, heldUntil, now)

    @Test
    fun aYoungForecastWaitsUntilItIsFifteenMinutesOld() {
        assertEquals(14 * MINUTE, dueIn(fetchedAgo(MINUTE)))
        assertEquals(1L, dueIn(fetchedAgo(REFRESH_AGE_MS - 1)))
        assertEquals(0L, dueIn(fetchedAgo(REFRESH_AGE_MS)))
        assertEquals(0L, dueIn(fetchedAgo(3 * 60 * MINUTE)))
    }

    @Test
    fun withoutAForecastOrWithTheClockSetBackItIsDue() {
        assertEquals(0L, dueIn(null))
        assertEquals(0L, dueIn(DefaultLocations.fallbackSnapshot(place)))
        assertEquals(0L, dueIn(fetchedAgo(-60 * MINUTE)))
    }

    @Test
    fun aMovedPlaceIsDueAndASmallStepIsNot() {
        val young = fetchedAgo(MINUTE)
        val moved = place.copy(latitude = place.latitude + 0.2)
        val step = place.copy(longitude = place.longitude + 0.01)
        assertTrue(moved.isAwayFrom(place))
        assertFalse(step.isAwayFrom(place))
        assertEquals(0L, millisUntilRefresh(moved, young, 0L, now))
        assertEquals(14 * MINUTE, millisUntilRefresh(step, young, 0L, now))
    }

    @Test
    fun aForecastWithoutTheNewHourlyFiguresCountsAsOld() {
        assertEquals(0L, dueIn(fetchedAgo(MINUTE, wmoCode = null)))
    }

    @Test
    fun nothingIsAskedBeforeTheHoldEnds() {
        assertEquals(5 * MINUTE, dueIn(fetchedAgo(60 * MINUTE), heldUntil = now + 5 * MINUTE))
        assertEquals(14 * MINUTE, dueIn(fetchedAgo(MINUTE), heldUntil = now + 5 * MINUTE))
    }

    @Test
    fun theWaitAfterAFailureDoublesUpToTheRefreshAge() {
        val waits = (1..7).map { retryDelayMs(it, offline, now) / MINUTE }
        assertEquals(listOf(1L, 2L, 4L, 8L, 15L, 15L, 15L), waits)
    }

    @Test
    fun theServersOwnWaitAndItsNamedLimitsAreKept() {
        assertEquals(20 * MINUTE, retryDelayMs(1, OpenMeteoHttpException(429, "no", retryAfterMs = 20 * MINUTE), now))
        assertEquals(MINUTE, retryDelayMs(1, OpenMeteoHttpException(503, "no", retryAfterMs = 0L), now))
        val hourly = OpenMeteoHttpException(429, "rate limit reached: Hourly API request limit exceeded.")
        // now is 08:00:00 UTC: the hour has just begun, and 16 of the day are left
        assertEquals(60 * MINUTE + 61_000L, retryDelayMs(1, hourly, now))
        val daily = OpenMeteoHttpException(429, "rate limit reached: Daily API request limit exceeded.")
        assertEquals(16 * 60 * MINUTE + 61_000L, retryDelayMs(1, daily, now))
    }

    @Test
    fun retryAfterIsReadInSecondsAndAsADate() {
        assertEquals(30_000L, retryAfterMs("30", now))
        // 1_800_000_000 s is Fri, 15 Jan 2027 08:00:00 UTC
        assertEquals(90_000L, retryAfterMs("Fri, 15 Jan 2027 08:01:30 GMT", now))
        assertNull(retryAfterMs("soon", now))
        assertNull(retryAfterMs(null, now))
    }

    @Test
    fun aRefusalHoldsEveryCityAndSideBySideFailuresCountOnce() {
        val gate = RefreshGate()
        val other = DefaultLocations.tokyo
        gate.failed(place.id, refusal, now)
        gate.failed(other.id, refusal, now)
        assertEquals(MINUTE, gate.millisUntilRefresh(place, null, now))
        assertEquals(MINUTE, gate.millisUntilRefresh(DefaultLocations.reykjavik, null, now))
        // The next round's failure is the second strike
        gate.failed(place.id, refusal, now + MINUTE)
        assertEquals(2 * MINUTE, gate.millisUntilRefresh(DefaultLocations.reykjavik, null, now + MINUTE))
    }

    @Test
    fun aRefusalOutlivesTheApp() {
        var saved = 0L
        val first = RefreshGate()
        first.resume(0L, now) { saved = it }
        first.failed(place.id, refusal, now)
        assertEquals(now + MINUTE, saved)

        val second = RefreshGate()
        second.resume(saved, now + 1000L) { saved = it }
        assertEquals(MINUTE - 1000L, second.millisUntilRefresh(place, null, now + 1000L))
        second.succeeded(place.id)
        assertEquals(0L, saved)
        // Without a connection the next start may ask at once
        second.failed(place.id, offline, now)
        assertEquals(0L, saved)

        // Over, or from a clock that has been set back since
        val third = RefreshGate()
        third.resume(now - 1L, now) {}
        assertEquals(0L, third.millisUntilRefresh(place, null, now))
        val fourth = RefreshGate()
        fourth.resume(now + 72 * 60 * MINUTE, now) {}
        assertEquals(0L, fourth.millisUntilRefresh(place, null, now))
    }

    @Test
    fun aFailureOfOneCitysOwnHoldsOnlyThatCity() {
        val gate = RefreshGate()
        gate.failed(place.id, OpenMeteoHttpException(400, "bad place"), now)
        assertEquals(MINUTE, gate.millisUntilRefresh(place, null, now))
        assertEquals(0L, gate.millisUntilRefresh(DefaultLocations.tokyo, null, now))
    }

    @Test
    fun aGateOfASecondServerHoldsOnlyTheCityThatGotNoAnswer() {
        val gate = RefreshGate(isConnectionForAll = false)
        gate.failed(place.id, offline, now)
        assertTrue(gate.isHeld(place.id, now))
        assertFalse(gate.isHeld(DefaultLocations.tokyo.id, now))
        assertFalse(gate.isHeld(place.id, now + MINUTE))
        gate.failed(place.id, refusal, now)
        assertTrue(gate.isHeld(DefaultLocations.tokyo.id, now))
    }

    @Test
    fun successAndAMoveLiftTheHold() {
        val gate = RefreshGate()
        gate.failed(place.id, offline, now)
        // Moved: the city's own hold goes, the missing connection is still everybody's
        gate.moved(place.id)
        assertEquals(MINUTE, gate.millisUntilRefresh(place, null, now))
        gate.succeeded(place.id)
        assertEquals(0L, gate.millisUntilRefresh(place, null, now))
    }

    @Test
    fun aRequestThatIsOutIsNotSentTwice() {
        val gate = RefreshGate()
        gate.started(place.id)
        gate.started(place.id)
        gate.ended(place.id)
        assertEquals(REFRESH_AGE_MS, gate.millisUntilRefresh(place, null, now))
        gate.ended(place.id)
        assertEquals(0L, gate.millisUntilRefresh(place, null, now))
    }
}
