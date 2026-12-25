package com.sparkweather.core.data

import android.content.Context
import android.util.Log
import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.HOUR_SEC
import com.sparkweather.core.model.PointSeries
import com.sparkweather.core.model.QUARTER_SEC
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherGrid
import com.sparkweather.core.model.WebMercator
import com.sparkweather.core.model.snowFraction
import com.sparkweather.core.model.thunderOf
import com.sparkweather.core.model.windU
import com.sparkweather.core.model.windV
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * What the map can ask Open-Meteo for. Every lattice point counts as one API call whatever it
 * carries, so one request brings all variables, all steps and all saved cities.
 *
 * Times are in steps of [stepSec]: [pastSteps] before the current one, [gridSteps] in all are what
 * the map shows, and [spareSteps] more keep a point usable that much longer.
 */
enum class GridSource(
    internal val url: String,
    internal val query: String,
    val variables: List<GridVariable>,
    val stepSec: Int,
    internal val pastSteps: Int,
    val gridSteps: Int,
    internal val spareSteps: Int
) {
    /**
     * Four hours back to twelve ahead, and what interpolation needs past either end. The weather
     * code is there for its thunderstorms. Six variables are free: a point costs more than one call
     * only beyond ten.
     */
    WEATHER(
        "https://api.open-meteo.com/v1/forecast",
        "hourly=temperature_2m,precipitation,snowfall,wind_speed_10m,wind_direction_10m,weather_code",
        listOf(
            GridVariable.TEMPERATURE_C, GridVariable.PRECIPITATION_MM, GridVariable.SNOW_FRACTION,
            GridVariable.WIND_U, GridVariable.WIND_V, GridVariable.THUNDER
        ),
        stepSec = HOUR_SEC, pastSteps = 4, gridSteps = 18, spareSteps = 2
    ),
    /** Another host, so air quality costs nothing until someone opens that layer. */
    AIR_QUALITY(
        "https://air-quality-api.open-meteo.com/v1/air-quality",
        "hourly=european_aqi",
        listOf(GridVariable.EUROPEAN_AQI),
        stepSec = HOUR_SEC, pastSteps = 4, gridSteps = 18, spareSteps = 2
    ),
    /**
     * Precipitation from models that really compute it every 15 minutes. Open-Meteo answers for the
     * whole world, but elsewhere it only divides hourly values, so the models are named one by one:
     * a point outside all of them has no value. The global model is there because a request in which
     * some point has no model at all is refused as a whole; it is not read. Variables count once
     * per model here, so a third one would make every point cost 1.2 calls: thunder is read from
     * the hourly forecast instead.
     */
    PRECIPITATION_15MIN(
        "https://api.open-meteo.com/v1/forecast",
        "minutely_15=precipitation,snowfall&models=" + NATIVE_15MIN_MODELS.joinToString(",") + ",gfs_global",
        listOf(GridVariable.PRECIPITATION_MM, GridVariable.SNOW_FRACTION),
        stepSec = QUARTER_SEC, pastSteps = 2, gridSteps = 9, spareSteps = 4
    );

    internal val steps: Int get() = gridSteps + spareSteps
    internal val stepMs: Long get() = stepSec * 1000L

    /** What a cache file of [version] holds for every point, or null if it cannot be read. */
    internal fun storedVariables(version: Int): List<GridVariable>? = when (version) {
        FILE_VERSION -> variables
        // Written before the map knew thunder: still good, and nothing flashes over it
        FILE_VERSION - 1 -> variables - GridVariable.THUNDER
        else -> null
    }

    internal companion object {
        const val FILE_VERSION = 3
    }
}

/** Central Europe, France with its neighbours, and the contiguous United States. */
internal val NATIVE_15MIN_MODELS = listOf(
    "dwd_icon_d2_native_15min", "meteofrance_arome_france_hd_15min", "ncep_hrrr_conus_15min"
)

data class GridWindow(
    val level: Int,
    val firstColumn: Int,
    val firstRow: Int,
    val columns: Int,
    val rows: Int
)

sealed interface GridStatus {
    data object Complete : GridStatus
    data object Offline : GridStatus
    data class RateLimited(val retryAtMs: Long) : GridStatus
    data class Failed(val httpCode: Int) : GridStatus
}

/**
 * Forecasts on the map lattice. Every lattice point is cached on its own, in memory and in
 * small files of 8 x 8 points, so panning only asks for points never seen before and switching
 * layers asks for nothing. One request carries all hours, all layers and all saved cities.
 */
class WeatherGridRepository internal constructor(
    private val directory: File,
    private val http: HttpText,
    private val now: () -> Long
) {
    constructor(context: Context) : this(
        directory = File(context.applicationContext.cacheDir, "map_grid"),
        http = OkHttpText(),
        now = System::currentTimeMillis
    )

    private val points = GridSource.entries.associateWith { ConcurrentHashMap<Long, PointSeries>() }
    private val loadedFiles = ConcurrentHashMap.newKeySet<String>()
    private val fetchLock = Mutex()
    private val fileLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val recentPoints = ArrayDeque<Pair<Long, Int>>()
    @Volatile private var blockedUntilMs = 0L

    /** Requests and lattice points sent since the process started, for diagnostics. */
    @Volatile var requestCount = 0
        private set
    @Volatile var pointCount = 0
        private set

    /** What is known about [window] without the network. Unknown points are NaN. */
    suspend fun cached(source: GridSource, window: GridWindow): WeatherGrid = withContext(Dispatchers.IO) {
        window.files(source).forEach { loadFile(source, it) }
        assemble(source, window)
    }

    suspend fun cachedPlaces(source: GridSource, places: List<SavedLocation>): Map<String, PointSeries> =
        withContext(Dispatchers.IO) {
            loadFile(source, placesFile(source))
            val store = points.getValue(source)
            places.mapNotNull { place -> store[placeKey(place)]?.let { place.id to it } }.toMap()
        }

    /** Downloads whatever [window] and [places] still miss. Not cancelled half-way: it is paid for. */
    suspend fun refresh(
        source: GridSource,
        window: GridWindow?,
        places: List<SavedLocation>
    ): GridStatus = withContext(NonCancellable + Dispatchers.IO) {
        fetchLock.withLock {
            window?.files(source)?.forEach { loadFile(source, it) }
            loadFile(source, placesFile(source))
            val missing = missingPoints(source, window, places)
            var status: GridStatus = GridStatus.Complete
            for (batch in missing.chunked(MAX_POINTS_PER_REQUEST)) {
                status = download(source, batch)
                if (status != GridStatus.Complete) break
            }
            status
        }
    }

    fun trimMemory() {
        points.forEach { (source, store) ->
            if (store.size > MAX_POINTS_IN_MEMORY) {
                store.clear()
                loadedFiles.removeAll { it.startsWith(source.name) }
            }
        }
    }

    private class Wanted(val key: Long, val latitude: Double, val longitude: Double, val file: String)

    private fun missingPoints(
        source: GridSource,
        window: GridWindow?,
        places: List<SavedLocation>
    ): List<Wanted> {
        val oldestUsable = now() / source.stepMs - source.spareSteps - source.pastSteps
        val store = points.getValue(source)
        val out = LinkedHashMap<Long, Wanted>()
        fun want(point: Wanted) {
            if ((store[point.key]?.startStep ?: 0L) < oldestUsable) out[point.key] = point
        }
        places.forEach { want(Wanted(placeKey(it), it.latitude, it.longitude, placesFile(source))) }
        if (window != null) {
            val perWorld = WeatherGrid.pointsPerWorld(window.level)
            val midColumn = window.firstColumn + window.columns / 2
            val midRow = window.firstRow + window.rows / 2
            // Centre first, so a request that is cut short still fills the middle of the screen
            val cells = ArrayList<Pair<Int, Int>>(window.columns * window.rows)
            window.forEachPoint { column, row -> cells.add(column to row) }
            cells.sortBy { (c, r) -> maxOf(abs(c - midColumn), abs(r - midRow)) }
            for ((column, row) in cells) {
                val wrapped = Math.floorMod(column, perWorld)
                want(
                    Wanted(
                        key = pointKey(window.level, wrapped, row),
                        latitude = WebMercator.latitude(row.toDouble() / perWorld),
                        longitude = WebMercator.longitude(wrapped.toDouble() / perWorld),
                        file = gridFile(source, window.level, wrapped, row)
                    )
                )
            }
        }
        return out.values.toList()
    }

    private suspend fun download(source: GridSource, wanted: List<Wanted>): GridStatus {
        val nowMs = now()
        if (nowMs < blockedUntilMs) return GridStatus.RateLimited(blockedUntilMs)
        reserve(nowMs, wanted.size)?.let { return GridStatus.RateLimited(it) }

        val url = buildString {
            append(source.url)
            append("?latitude=")
            wanted.joinTo(this, ",") { String.format(Locale.US, "%.3f", it.latitude) }
            append("&longitude=")
            wanted.joinTo(this, ",") { String.format(Locale.US, "%.3f", it.longitude) }
            append("&").append(source.query)
            append("&wind_speed_unit=ms&timeformat=unixtime&timezone=GMT")
            val unit = if (source.stepSec == QUARTER_SEC) "minutely_15" else "hours"
            append("&past_$unit=").append(source.pastSteps)
            append("&forecast_$unit=").append(source.steps - source.pastSteps)
        }
        requestCount++
        pointCount += wanted.size
        return try {
            val body = http.get(url.toHttpUrl())
            store(source, wanted, parse(source, body, nowMs))
            Log.i(TAG, "$source: ${wanted.size} points, ${body.length / 1024} KB in ${now() - nowMs} ms")
            GridStatus.Complete
        } catch (e: OpenMeteoHttpException) {
            Log.w(TAG, "Grid request refused: ${e.message}")
            if (e.code == 429) {
                blockedUntilMs = retryTime(e.message.orEmpty(), nowMs)
                GridStatus.RateLimited(blockedUntilMs)
            } else {
                GridStatus.Failed(e.code)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Grid request failed: ${e.message}")
            // Never sent, so never counted by the server either. A timeout might have been.
            if (e is UnknownHostException || e is ConnectException || e is NoRouteToHostException) {
                release(nowMs, wanted.size)
            }
            GridStatus.Offline
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Unreadable grid response: ${e.message}")
            GridStatus.Failed(0)
        }
    }

    private fun parse(source: GridSource, body: String, nowMs: Long): List<PointSeries> =
        if (source.stepSec == QUARTER_SEC) {
            json.decodeList(QuarterPointDto.serializer(), body).map { quarterSeries(source, it.quarters, nowMs) }
        } else {
            json.decodeList(GridPointDto.serializer(), body).map { it.hourly.toSeries(source, nowMs) }
        }

    /** One place comes as an object, several as an array. */
    private fun <T> Json.decodeList(item: KSerializer<T>, body: String): List<T> =
        if (body.trimStart().startsWith("[")) {
            decodeFromString(ListSerializer(item), body)
        } else {
            listOf(decodeFromString(item, body))
        }

    private suspend fun store(source: GridSource, wanted: List<Wanted>, received: List<PointSeries>) {
        require(received.size == wanted.size) { "Asked for ${wanted.size} points, got ${received.size}" }
        val store = points.getValue(source)
        wanted.forEachIndexed { index, point ->
            store[point.key] = received[index]
        }
        wanted.groupBy { it.file }.keys.forEach { saveFile(source, it) }
    }

    /** Own ceiling just below the public one, so the app normally never provokes a 429. */
    private fun reserve(nowMs: Long, count: Int): Long? = synchronized(recentPoints) {
        while (recentPoints.isNotEmpty() && nowMs - recentPoints.first().first > 60_000L) recentPoints.removeFirst()
        if (recentPoints.isNotEmpty() && recentPoints.sumOf { it.second } + count > POINTS_PER_MINUTE) {
            return@synchronized recentPoints.first().first + 60_500L
        }
        recentPoints.addLast(nowMs to count)
        null
    }

    private fun release(reservedAtMs: Long, count: Int) = synchronized(recentPoints) {
        recentPoints.remove(reservedAtMs to count)
    }

    private fun retryTime(body: String, nowMs: Long): Long = when {
        body.contains("daily", ignoreCase = true) -> nowMs + 3 * HOUR_MS
        body.contains("hourly", ignoreCase = true) -> (nowMs / HOUR_MS + 1) * HOUR_MS
        else -> nowMs + 61_000L
    }

    private fun assemble(source: GridSource, window: GridWindow): WeatherGrid {
        val store = points.getValue(source)
        val perWorld = WeatherGrid.pointsPerWorld(window.level)
        val start = now() / source.stepMs - source.pastSteps
        val size = window.columns * window.rows
        val data = source.variables.map { FloatArray(size * source.gridSteps) { Float.NaN } }
        var oldest = Long.MAX_VALUE
        window.forEachPoint { column, row ->
            val series = store[pointKey(window.level, Math.floorMod(column, perWorld), row)] ?: return@forEachPoint
            if (series.startStep + series.steps <= start) return@forEachPoint
            oldest = minOf(oldest, series.fetchedAtMs)
            val cell = (row - window.firstRow) * window.columns + column - window.firstColumn
            data.forEachIndexed { variable, values ->
                for (k in 0 until source.gridSteps) values[k * size + cell] = series.atStep(variable, start + k)
            }
        }
        return WeatherGrid(
            level = window.level,
            firstColumn = window.firstColumn,
            firstRow = window.firstRow,
            columns = window.columns,
            rows = window.rows,
            startStep = start,
            steps = source.gridSteps,
            fetchedAtMs = if (oldest == Long.MAX_VALUE) 0L else oldest,
            data = source.variables.zip(data).toMap(),
            stepSec = source.stepSec
        )
    }

    private suspend fun loadFile(source: GridSource, name: String) {
        if (name in loadedFiles) return
        fileLock.withLock {
            if (name in loadedFiles) return
            val file = File(directory, name)
            if (file.exists()) runCatching {
                DataInputStream(file.inputStream().buffered()).use { input ->
                    val stored = source.storedVariables(input.readInt()) ?: return@use
                    val rows = stored.map { source.variables.indexOf(it) }
                    val steps = source.steps
                    val store = points.getValue(source)
                    repeat(input.readInt()) {
                        val key = input.readLong()
                        val startStep = input.readLong()
                        val fetchedAt = input.readLong()
                        val values = FloatArray(source.variables.size * steps) { Float.NaN }
                        for (row in rows) for (k in 0 until steps) values[row * steps + k] = input.readFloat()
                        store.putIfAbsent(
                            key,
                            PointSeries(startStep, source.steps, fetchedAt, source.variables, values, source.stepSec)
                        )
                    }
                }
            }.onFailure {
                Log.w(TAG, "Dropping unreadable grid cache $name")
                file.delete()
            }
            // Only now: a caller that finds the name here must also find its points
            loadedFiles.add(name)
        }
    }

    private suspend fun saveFile(source: GridSource, name: String) = fileLock.withLock {
        val entries = points.getValue(source).filterKeys { fileOf(source, it) == name }
        runCatching {
            directory.mkdirs()
            val temporary = File(directory, "$name.tmp")
            DataOutputStream(temporary.outputStream().buffered()).use { output ->
                output.writeInt(GridSource.FILE_VERSION)
                output.writeInt(entries.size)
                entries.forEach { (key, series) ->
                    output.writeLong(key)
                    output.writeLong(series.startStep)
                    output.writeLong(series.fetchedAtMs)
                    series.values.forEach(output::writeFloat)
                }
            }
            check(temporary.renameTo(File(directory, name)))
        }.onFailure { Log.w(TAG, "Could not cache grid: ${it.message}") }
        Unit
    }

    /** Files nobody can use any more; call once in a while from a background thread. */
    suspend fun pruneDisk() = withContext(Dispatchers.IO) {
        val limit = now() - PRUNE_AFTER_MS
        directory.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
        Unit
    }

    private inline fun GridWindow.forEachPoint(action: (column: Int, row: Int) -> Unit) {
        val lastRow = WeatherGrid.pointsPerWorld(level)
        for (row in maxOf(firstRow, 0)..minOf(firstRow + rows - 1, lastRow)) {
            for (column in firstColumn until firstColumn + columns) action(column, row)
        }
    }

    private fun GridWindow.files(source: GridSource): Set<String> {
        val perWorld = WeatherGrid.pointsPerWorld(level)
        val names = LinkedHashSet<String>()
        forEachPoint { column, row -> names.add(gridFile(source, level, Math.floorMod(column, perWorld), row)) }
        return names
    }

    private fun fileOf(source: GridSource, key: Long): String =
        if (key < 0L) {
            placesFile(source)
        } else {
            gridFile(source, (key shr 40).toInt(), ((key shr 20) and 0xFFFFF).toInt(), (key and 0xFFFFF).toInt())
        }

    private fun gridFile(source: GridSource, level: Int, column: Int, row: Int) =
        "${source.name}_${level}_${column / FILE_POINTS}_${row / FILE_POINTS}"

    private fun placesFile(source: GridSource) = "${source.name}_places"

    private fun pointKey(level: Int, column: Int, row: Int): Long =
        (level.toLong() shl 40) or (column.toLong() shl 20) or row.toLong()

    /** Negative, so it can never equal a lattice key. */
    private fun placeKey(place: SavedLocation): Long {
        val lat = ((place.latitude + 90.0) * 1000).roundToLong()
        val lon = ((place.longitude + 180.0) * 1000).roundToLong()
        return Long.MIN_VALUE or (lat shl 20) or lon
    }

    private companion object {
        const val TAG = "SparkMap"
        const val HOUR_MS = 3_600_000L
        const val PRUNE_AFTER_MS = 24 * HOUR_MS
        const val MAX_POINTS_PER_REQUEST = 400
        const val POINTS_PER_MINUTE = 560
        const val MAX_POINTS_IN_MEMORY = 4000
        const val FILE_POINTS = 8
    }
}

@Serializable
private class GridPointDto(val hourly: GridHourlyDto)

@Serializable
private class GridHourlyDto(
    val time: List<Long>,
    @SerialName("temperature_2m") val temperature: List<Float?> = emptyList(),
    val precipitation: List<Float?> = emptyList(),
    val snowfall: List<Float?> = emptyList(),
    @SerialName("wind_speed_10m") val windSpeed: List<Float?> = emptyList(),
    @SerialName("wind_direction_10m") val windDirection: List<Float?> = emptyList(),
    @SerialName("european_aqi") val europeanAqi: List<Float?> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Float?> = emptyList()
) {
    fun toSeries(source: GridSource, fetchedAtMs: Long): PointSeries {
        val hours = source.steps
        require(time.isNotEmpty()) { "No hours" }
        val values = FloatArray(source.variables.size * hours) { Float.NaN }
        fun List<Float?>.orNaN(i: Int): Float = getOrNull(i) ?: Float.NaN
        for (h in 0 until minOf(hours, time.size)) {
            source.variables.forEachIndexed { row, variable ->
                values[row * hours + h] = when (variable) {
                    GridVariable.TEMPERATURE_C -> temperature.orNaN(h)
                    GridVariable.PRECIPITATION_MM -> precipitation.orNaN(h)
                    GridVariable.SNOW_FRACTION -> snowFraction(precipitation.orNaN(h), snowfall.orNaN(h))
                    GridVariable.WIND_U -> windU(windSpeed.orNaN(h), windDirection.orNaN(h))
                    GridVariable.WIND_V -> windV(windSpeed.orNaN(h), windDirection.orNaN(h))
                    GridVariable.EUROPEAN_AQI -> europeanAqi.orNaN(h)
                    GridVariable.THUNDER -> thunderOf(weatherCode.orNaN(h))
                }
            }
        }
        return PointSeries(time.first() / HOUR_SEC, hours, fetchedAtMs, source.variables, values)
    }
}

/** Columns are named after their model, but only when a point has more than one, so they stay raw. */
@Serializable
private class QuarterPointDto(@SerialName("minutely_15") val quarters: Map<String, List<Double?>>)

/** The first native model that covers the point, as mm per hour. All NaN where there is none. */
private fun quarterSeries(source: GridSource, columns: Map<String, List<Double?>>, fetchedAtMs: Long): PointSeries {
    val time = columns["time"].orEmpty()
    val start = requireNotNull(time.firstOrNull()) { "No times" }
    val steps = source.steps
    val values = FloatArray(source.variables.size * steps) { Float.NaN }
    val model = NATIVE_15MIN_MODELS.firstOrNull { name -> columns["precipitation_$name"]?.any { it != null } == true }
    if (model != null) {
        val rain = columns.getValue("precipitation_$model")
        val snow = columns["snowfall_$model"].orEmpty()
        for (k in 0 until minOf(steps, time.size)) {
            val fell = rain.getOrNull(k)?.toFloat() ?: Float.NaN
            values[k] = fell * (HOUR_SEC / QUARTER_SEC)
            values[steps + k] = snowFraction(fell, snow.getOrNull(k)?.toFloat() ?: Float.NaN)
        }
    }
    return PointSeries(start.toLong() / source.stepSec, steps, fetchedAtMs, source.variables, values, source.stepSec)
}
