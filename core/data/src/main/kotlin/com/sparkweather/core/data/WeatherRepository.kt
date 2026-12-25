package com.sparkweather.core.data

import android.content.Context
import android.util.Log
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

class WeatherRepository(
    context: Context,
    private val cache: WeatherCacheDatabase = WeatherCacheDatabase.get(context),
    private val client: OpenMeteoClient = OpenMeteoClient(),
    private val sunCalc: SunCalcService = SunCalcService(),
    val locationProvider: DeviceLocationProvider = DeviceLocationProvider(context)
) {
    private val assets = context.applicationContext.assets
    private val listWrites = Mutex()
    private val airportIndex by lazy {
        assets.open("airports.tsv").bufferedReader().useLines { AirportIndex(it) }
    }

    suspend fun getSavedLocations(): List<SavedLocation> = cache.getSavedLocations()

    suspend fun upsertLocation(location: SavedLocation) = cache.upsertLocation(location)

    /** Makes the stored list exactly [locations], in this order. */
    suspend fun saveLocationList(locations: List<SavedLocation>) =
        listWrites.withLock { cache.replaceLocations(locations) }

    suspend fun loadCachedOrClearSky(location: SavedLocation): WeatherSnapshot {
        val cached = cache.getSnapshot(location.id)
        if (cached != null) {
            val freshAstro = sunCalc.compute(
                latitude = cached.location.latitude,
                longitude = cached.location.longitude,
                timezoneId = cached.location.timezoneId
            )
            val sunEvents = sunCalc.sunEvents(
                cached.location.latitude, cached.location.longitude, cached.location.timezoneId
            )
            return cached.copy(astronomy = freshAstro, sunEvents = sunEvents)
        }
        return clearSky(location)
    }

    fun clearSky(location: SavedLocation): WeatherSnapshot = clearSky(location, sunCalc)

    suspend fun refresh(location: SavedLocation): Result<WeatherSnapshot> = runCatching {
        coroutineScope {
            val forecastDeferred = async {
                client.fetchForecast(location.latitude, location.longitude)
            }
            val aqiDeferred = async {
                client.fetchAirQuality(location.latitude, location.longitude)
            }
            val forecast = forecastDeferred.await()
            val aqi = aqiDeferred.await()
            val tz = forecast.timezone?.ifBlank { location.timezoneId } ?: location.timezoneId
            val astronomy = sunCalc.compute(location.latitude, location.longitude, tz)
            val snapshot = client.toSnapshot(
                location = location,
                forecast = forecast,
                astronomy = astronomy,
                airQuality = aqi,
                fetchedAtEpochMs = System.currentTimeMillis()
            ).copy(sunEvents = sunCalc.sunEvents(location.latitude, location.longitude, tz))
            cache.saveSnapshot(snapshot)
            // The list may have been reordered, or this place removed, while the request ran
            cache.updateLocation(snapshot.location)
            Log.i(
                TAG,
                "Live update ${snapshot.location.name}: ${snapshot.current.tempC}°C " +
                    "${snapshot.current.conditionLabel}, AQI=${snapshot.airQuality?.europeanAqi}, " +
                    "hourly=${snapshot.hourly.size}, daily=${snapshot.daily.size}"
            )
            snapshot
        }
    }.onFailure { err ->
        Log.w(TAG, "Refresh failed for ${location.name}: ${err.message}", err)
    }

    suspend fun refreshCurrentGpsLocation(): SavedLocation? {
        val gps = locationProvider.fetchCurrentLocation() ?: return null
        cache.upsertLocation(gps)
        return gps
    }

    /**
     * Airports straight from the bundled list, then the same merged with Open-Meteo's cities.
     * Without a network the airports remain and the result says cities are unavailable.
     */
    fun search(query: String): Flow<SearchResults> = flow {
        val airports = airportIndex.search(query)
        emit(SearchResults(AirportIndex.merge(query, emptyList(), airports), isLoading = true))
        delay(SEARCH_DEBOUNCE_MS)
        val cities = try {
            client.searchLocations(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "City search failed: ${e.message}")
            null
        }
        emit(
            SearchResults(
                items = AirportIndex.merge(query, cities.orEmpty(), airports),
                isLoading = false,
                citiesUnavailable = cities == null
            )
        )
    }.flowOn(Dispatchers.Default)

    companion object {
        private const val TAG = "SparkData"
        private const val SEARCH_DEBOUNCE_MS = 200L
    }
}

/** The sun's upper edge touches the horizon, with the air's refraction. */
private const val SUNRISE_ELEVATION_DEG = -0.833f

/**
 * For a city whose weather is not known yet: an empty sky, with the sun or moon where they really
 * are. Its figures are stand-ins that must not be shown, which `isLive = false` tells.
 */
internal fun clearSky(location: SavedLocation, sunCalc: SunCalcService, at: Instant = Instant.now()): WeatherSnapshot {
    val astronomy = sunCalc.compute(location.latitude, location.longitude, location.timezoneId, at)
    val condition = if (astronomy.solarElevationDeg > SUNRISE_ELEVATION_DEG) {
        WeatherCondition.CLEAR_DAY
    } else {
        WeatherCondition.CLEAR_NIGHT
    }
    return DefaultLocations.fallbackSnapshot(location, condition).copy(astronomy = astronomy)
}
