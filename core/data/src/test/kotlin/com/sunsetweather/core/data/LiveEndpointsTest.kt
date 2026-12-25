package com.sunsetweather.core.data

import com.sunsetweather.core.model.DefaultLocations
import com.sunsetweather.core.model.SavedLocation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Runs the real repository against Open-Meteo and prints what it gets; skipped unless
 * LIVE_OPEN_METEO names a directory, where archive answers are kept so reruns spare the quota.
 * A first run costs about 500 weighted calls a place (limit: 600 a minute, shared per IP).
 * LIVE_OPEN_METEO_PLACES picks places by name.
 */
class LiveEndpointsTest {
    private class Recording(private val directory: File) : HttpText {
        private val network = OkHttpText()
        var requests = 0
        var characters = 0L
        var reused = 0

        override suspend fun get(url: HttpUrl): String {
            val archive = url.host.startsWith("archive")
            val file = File(
                directory,
                listOf(
                    url.queryParameter("latitude"), url.queryParameter("start_date"), url.queryParameter("end_date"),
                    if (url.queryParameter("daily") != null) "daily" else "hourly"
                ).joinToString("_") + ".json"
            )
            if (archive && file.exists()) return file.readText().also { reused++ }
            val body = network.get(url)
            synchronized(this) {
                requests++
                characters += body.length
            }
            if (archive) file.writeText(body)
            return body
        }
    }

    @Test
    fun loadEveryPlace() {
        val directory = System.getenv("LIVE_OPEN_METEO")?.let(::File)
        assumeTrue(directory != null)
        directory!!.mkdirs()
        val wanted = System.getenv("LIVE_OPEN_METEO_PLACES")?.split(",")
        val places = with(DefaultLocations) { listOf(losAngeles, kyiv, tokyo, reykjavik) }
            .filter { wanted == null || it.name in wanted }
        runBlocking {
            places.forEachIndexed { i, place ->
                if (i > 0) delay(61_000)
                report(place, Recording(directory))
            }
        }
    }

    private suspend fun report(place: SavedLocation, http: Recording) {
        val repository = DetailRepository(MemoryStore(), http, System::currentTimeMillis)
        println("=== ${place.name}")
        var started = System.currentTimeMillis()
        val detail = repository.loadDetail(place).getOrThrow()
        println("detail ${System.currentTimeMillis() - started} ms, ${http.requests} requests, ${http.characters} chars")
        for (day in detail.days) {
            val h = day.hours
            fun range(values: List<Float>) = if (values.isEmpty()) "--" else "${values.min()}..${values.max()}"
            println(
                "${day.dayOffset} ${day.date} n=${h.size} lo=${day.lowC} hi=${day.highC} mm=${day.precipMm} " +
                    "p%=${day.precipChancePct} wind=${range(h.mapNotNull { it.windMs })} " +
                    "hPa=${range(h.mapNotNull { it.pressureHpa })} vis=${range(h.mapNotNull { it.visibilityKm })} " +
                    "uv=${h.mapNotNull { it.uvIndex }.maxOrNull()} rh=${h.mapNotNull { it.humidityPct }.average().toInt()} " +
                    "aqi=${h.count { it.europeanAqi != null }}/${h.mapNotNull { it.europeanAqi }.maxOrNull()}"
            )
        }

        val before = http.requests to http.characters
        started = System.currentTimeMillis()
        val c = repository.loadClimate(place).getOrThrow()
        println(
            "climate ${System.currentTimeMillis() - started} ms, ${http.requests - before.first} requests, " +
                "${http.characters - before.second} chars, ${http.reused} from disk"
        )
        println(
            "${c.date} ${c.firstYear}-${c.lastYear} avg ${c.avgLowC}/${c.avgHighC} normal ${c.normalLowC}..${c.normalHighC} " +
                "30d=${c.last30DaysMm.lastOrNull()} avg30=${c.average30DaysMm.last()}"
        )
        println("p10=${c.hourlyP10C}\np90=${c.hourlyP90C}")
        c.months.forEach { println("month ${it.month} ${it.avgLowC}/${it.avgHighC} ${it.avgPrecipMm} mm") }

        val zone = ZoneId.of(place.timezoneId)
        fun clock(epochSec: Long?) = epochSec?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalTime().toString() } ?: "--"
        started = System.currentTimeMillis()
        val sun = SunDetailsCalculator().load(place)
        println(
            "sun ${System.currentTimeMillis() - started} ms ${sun.date} ${sun.state} ${clock(sun.firstLightEpochSec)} " +
                "${clock(sun.sunriseEpochSec)} ${clock(sun.sunsetEpochSec)} ${clock(sun.lastLightEpochSec)} " +
                "daylight=${sun.daylightSec / 60}min longest=${sun.longestDaylightSec / 60}min ${sun.longestDaylightDate}"
        )
        sun.months.forEach { println("sun month ${it.month} ${it.avgSunriseMinute} ${it.avgSunsetMinute}") }
    }
}
