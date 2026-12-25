package com.sparkweather.core.data

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class ForecastNowTest {
    private val losAngeles = DefaultLocations.losAngeles
    private val kathmandu = SavedLocation(
        id = "kathmandu", name = "Kathmandu", latitude = 27.7172, longitude = 85.324, timezoneId = "Asia/Kathmandu"
    )
    private val day = DefaultLocations.fallbackSnapshot().astronomy.copy(solarElevationDeg = 30f)
    private val night = day.copy(solarElevationDeg = -30f)

    private fun epochMs(place: SavedLocation, local: String): Long =
        LocalDateTime.parse(local).atZone(ZoneId.of(place.timezoneId)).toInstant().toEpochMilli()

    /**
     * A forecast fetched at [fetchedLocal], as Open-Meteo answers: the day before and ten days, all
     * local times written with the offset of the fetch. An hour's temperature is its place in the list.
     */
    private fun fetched(place: SavedLocation, fetchedLocal: String, rainHourOfDay: Int = -1): WeatherSnapshot {
        val zone = ZoneId.of(place.timezoneId)
        val at = LocalDateTime.parse(fetchedLocal)
        val offset: ZoneOffset = zone.rules.getOffset(at)
        val times = (0 until 11 * 24).map { at.toLocalDate().minusDays(1).atStartOfDay().plusHours(it.toLong()) }
        val dates = (0 until 10).map { at.toLocalDate().plusDays(it.toLong()) }
        val forecast = OpenMeteoForecastDto(
            timezone = place.timezoneId,
            utcOffsetSeconds = offset.totalSeconds,
            current = OpenMeteoCurrentDto(
                time = at.withMinute(at.minute / 15 * 15).toString(),
                temperature = 99f,
                apparentTemperature = 97f,
                humidity = 50f,
                weatherCode = 3,
                windSpeed = 2f
            ),
            hourly = OpenMeteoHourlyDto(
                time = times.map { it.toString() },
                temperature = times.indices.map { it.toFloat() },
                weatherCode = times.map { if (it.hour == rainHourOfDay) 63 else 0 },
                precipitation = times.map { if (it.hour == rainHourOfDay) 2.5f else 0f },
                humidity = times.map { 70f },
                pressure = times.indices.map { 1000f + it },
                windSpeed = times.map { 5f }
            ),
            daily = OpenMeteoDailyDto(
                time = dates.map(LocalDate::toString),
                tempMax = dates.indices.map { 20f + it },
                tempMin = dates.indices.map { 10f + it },
                uvIndexMax = dates.indices.map { 3f + it }
            )
        )
        return OpenMeteoClient().toSnapshot(place, forecast, day, null, epochMs(place, fetchedLocal))
    }

    private fun WeatherSnapshot.labels(count: Int) = hourly.take(count).map { it.time }

    @Test
    fun withinTheHourNothingChanges() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:05")
        val shown = snapshot.readAt(epochMs(losAngeles, "2026-12-25T16:50"))
        assertEquals(snapshot.copy(hourly = snapshot.hourly.take(SHOWN_HOURS)), shown)
    }

    @Test
    fun theNextHourDropsTheFirstAndKeepsFreshConditions() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:40")
        val shown = snapshot.readAt(epochMs(losAngeles, "2026-12-25T17:10"))
        assertFalse(shown.isOutdated)
        assertEquals(snapshot.current, shown.current)
        assertEquals(listOf("Now", "6PM", "7PM"), shown.labels(3))
        assertEquals(99, shown.hourly[0].tempC)
        assertEquals(snapshot.hourly[0].icon, shown.hourly[0].icon)
    }

    @Test
    fun oldConditionsGiveWayToTheForecastForThisHour() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:05", rainHourOfDay = 19)
        val shown = snapshot.readAt(epochMs(losAngeles, "2026-12-25T19:21"), night)
        assertTrue(shown.isOutdated)
        assertTrue(shown.isLive)
        assertEquals(listOf("Now", "8PM", "9PM"), shown.labels(3))
        // 19:00 of the second day in the list
        assertEquals(43, shown.current.tempC)
        assertEquals(43, shown.hourly[0].tempC)
        assertEquals("Rain", shown.current.conditionLabel)
        assertEquals(WeatherCondition.HEAVY_RAIN, shown.current.condition)
        assertTrue(shown.current.precipIntensityNorm > 0f)
        assertEquals(70, shown.current.humidityPct)
        assertEquals(1043, shown.current.pressureHpa)
        assertEquals("Rising", shown.current.pressureTrend)
        assertNull(shown.current.feelsLikeC)
        assertNull(shown.current.dewPointC)
        assertNull(shown.current.visibilityKm)
        assertNull(shown.airQuality)
    }

    @Test
    fun midnightMakesTheNextDayToday() {
        val snapshot = fetched(losAngeles, "2026-12-25T22:30")
        val fresh = snapshot.readAt(epochMs(losAngeles, "2026-12-26T00:10"), night)
        assertEquals(listOf("Today", "Sun"), fresh.daily.take(2).map { it.day })
        assertEquals(21, fresh.current.highC)
        assertEquals(11, fresh.current.lowC)
        assertEquals(4f, fresh.current.uvMaxToday)
        assertEquals(listOf("Now", "1AM"), fresh.labels(2))

        val justAfter = fetched(losAngeles, "2026-12-25T23:50").readAt(epochMs(losAngeles, "2026-12-26T00:05"))
        // The measured temperature still holds; the range is the new day's
        assertEquals(99, justAfter.current.tempC)
        assertEquals(21, justAfter.current.highC)
    }

    @Test
    fun hoursAndDaysAreTheCitysWhateverThePhoneThinks() {
        // 23:40 in Tokyo is the morning before in Los Angeles
        val tokyo = DefaultLocations.tokyo
        val shown = fetched(tokyo, "2026-12-25T23:40").readAt(epochMs(tokyo, "2026-12-26T02:15"), night)
        assertEquals(listOf("Now", "3AM"), shown.labels(2))
        assertEquals("Today", shown.daily[0].day)
        assertEquals("Sun", shown.daily[1].day)
        assertEquals(21, shown.current.highC)
    }

    @Test
    fun forecastsStoredWithoutTimesCountFromTheFetch() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:40")
        val old = snapshot.copy(
            hourly = snapshot.hourly.map {
                it.copy(epochSec = 0L, wmoCode = null, tempExactC = null, humidityPct = null, pressureHpa = null)
            }
        )
        val shown = old.readAt(epochMs(losAngeles, "2026-12-25T19:05"), night)
        assertEquals(listOf("Now", "8PM"), shown.labels(2))
        assertEquals(old.hourly[3].tempC, shown.current.tempC)
        assertEquals(epochMs(losAngeles, "2026-12-25T19:00") / 1000, shown.hourly[0].epochSec)
        assertEquals("Clear", shown.current.conditionLabel)
        assertNull(shown.current.humidityPct)
        assertNull(shown.current.pressureHpa)
        assertNull(shown.current.pressureTrend)
    }

    @Test
    fun anOldForecastNamesItsIconByTheSunOfNow() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:05")
        val old = snapshot.copy(hourly = snapshot.hourly.map { it.copy(wmoCode = null, icon = HourlyIconKind.SUN) })
        assertEquals("Sunny", old.readAt(epochMs(losAngeles, "2026-12-25T18:00"), day).current.conditionLabel)
        assertEquals("Clear", old.readAt(epochMs(losAngeles, "2026-12-25T18:00"), night).current.conditionLabel)
    }

    @Test
    fun allDownloadedHoursAreStoredAndADaysWorthHandedOn() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:05")
        // From 4PM on the first of ten days to 11PM on the last
        assertEquals(10 * 24 - 16, snapshot.hourly.size)
        assertEquals(SHOWN_HOURS, snapshot.readAt(snapshot.fetchedAtEpochMs).hourly.size)

        val daysLater = snapshot.readAt(epochMs(losAngeles, "2026-12-30T09:10"), day)
        assertEquals(SHOWN_HOURS, daysLater.hourly.size)
        assertEquals(listOf("Now", "10AM"), daysLater.labels(2))
        assertEquals(daysLater.hourly[0].tempC, daysLater.current.tempC)

        val lastEvening = snapshot.readAt(epochMs(losAngeles, "2027-01-03T22:30"), night)
        assertEquals(listOf("Now", "11PM"), lastEvening.hourly.map { it.time })
    }

    /** As stored by versions that kept 24 hours and none of the fields that stand in for the present. */
    private fun WeatherSnapshot.asStoredBefore(): WeatherSnapshot {
        val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
        val added = setOf("wmoCode", "tempExactC", "humidityPct", "pressureHpa", "uvIndex", "uvMax", "isOutdated")
        fun strip(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.filterKeys { it !in added }.mapValues { strip(it.value) })
            is JsonArray -> JsonArray(element.map(::strip))
            else -> element
        }
        val day = copy(hourly = hourly.take(24))
        val tree = json.encodeToJsonElement(WeatherSnapshot.serializer(), day).jsonObject
        // The current conditions had these already
        val old = JsonObject(tree.mapValues { (key, value) -> if (key == "current") value else strip(value) })
        return json.decodeFromString(WeatherSnapshot.serializer(), old.toString())
    }

    @Test
    fun aForecastStoredWith24HoursStillLoads() {
        val old = fetched(losAngeles, "2026-12-25T16:05").asStoredBefore()
        assertEquals(24, old.hourly.size)
        assertNull(old.hourly[0].wmoCode)
        assertNull(old.daily[0].uvMax)
        assertEquals(99, old.readAt(epochMs(losAngeles, "2026-12-25T16:30")).current.tempC)

        val laterThatDay = old.readAt(epochMs(losAngeles, "2026-12-26T15:00"), day)
        assertEquals(listOf("Now"), laterThatDay.hourly.map { it.time })
        val nextEvening = old.readAt(epochMs(losAngeles, "2026-12-26T17:00"), night)
        assertTrue(nextEvening.isLive)
        assertTrue(nextEvening.hourly.isEmpty())
        assertEquals(9, nextEvening.daily.size)
    }

    @Test
    fun pastTheStoredHoursOnlyTheDaysAreLeft() {
        val full = fetched(losAngeles, "2026-12-25T16:05")
        val shown = full.copy(hourly = full.hourly.take(24)).readAt(epochMs(losAngeles, "2026-12-26T17:00"), night)
        assertTrue(shown.isLive)
        assertTrue(shown.isOutdated)
        assertTrue(shown.hourly.isEmpty())
        assertNull(shown.current.tempC)
        assertNull(shown.current.windSpeedMs)
        assertEquals(OUT_OF_DATE, shown.current.conditionLabel)
        assertEquals(WeatherCondition.CLEAR_NIGHT, shown.current.condition)
        assertEquals("Today", shown.daily.first().day)
        assertEquals(21, shown.current.highC)
        assertEquals(9, shown.daily.size)
    }

    @Test
    fun aForecastThatHasRunOutShowsNothing() {
        val shown = fetched(losAngeles, "2026-12-25T16:05").readAt(epochMs(losAngeles, "2027-01-05T09:00"), day)
        assertFalse(shown.isLive)
        assertTrue(shown.isOutdated)
        assertTrue(shown.hourly.isEmpty())
        assertTrue(shown.daily.isEmpty())
        assertNull(shown.current.tempC)
        assertNull(shown.current.highC)
        assertNull(shown.airQuality)
    }

    @Test
    fun aZoneOffTheWholeHourKeepsItsOwnHours() {
        val snapshot = fetched(kathmandu, "2026-12-25T10:50")
        val shown = snapshot.readAt(epochMs(kathmandu, "2026-12-25T12:05"), day)
        assertEquals(listOf("Now", "1PM"), shown.labels(2))
        // 10:50 in Kathmandu: its own 11 o'clock is ten minutes away
        assertEquals(10 * 60_000L, snapshot.millisUntilReadingChanges(epochMs(kathmandu, "2026-12-25T10:50")))
    }

    @Test
    fun theReadingAlsoChangesWhenTheFetchGoesStale() {
        val snapshot = fetched(losAngeles, "2026-12-25T16:20")
        assertEquals(10 * 60_000L, snapshot.millisUntilReadingChanges(epochMs(losAngeles, "2026-12-25T17:10")))
        assertEquals(30 * 60_000L, snapshot.millisUntilReadingChanges(epochMs(losAngeles, "2026-12-25T17:30")))
    }

    @Test
    fun theClocksGoingBackRepeatsAnHour() {
        // Daylight saving ends in Los Angeles on 1 November 2026 at 2AM
        val snapshot = fetched(losAngeles, "2026-10-31T23:10")
        assertEquals(listOf("Now", "12AM", "1AM", "1AM", "2AM"), snapshot.readAt(snapshot.fetchedAtEpochMs).labels(5))
        val twoHoursOn = snapshot.fetchedAtEpochMs + 2 * 3_600_000L
        assertEquals(listOf("Now", "1AM", "2AM"), snapshot.readAt(twoHoursOn, night).labels(3))
        assertNotNull(snapshot.readAt(twoHoursOn, night).current.tempC)
        assertEquals("Today", snapshot.readAt(twoHoursOn, night).daily[0].day)
    }
}
