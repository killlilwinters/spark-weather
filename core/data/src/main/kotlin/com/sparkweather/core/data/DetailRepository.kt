package com.sparkweather.core.data

import android.content.Context
import android.util.Log
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherDetailData
import com.sparkweather.core.model.WeatherDetailSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The detail sheets' data, from Open-Meteo with a cache in the app's database. Keep one instance, so
 * that concurrent requests for a place share one download.
 *
 * Detail data is fresh for 30 minutes; after that, or when offline, the cached copy is returned with
 * its original [WeatherDetailData.fetchedAtEpochMs] if a new download fails and it still covers today.
 *
 * Climate normals come from the ERA5 reanalysis since 1970. The first load of a place costs about 500
 * of Open-Meteo's free weighted calls (600 a minute, 5 000 an hour, 10 000 a day); the history is kept,
 * so later days cost 1 call, plus 56 once a month for the hourly band. History is downloaded only by
 * [loadClimate], so call that only when the Averages card or sheet is shown. After an HTTP 429 the
 * host is left alone for a while and loads fail with [OpenMeteoHttpException].
 *
 * Cancelling a load cancels its requests. Call [loadClimate] from a scope that outlives the sheet, so
 * that closing it does not throw away a download whose quota is already spent.
 *
 * The data is CC BY 4.0 and the free API is for non-commercial use: the app must credit Open-Meteo.
 */
class DetailRepository internal constructor(
    private val store: DetailCacheStore,
    transport: HttpText,
    private val clock: () -> Long
) : WeatherDetailSource {

    constructor(context: Context) :
        this(WeatherCacheDatabase.get(context), OkHttpText(), System::currentTimeMillis)

    private val http: HttpText = BackoffHttpText(transport, clock)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val normalsMemo = ConcurrentHashMap<Pair<String, LocalDate>, DayNormals>()

    override suspend fun loadDetail(location: SavedLocation): Result<WeatherDetailData> {
        val key = "forecast:" + placeKey(location, 2)
        return guarded(key) {
            val cached = store.read(key, KIND_DETAIL)?.let { decodeOrNull<CachedDetail>(it) }
            val now = clock()
            val usable = cached?.data?.rebasedTo(location.id, now)
            if (cached != null && usable != null && isFresh(cached, usable, now)) return@guarded usable
            try {
                fetchDetail(key, location)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("Detail refresh failed", e)
                usable ?: throw e
            }
        }
    }

    override suspend fun loadClimate(location: SavedLocation): Result<ClimateNormals> {
        // About 11 km, the grid of the reanalysis, so GPS jitter does not repeat the big download.
        val key = "climate:" + placeKey(location, 1)
        return guarded(key) {
            val zone = zoneOrUtc(location.timezoneId)
            val now = clock()
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            // The archive lags a few days, so early January cannot yet complete the previous year.
            val lastYear = if (today.dayOfYear <= ARCHIVE_LAG_DAYS) today.year - 2 else today.year - 1

            val normals = normalsMemo[key to today]
                ?: dayNormals(loadHistory(key, location, lastYear), today).also { normalsMemo[key to today] = it }
            val band = loadBand(key, location, today, lastYear)
            val recent = loadRecentPrecip(key, location, today)

            ClimateNormals(
                locationId = location.id,
                date = today.toString(),
                firstYear = normals.firstYear,
                lastYear = normals.lastYear,
                avgHighC = normals.avgHighC,
                avgLowC = normals.avgLowC,
                hourlyP10C = band?.p10.orEmpty(),
                hourlyP90C = band?.p90.orEmpty(),
                normalLowC = normals.normalLowC,
                normalHighC = normals.normalHighC,
                last30DaysMm = recent,
                average30DaysMm = normals.average30DaysMm,
                averageAheadMm = normals.averageAheadMm,
                months = normals.months
            )
        }
    }

    private suspend fun <T> guarded(key: String, block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            locks.getOrPut(key) { Mutex() }.withLock {
                try {
                    Result.success(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    warn("Load failed", e)
                    Result.failure(e)
                }
            }
        }

    private fun isFresh(cached: CachedDetail, usable: WeatherDetailData, now: Long): Boolean {
        val age = now - cached.data.fetchedAtEpochMs
        val maxAge = if (cached.aqiFailed) AQI_RETRY_MS else DETAIL_FRESH_MS
        // After local midnight the cache is a day short at the far end.
        return age in 0 until maxAge && usable.days.size == cached.data.days.size
    }

    private suspend fun fetchDetail(key: String, location: SavedLocation): WeatherDetailData = coroutineScope {
        val aqi = async {
            try {
                json.decodeFromString<HourlyAqiDto>(http.get(hourlyAqiUrl(location))).byEpochSec()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("Air quality unavailable", e)
                null
            }
        }
        val forecast = json.decodeFromString<DetailForecastDto>(http.get(detailForecastUrl(location)))
        val hourlyAqi = aqi.await()
        val data = buildDetailData(location, forecast, hourlyAqi.orEmpty(), clock())
        val entry = CachedDetail(data, aqiFailed = hourlyAqi == null)
        store.write(key, KIND_DETAIL, json.encodeToString(entry).encodeToByteArray(), data.fetchedAtEpochMs)
        data
    }

    /** Cached daily history, downloading only the years that are not there yet. */
    private suspend fun loadHistory(key: String, location: SavedLocation, lastYear: Int): DailyHistory {
        val cached = store.readAll(key, KIND_HISTORY).map(DailyChunk::decode)
        val covered = cached.flatMapTo(HashSet()) { chunk ->
            val from = LocalDate.ofEpochDay(chunk.firstEpochDay).year
            val to = LocalDate.ofEpochDay(chunk.firstEpochDay + chunk.high.size - 1).year
            from..to
        }
        val missing = missingYearRanges(FIRST_YEAR..lastYear, covered)
        // Each block is saved as soon as it arrives, so a retry after a rate limit resumes.
        val results = coroutineScope {
            missing.map { years ->
                async {
                    try {
                        Result.success(fetchHistory(key, location, years))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }.awaitAll()
        }
        return DailyHistory(cached + results.map { it.getOrThrow() })
    }

    private suspend fun fetchHistory(key: String, location: SavedLocation, years: IntRange): DailyChunk {
        val url = archiveUrl(location, LocalDate.of(years.first, 1, 1), LocalDate.of(years.last, 12, 31))
            .addQueryParameter("daily", "temperature_2m_max,temperature_2m_min,precipitation_sum")
            .build()
        val daily = json.decodeFromString<ArchiveDailyDto>(http.get(url)).daily
        val first = daily.time.firstOrNull() ?: throw IOException("Empty history for $years")
        val chunk = DailyChunk(LocalDate.parse(first).toEpochDay(), daily.high, daily.low, daily.precip)
        store.write(key, "$KIND_HISTORY${years.first}", chunk.encode(), clock())
        return chunk
    }

    /** Today's hourly band, or null when it cannot be had; the daily normals stand on their own. */
    private suspend fun loadBand(key: String, location: SavedLocation, today: LocalDate, lastYear: Int): Band? {
        val cached = store.read(key, KIND_BAND)?.let { decodeOrNull<HourlyBandBlock>(it) }
        if (cached != null && cached.lastYear == lastYear) cached.days[today.toString()]?.let { return it }
        return try {
            val zone = zoneOrUtc(location.timezoneId)
            val offset: ZoneOffset = zone.rules.getOffset(today.atTime(12, 0))
            val gate = Semaphore(PARALLEL_REQUESTS)
            val years = coroutineScope {
                (FIRST_YEAR..lastYear).map { year ->
                    async {
                        gate.withPermit {
                            val (start, end) = bandRange(today, year)
                            val url = archiveUrl(location, start, end)
                                .addQueryParameter("hourly", "temperature_2m")
                                .addQueryParameter("timeformat", "unixtime")
                                .build()
                            year to json.decodeFromString<HourlyTempDto>(http.get(url))
                        }
                    }
                }.awaitAll()
            }.toMap()
            val block = hourlyBandBlock(today, lastYear, offset.totalSeconds, years)
            store.write(key, KIND_BAND, json.encodeToString(block).encodeToByteArray(), clock())
            block.days[today.toString()]
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("Hourly history unavailable", e)
            null
        }
    }

    /**
     * Running totals of the last 30 days from the forecast API, which has no archive lag. Today counts
     * only the hours already past. Empty when unavailable.
     */
    private suspend fun loadRecentPrecip(key: String, location: SavedLocation, today: LocalDate): List<Float> {
        val now = clock()
        val cached = store.read(key, KIND_RECENT)?.let { decodeOrNull<RecentPrecip>(it) }
            ?.takeIf { it.today == today.toString() }
        if (cached != null && now - cached.fetchedAtMs in 0 until RECENT_FRESH_MS) return cached.totals
        return try {
            val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                .addQueryParameter("latitude", location.latitude.toString())
                .addQueryParameter("longitude", location.longitude.toString())
                .addQueryParameter("daily", "precipitation_sum")
                .addQueryParameter("hourly", "precipitation")
                .addQueryParameter("past_days", "31")
                .addQueryParameter("forecast_days", "1")
                .addQueryParameter("timeformat", "unixtime")
                .addQueryParameter("timezone", "auto")
                .build()
            val totals = recentTotals(json.decodeFromString<RecentPrecipDto>(http.get(url)), today, now)
            val entry = RecentPrecip(now, today.toString(), totals)
            store.write(key, KIND_RECENT, json.encodeToString(entry).encodeToByteArray(), now)
            totals
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warn("Recent precipitation unavailable", e)
            cached?.totals.orEmpty()
        }
    }

    private fun archiveUrl(location: SavedLocation, start: LocalDate, end: LocalDate): HttpUrl.Builder =
        "https://archive-api.open-meteo.com/v1/archive".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", location.latitude.toString())
            .addQueryParameter("longitude", location.longitude.toString())
            .addQueryParameter("start_date", start.toString())
            .addQueryParameter("end_date", end.toString())
            // One reanalysis for all years; the default mix changes models over time.
            .addQueryParameter("models", "era5_seamless")
            .addQueryParameter("timezone", "auto")

    private inline fun <reified T> decodeOrNull(bytes: ByteArray): T? =
        runCatching { json.decodeFromString<T>(bytes.decodeToString()) }.getOrNull()

    private fun placeKey(location: SavedLocation, decimals: Int): String =
        String.format(Locale.ROOT, "%.${decimals}f,%.${decimals}f", location.latitude, location.longitude)

    private fun warn(message: String, error: Exception) {
        Log.w(TAG, "$message: ${error.message}")
    }

    companion object {
        /** For widgets: whatever is not stored fails to load, and nothing is ever downloaded. */
        fun onlyStored(context: Context) = DetailRepository(
            WeatherCacheDatabase.get(context),
            HttpText { throw IOException("Only what is stored") },
            System::currentTimeMillis
        )

        private const val TAG = "SparkDetail"
        private const val FIRST_YEAR = 1970
        private const val ARCHIVE_LAG_DAYS = 10
        private const val PARALLEL_REQUESTS = 4
        private const val DETAIL_FRESH_MS = 30 * 60_000L
        private const val AQI_RETRY_MS = 5 * 60_000L
        private const val RECENT_FRESH_MS = 60 * 60_000L
        private const val KIND_DETAIL = "detail"
        private const val KIND_HISTORY = "history:"
        private const val KIND_BAND = "band"
        private const val KIND_RECENT = "recent"
    }
}

/** The uncovered years of [wanted], as runs of at most twenty. */
internal fun missingYearRanges(wanted: IntRange, covered: Set<Int>): List<IntRange> {
    val ranges = ArrayList<IntRange>()
    for (year in wanted) {
        if (year in covered) continue
        val last = ranges.lastOrNull()
        if (last != null && last.last == year - 1 && year - last.first < 20) {
            ranges[ranges.lastIndex] = last.first..year
        } else {
            ranges += year..year
        }
    }
    return ranges
}

internal fun recentTotals(dto: RecentPrecipDto, today: LocalDate, nowMs: Long): List<Float> {
    fun dateOf(epochSec: Long) =
        LocalDate.ofEpochDay(Math.floorDiv(epochSec + dto.utcOffsetSeconds, 86_400L))

    val daily = dto.daily.time.indices.associate { dateOf(dto.daily.time[it]) to dto.daily.precip.getOrNull(it) }
    // An hourly value is the total of the preceding hour, so midnight still belongs to yesterday.
    val soFar = dto.hourly.time.indices.filter {
        val time = dto.hourly.time[it]
        time <= nowMs / 1000 && dateOf(time - 1) == today
    }.map { dto.hourly.precip.getOrNull(it) }
    val todayMm = if (soFar.any { it == null }) null else soFar.sumOf { it!!.toDouble() }.toFloat()
    return runningTotals(today) { if (it == today) todayMm else daily[it] }
}

@Serializable
internal data class CachedDetail(val data: WeatherDetailData, val aqiFailed: Boolean = false)

@Serializable
internal data class RecentPrecip(val fetchedAtMs: Long, val today: String, val totals: List<Float>)

@Serializable
internal data class RecentPrecipDto(
    @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int,
    val hourly: Series,
    val daily: Series
) {
    @Serializable
    data class Series(
        val time: List<Long>,
        @SerialName("precipitation") val hourlyPrecip: List<Float?> = emptyList(),
        @SerialName("precipitation_sum") val dailyPrecip: List<Float?> = emptyList()
    ) {
        val precip: List<Float?> get() = hourlyPrecip.ifEmpty { dailyPrecip }
    }
}

@Serializable
internal data class ArchiveDailyDto(val daily: Daily) {
    @Serializable
    data class Daily(
        val time: List<String>,
        @SerialName("temperature_2m_max") val high: List<Float?>,
        @SerialName("temperature_2m_min") val low: List<Float?>,
        @SerialName("precipitation_sum") val precip: List<Float?>
    )
}
