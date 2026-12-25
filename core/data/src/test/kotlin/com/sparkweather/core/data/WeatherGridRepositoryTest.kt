package com.sparkweather.core.data

import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.SavedLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class WeatherGridRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var nowMs = 500_000L * 3_600_000L + 600_000L
    private val kyiv = SavedLocation(id = "kyiv", name = "Kyiv", latitude = 50.45, longitude = 30.52)
    private val window = GridWindow(level = 5, firstColumn = 260, firstRow = 140, columns = 6, rows = 5)

    private class FakeHttp(var answer: (HttpUrl) -> String) : HttpText {
        val urls = ArrayList<HttpUrl>()
        val pointsAsked: List<Int> get() = urls.map { it.queryParameter("latitude")!!.split(',').size }
        override suspend fun get(url: HttpUrl): String {
            urls.add(url)
            return answer(url)
        }
    }

    /** Temperature equals the point's place in the request; point [emptyPoint] has no values. */
    private fun forecast(url: HttpUrl, emptyPoint: Int = -1, codes: List<Int>? = null): String {
        val count = url.queryParameter("latitude")!!.split(',').size
        val start = nowMs / 3_600_000L - 4
        fun hours(v: String) = List(20) { v }.joinToString(",", "[", "]")
        val times = List(20) { (start + it) * 3600 }.joinToString(",", "[", "]")
        val weather = codes?.let { ",\"weather_code\":" + List(20) { h -> it[h % it.size] }.joinToString(",", "[", "]") }.orEmpty()
        val all = List(count) { i ->
            val t = if (i == emptyPoint) "null" else "$i"
            """{"latitude":1,"hourly":{"time":$times,"temperature_2m":${hours(t)},"precipitation":${hours("1.0")},""" +
                """"snowfall":${hours("0.35")},"wind_speed_10m":${hours("5.0")},"wind_direction_10m":${hours("90")}$weather}}"""
        }
        return if (count == 1) all[0] else all.joinToString(",", "[", "]")
    }

    private fun repository(http: HttpText) = WeatherGridRepository(folder.root, http) { nowMs }

    @Test
    fun oneRequestServesAllLayersHoursAndPlaces() = runBlocking {
        val http = FakeHttp { forecast(it) }
        val repository = repository(http)
        assertFalse(repository.cached(GridSource.WEATHER, window).covers)
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, window, listOf(kyiv)))
        assertEquals(listOf(31), http.pointsAsked)

        val grid = repository.cached(GridSource.WEATHER, window)
        val noon = nowMs / 1000.0
        val x = (window.firstColumn + 2.5) * grid.spacing
        val y = (window.firstRow + 2.5) * grid.spacing
        assertEquals(-5f, grid.sample(GridVariable.WIND_U, x, y, noon), 1e-3f)
        assertEquals(0.5f, grid.sample(GridVariable.SNOW_FRACTION, x, y, noon), 1e-3f)
        assertFalse(grid.hasGaps(GridVariable.TEMPERATURE_C, 17))
        assertTrue(repository.cachedPlaces(GridSource.WEATHER, listOf(kyiv)).containsKey("kyiv"))
    }

    @Test
    fun knownPointsAreNeverAskedForAgain() = runBlocking {
        val http = FakeHttp { forecast(it) }
        val repository = repository(http)
        repository.refresh(GridSource.WEATHER, window, listOf(kyiv))
        repository.refresh(GridSource.WEATHER, window, listOf(kyiv))
        // Two columns further east
        repository.refresh(GridSource.WEATHER, window.copy(firstColumn = 262), listOf(kyiv))
        assertEquals(listOf(31, 10), http.pointsAsked)

        // A new process reads the same points from disk
        val restarted = repository(http)
        restarted.refresh(GridSource.WEATHER, window, listOf(kyiv))
        assertEquals(2, http.urls.size)
        assertTrue(restarted.cached(GridSource.WEATHER, window).covers)
    }

    @Test
    fun forecastIsRenewedOnceItNoLongerReachesFarEnough() = runBlocking {
        val http = FakeHttp { forecast(it) }
        val repository = repository(http)
        repository.refresh(GridSource.WEATHER, window, emptyList())
        nowMs += 2 * 3_600_000L
        repository.refresh(GridSource.WEATHER, window, emptyList())
        assertEquals(1, http.urls.size)
        assertFalse(repository.cached(GridSource.WEATHER, window).hasGaps(GridVariable.WIND_U, 17))
        nowMs += 3_600_000L
        repository.refresh(GridSource.WEATHER, window, emptyList())
        assertEquals(2, http.urls.size)
    }

    @Test
    fun rateLimitStopsFurtherRequests() = runBlocking {
        val http = FakeHttp { throw OpenMeteoHttpException(429, "Hourly API request limit exceeded.") }
        val repository = repository(http)
        val expected = GridStatus.RateLimited(500_001L * 3_600_000L + 61_000L)
        assertEquals(expected, repository.refresh(GridSource.WEATHER, window, emptyList()))
        assertEquals(expected, repository.refresh(GridSource.WEATHER, window, emptyList()))
        assertEquals(1, http.urls.size)
        nowMs = expected.retryAtMs + 1
        http.answer = { forecast(it) }
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, window, emptyList()))
    }

    @Test
    fun theDailyLimitLastsUntilMidnightInUtcUnlessTheServerSaysOtherwise() = runBlocking {
        val daily = "Daily API request limit exceeded. Please try again tomorrow."
        val midnight = (nowMs / 86_400_000L + 1) * 86_400_000L
        val unsaid = repository(FakeHttp { throw OpenMeteoHttpException(429, daily) })
        assertEquals(GridStatus.RateLimited(midnight + 61_000L), unsaid.refresh(GridSource.WEATHER, window, emptyList()))
        val said = repository(FakeHttp { throw OpenMeteoHttpException(429, daily, retryAfterMs = 7_200_000L) })
        assertEquals(GridStatus.RateLimited(nowMs + 7_200_000L), said.refresh(GridSource.WEATHER, window, emptyList()))
    }

    @Test
    fun ownBudgetHoldsBackBeforeTheServerDoes() = runBlocking {
        val http = FakeHttp { forecast(it) }
        val repository = repository(http)
        val large = GridWindow(6, 400, 280, 20, 19)
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, large, emptyList()))
        val limited = repository.refresh(GridSource.WEATHER, large.copy(level = 7), emptyList())
        assertTrue(limited is GridStatus.RateLimited)
        assertEquals(1, http.urls.size)
        nowMs += 61_000L
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, large.copy(level = 7), emptyList()))
    }

    @Test
    fun attemptsThatNeverLeftThePhoneCostNoBudget() = runBlocking {
        val http = FakeHttp { throw UnknownHostException("offline") }
        val repository = repository(http)
        val large = GridWindow(6, 400, 280, 20, 19)
        repeat(4) { assertEquals(GridStatus.Offline, repository.refresh(GridSource.WEATHER, large, emptyList())) }
        http.answer = { forecast(it) }
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, large, emptyList()))

        // A timeout may have been counted by the server, so it stays counted here
        http.answer = { throw SocketTimeoutException("timeout") }
        nowMs += 61_000L
        val other = large.copy(level = 7)
        assertEquals(GridStatus.Offline, repository.refresh(GridSource.WEATHER, other, emptyList()))
        assertTrue(repository.refresh(GridSource.WEATHER, other, emptyList()) is GridStatus.RateLimited)
    }

    @Test
    fun offlineKeepsWhatWasSaved() = runBlocking {
        val http = FakeHttp { forecast(it) }
        repository(http).refresh(GridSource.WEATHER, window, emptyList())
        nowMs += 5 * 3_600_000L
        http.answer = { throw IOException("no route") }
        val repository = repository(http)
        assertEquals(GridStatus.Offline, repository.refresh(GridSource.WEATHER, window, emptyList()))
        val grid = repository.cached(GridSource.WEATHER, window)
        assertTrue(grid.covers)
        assertFalse(grid.hasGaps(GridVariable.TEMPERATURE_C, 14))
        // Hours the old forecast never had stay empty
        assertTrue(grid.hasGaps(GridVariable.TEMPERATURE_C, 17))
    }

    @Test
    fun missingValuesStayMissing() = runBlocking {
        val repository = repository(FakeHttp { forecast(it, emptyPoint = 0) })
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.WEATHER, window, emptyList()))
        val grid = repository.cached(GridSource.WEATHER, window)
        assertTrue(grid.hasGaps(GridVariable.TEMPERATURE_C, 0))
        assertEquals(1, grid.slice(GridVariable.TEMPERATURE_C, 0)!!.count { it.isNaN() })
        assertFalse(grid.hasGaps(GridVariable.WIND_U, 0))
    }

    @Test
    fun cancelledOrParallelReadsNeverHideSavedPoints() = runBlocking {
        repository(FakeHttp { forecast(it) }).refresh(GridSource.WEATHER, window, emptyList())
        repeat(30) { round ->
            val repository = repository(FakeHttp { throw IOException("must not be needed") })
            // The map cancels a read whenever the camera moves on
            val abandoned = List(4) { launch(Dispatchers.Default) { repository.cached(GridSource.WEATHER, window) } }
            abandoned.take(round % 5).forEach { it.cancel() }
            val grid = repository.cached(GridSource.WEATHER, window)
            assertFalse("round $round", grid.hasGaps(GridVariable.TEMPERATURE_C, 0))
            abandoned.forEach { it.cancelAndJoin() }
        }
    }

    /** Two places inside a native model and one that only the global model answers for. */
    @Test
    fun thunderIsWhatTheWeatherCodeSays() = runBlocking {
        val http = FakeHttp { forecast(it, codes = listOf(61, 95, 3, 96, 99, 97)) }
        val repository = repository(http)
        repository.refresh(GridSource.WEATHER, window, emptyList())
        assertTrue(http.urls.single().queryParameter("hourly")!!.split(',').contains("weather_code"))
        val thunder = (0 until 6).map { repository.cached(GridSource.WEATHER, window).slice(GridVariable.THUNDER, it)!!.first() }
        assertEquals(listOf(0f, 1f, 0f, 1f, 1f, 1f), thunder)
    }

    @Test
    fun withoutWeatherCodesThunderIsUnknownNotAbsent() = runBlocking {
        val repository = repository(FakeHttp { forecast(it) })
        repository.refresh(GridSource.WEATHER, window, emptyList())
        val grid = repository.cached(GridSource.WEATHER, window)
        assertTrue(grid.slice(GridVariable.THUNDER, 0)!!.all { it.isNaN() })
        assertFalse(grid.hasGaps(GridVariable.PRECIPITATION_MM, 0))
    }

    @Test
    fun cachesFromBeforeThunderStillLoad() = runBlocking {
        val http = FakeHttp { forecast(it, codes = listOf(95)) }
        repository(http).refresh(GridSource.WEATHER, window, emptyList())
        // Rewritten the way the version before wrote them: one variable fewer for every point
        val steps = GridSource.WEATHER.gridSteps + 2
        val old = GridSource.WEATHER.variables.size - 1
        folder.root.listFiles()!!.forEach { file ->
            val input = DataInputStream(file.inputStream().buffered())
            assertEquals(GridSource.FILE_VERSION, input.readInt())
            val count = input.readInt()
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { output ->
                output.writeInt(GridSource.FILE_VERSION - 1)
                output.writeInt(count)
                repeat(count) {
                    repeat(3) { output.writeLong(input.readLong()) }
                    repeat(old * steps) { output.writeFloat(input.readFloat()) }
                    repeat(steps) { input.readFloat() }
                }
            }
            input.close()
            file.writeBytes(bytes.toByteArray())
        }

        val restarted = repository(http)
        assertEquals(GridStatus.Complete, restarted.refresh(GridSource.WEATHER, window, emptyList()))
        assertEquals("nothing is downloaded again", 1, http.urls.size)
        val grid = restarted.cached(GridSource.WEATHER, window)
        assertFalse(grid.hasGaps(GridVariable.WIND_V, 17))
        assertEquals(1f, grid.slice(GridVariable.PRECIPITATION_MM, 3)!!.first(), 0f)
        assertTrue(grid.slice(GridVariable.THUNDER, 3)!!.all { it.isNaN() })
    }

    private fun quarters(): String {
        val start = nowMs / 900_000L - 2
        fun row(v: String) = List(13) { v }.joinToString(",", "[", "]")
        val times = List(13) { (start + it) * 900 }.joinToString(",", "[", "]")
        val german = """{"minutely_15":{"time":$times,"precipitation_dwd_icon_d2_native_15min":${row("0.5")},""" +
            """"snowfall_dwd_icon_d2_native_15min":${row("0.35")},"precipitation_gfs_global":${row("9.0")}}}"""
        val french = """{"minutely_15":{"time":$times,"precipitation_dwd_icon_d2_native_15min":${row("null")},""" +
            """"precipitation_meteofrance_arome_france_hd_15min":${row("1.0")},"precipitation_gfs_global":${row("9.0")}}}"""
        val ukrainian = """{"minutely_15":{"time":$times,"precipitation":${row("9.0")},"snowfall":${row("0.0")}}}"""
        return "[$german,$french,$ukrainian]"
    }

    @Test
    fun quarterHoursComeOnlyFromModelsThatComputeThem() = runBlocking {
        val http = FakeHttp { quarters() }
        val repository = repository(http)
        val places = listOf("de" to 8.7, "fr" to 2.3, "ua" to 35.9)
            .map { (id, east) -> SavedLocation(id = id, name = id, latitude = 49.0, longitude = east) }
        assertEquals(GridStatus.Complete, repository.refresh(GridSource.PRECIPITATION_15MIN, null, places))
        val series = repository.cachedPlaces(GridSource.PRECIPITATION_15MIN, places)
        val now = nowMs / 1000.0
        // As a rate: 0.5 mm in a quarter of an hour is 2 mm per hour
        assertEquals(2f, series.getValue("de").value(GridVariable.PRECIPITATION_MM, now), 1e-4f)
        assertEquals(1f, series.getValue("de").value(GridVariable.SNOW_FRACTION, now), 1e-4f)
        assertEquals(4f, series.getValue("fr").value(GridVariable.PRECIPITATION_MM, now), 1e-4f)
        // Interpolated from hourly values, so it does not count
        assertFalse(series.getValue("ua").hasValues)

        // The answer that there is nothing is kept too
        repository.refresh(GridSource.PRECIPITATION_15MIN, null, places)
        assertEquals(1, http.urls.size)
        val url = http.urls[0]
        assertEquals("2", url.queryParameter("past_minutely_15"))
        assertEquals("11", url.queryParameter("forecast_minutely_15"))
    }
}
