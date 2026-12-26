package com.sparkweather.app

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.MarineSite
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PresentForecastTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val fetched = ZonedDateTime.of(2026, 12, 25, 16, 5, 0, 0, zone)
    private var now = fetched.toInstant().toEpochMilli()

    private val snapshot: WeatherSnapshot =
        DefaultLocations.fallbackSnapshot(DefaultLocations.losAngeles, WeatherCondition.CLEAR_DAY).let {
            it.copy(
                fetchedAtEpochMs = now,
                isLive = true,
                astronomy = it.astronomy.copy(nowEpochSec = now / 1000)
            )
        }
    private val id = snapshot.location.id
    private val holder = PresentSnapshots(mapOf(id to snapshot)) { now }

    private fun sky(of: WeatherSnapshot) = of.copy(astronomy = of.astronomy.copy(nowEpochSec = now / 1000))

    private fun moveOn(beforeRest: () -> Unit = {}) = runBlocking { holder.moveOn(::sky) { beforeRest() } }

    @Test
    fun aMomentLaterNothingIsTouched() {
        val before = holder.shown.getValue(id)
        now += 60_000L
        moveOn()
        assertSame(before, holder.shown.getValue(id))
    }

    @Test
    fun hoursLaterItIsReadFromTheForecast() {
        now += 3 * 3_600_000L
        moveOn()
        val shown = holder.shown.getValue(id)
        assertEquals(snapshot.hourly[3].tempC, shown.current.tempC)
        assertNull(shown.current.feelsLikeC)
        assertEquals(now / 1000, shown.astronomy.nowEpochSec)
    }

    @Test
    fun aDownloadDuringTheWaitWins() {
        now += 3 * 3_600_000L
        val newer = snapshot.copy(fetchedAtEpochMs = now, current = snapshot.current.copy(tempC = 30))
        moveOn { holder[id] = newer }
        assertEquals(30, holder.shown.getValue(id).current.tempC)
    }

    /** Whole hours from the one it was fetched in, for Santa Monica's stretch of coast. */
    private fun waves(ageMs: Long = 0L, height: Float = 0.8f, at: SavedLocation = snapshot.location) = WaveForecast(
        now - ageMs, fetched.withMinute(0).toEpochSecond(), List(120) { height },
        MarineSite(at.latitude, at.longitude, at.latitude, at.longitude)
    )

    @Test
    fun wavesArriveAfterTheWeatherAndNeitherIsLost() {
        val old = waves(ageMs = 4 * 3_600_000L)
        val new = waves(height = 1.2f)
        holder.addWaves(id, old)
        assertEquals(old, holder.shown.getValue(id).waves)
        assertEquals(snapshot.current, holder.shown.getValue(id).current)
        holder.addWaves(id, new)
        // Weather that was asked for before them comes in with the old ones, or with none
        holder[id] = snapshot.copy(current = snapshot.current.copy(tempC = 30), waves = old)
        assertEquals(new, holder.shown.getValue(id).waves)
        holder[id] = snapshot
        assertEquals(new, holder.shown.getValue(id).waves)
        assertEquals(new, holder.fetched(id)?.waves)
    }

    @Test
    fun wavesDuringTheWaitDoNotHoldTheHourBack() {
        now += 3 * 3_600_000L
        val new = waves()
        moveOn { holder.addWaves(id, new) }
        assertEquals(snapshot.hourly[3].tempC, holder.shown.getValue(id).current.tempC)
        assertEquals(new, holder.shown.getValue(id).waves)
    }

    @Test
    fun wavesOfACityThatIsGoneAreDropped() {
        holder.remove(id)
        holder.addWaves(id, waves())
        assertNull(holder.shown[id])
        assertNull(holder.fetched(id))
    }

    @Test
    fun aPlaceThatHasMovedShowsNothingOfItsOldCoast() {
        holder.addWaves(id, waves())
        holder.moveTo(snapshot.location.copy(latitude = snapshot.location.latitude + 0.001))
        assertEquals(waves(), holder.shown.getValue(id).waves)
        holder.moveTo(DefaultLocations.tokyo.copy(id = id))
        assertNull(holder.shown.getValue(id).waves)
        assertNull(holder.fetched(id)?.waves)
    }

    @Test
    fun aRemovedCityStaysRemoved() {
        now += 3 * 3_600_000L
        moveOn { holder.remove(id) }
        assertNull(holder.shown[id])
    }

    @Test
    fun theNoteSaysWhenItWasSaved() {
        val en = TestAppStrings.english()
        val at = fetched.toInstant().toEpochMilli()
        assertEquals("Showing a saved forecast (16:05).", savedNote(at, at + 7_200_000L, zone, true, en))
        assertEquals("Showing a saved forecast (25 Dec, 4:05PM).", savedNote(at, at + 86_400_000L, zone, false, en))
    }
}
