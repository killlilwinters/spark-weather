package com.sparkweather.core.data

import com.sparkweather.core.model.WeatherDetailData
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DetailRepositoryTest {
    private var now = CAPTURED_AT_MS
    private val store = MemoryStore()

    private fun repository(http: HttpText) = DetailRepository(store, http) { now }

    private fun forecastHttp(aqiFails: Boolean = false) = FakeHttp { url ->
        delay(20)
        if (url.host.startsWith("air-quality")) {
            if (aqiFails) throw OpenMeteoHttpException(500, "down")
            fixture("aqi_kyiv.json")
        } else {
            fixture("forecast_kyiv.json")
        }
    }

    private fun WeatherDetailData.noonAqi() = day(0)!!.hours[12].europeanAqi

    @Test
    fun servesFreshCacheThenStaleDataWhenOffline() = runBlocking {
        val http = forecastHttp()
        val repository = repository(http)
        val first = repository.loadDetail(kyiv).getOrThrow()
        assertEquals(2, http.urls.size)

        now += 29 * 60_000
        assertEquals(first, repository.loadDetail(kyiv).getOrThrow())
        assertEquals(2, http.urls.size)

        now += 2 * 60_000
        http.offline = true
        val stale = repository.loadDetail(kyiv).getOrThrow()
        assertEquals(CAPTURED_AT_MS, stale.fetchedAtEpochMs)
        // The air-quality request beside it may be cancelled before it is sent.
        assertEquals(2, http.urls.count { it.host == "api.open-meteo.com" })

        now += 40L * 86_400_000
        assertTrue(repository.loadDetail(kyiv).isFailure)
    }

    @Test
    fun failsWithoutCacheAndKeepsTheCause() = runBlocking {
        val http = forecastHttp().apply { offline = true }
        val result = repository(http).loadDetail(kyiv)
        assertEquals("offline", result.exceptionOrNull()?.message)
    }

    @Test
    fun airQualityFailureLeavesTheRest() = runBlocking {
        val data = repository(forecastHttp(aqiFails = true)).loadDetail(kyiv).getOrThrow()
        assertNotNull(data.day(0)!!.hours[12].tempC)
        assertNull(data.noonAqi())
    }

    @Test
    fun concurrentLoadsShareOneDownload() = runBlocking {
        val http = forecastHttp()
        val repository = repository(http)
        List(5) { async { repository.loadDetail(kyiv).getOrThrow() } }.awaitAll()
        assertEquals(2, http.urls.size)
    }

    /** Invented weather in the API's shape, for whatever range is asked. */
    private fun climateAnswer(url: HttpUrl): String {
        if (url.host == "api.open-meteo.com") return fixture("recent_kyiv.json")
        val start = LocalDate.parse(url.queryParameter("start_date"))
        val end = LocalDate.parse(url.queryParameter("end_date"))
        val days = (end.toEpochDay() - start.toEpochDay() + 1).toInt()
        return if (url.queryParameter("daily") != null) {
            val time = (0 until days).joinToString { "\"${start.plusDays(it.toLong())}\"" }
            fun series(value: String) = (0 until days).joinToString { value }
            """{"daily":{"time":[$time],"temperature_2m_max":[${series("2.0")}],
                "temperature_2m_min":[${series("-4.0")}],"precipitation_sum":[${series("1.5")}]}}"""
        } else {
            val first = start.toEpochDay() * 86_400 - 7200
            val time = (0 until days * 24).joinToString { (first + it * 3600L).toString() }
            val temperature = (0 until days * 24).joinToString { "-1.0" }
            """{"hourly":{"time":[$time],"temperature_2m":[$temperature]}}"""
        }
    }

    private fun List<HttpUrl>.count(host: String, series: String) =
        count { it.host.startsWith(host) && it.queryParameter(series) != null }

    @Test
    fun climateIsBuiltOnceAndReusedOnLaterDays() = runBlocking {
        val http = FakeHttp(::climateAnswer)
        val climate = repository(http).loadClimate(kyiv).getOrThrow()

        assertEquals("2026-12-25", climate.date)
        assertEquals(1970, climate.firstYear)
        assertEquals(2025, climate.lastYear)
        assertEquals(2f, climate.avgHighC, 0.001f)
        assertEquals(-4f, climate.normalLowC, 0.001f)
        assertEquals(45f, climate.average30DaysMm.last(), 0.01f)
        assertEquals(30, climate.last30DaysMm.size)
        assertEquals(24, climate.hourlyP10C.size)
        assertEquals(3, http.urls.count("archive-api", "daily"))
        assertEquals(56, http.urls.count("archive-api", "hourly"))

        // A new day and a new process: only the recent precipitation is asked again.
        http.urls.clear()
        now += 86_400_000
        val next = repository(http).loadClimate(kyiv).getOrThrow()
        assertEquals("2026-12-26", next.date)
        assertEquals(24, next.hourlyP90C.size)
        assertEquals(listOf("api.open-meteo.com"), http.urls.map { it.host })

        // Offline, the history still serves; precipitation of an older day is not passed off as today's.
        http.offline = true
        now += 86_400_000
        val offline = repository(http).loadClimate(kyiv).getOrThrow()
        assertEquals(2f, offline.avgHighC, 0.001f)
        assertEquals(emptyList<Float>(), offline.last30DaysMm)
    }

    @Test
    fun hourlyFailureStillGivesDailyNormals() = runBlocking {
        val http = FakeHttp { url ->
            if (url.host.startsWith("archive") && url.queryParameter("hourly") != null) {
                throw OpenMeteoHttpException(500, "down")
            }
            climateAnswer(url)
        }
        val climate = repository(http).loadClimate(kyiv).getOrThrow()
        assertEquals(emptyList<Float>(), climate.hourlyP10C)
        assertEquals(emptyList<Float>(), climate.hourlyP90C)
    }

    @Test
    fun rateLimitFailsFastKeepsFinishedBlocksAndResumes() = runBlocking {
        var limited = true
        val http = FakeHttp { url ->
            if (limited && url.queryParameter("start_date") == "1990-01-01") {
                delay(20)
                throw OpenMeteoHttpException(429, "Minutely API request limit exceeded")
            }
            climateAnswer(url)
        }
        val repository = repository(http)
        val failure = repository.loadClimate(kyiv).exceptionOrNull()
        assertEquals(429, (failure as OpenMeteoHttpException).code)
        assertEquals(2, store.entries.keys.count { "|history:" in it })

        // Within the minute nothing more is sent to the limited host.
        limited = false
        http.urls.clear()
        now += 30_000
        assertTrue(repository.loadClimate(kyiv).isFailure)
        assertEquals(0, http.urls.size)

        now += 31_000
        repository.loadClimate(kyiv).getOrThrow()
        assertEquals(1, http.urls.count("archive-api", "daily"))
    }

    @Test
    fun backoffGrowsAndFollowsTheNamedLimit() = runBlocking {
        var reason = "Minutely limit"
        val http = FakeHttp { throw OpenMeteoHttpException(429, reason) }
        val backoff = BackoffHttpText(http) { now }
        val url = detailForecastUrl(kyiv)
        suspend fun sentAfter(ms: Long): Boolean {
            now += ms
            val before = http.urls.size
            runCatching { backoff.get(url) }
            return http.urls.size > before
        }
        assertTrue(sentAfter(0))
        assertTrue(sentAfter(60_000))
        assertTrue(!sentAfter(60_000))
        assertTrue(sentAfter(60_000))
        reason = "Hourly limit"
        assertTrue(sentAfter(240_000))
        // Until a minute past the next full hour
        val untilTheHour = 3_600_000 - now % 3_600_000
        assertTrue(!sentAfter(untilTheHour + 60_000))
        assertTrue(sentAfter(1_000))
    }
}
