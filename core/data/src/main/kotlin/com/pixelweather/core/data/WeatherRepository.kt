package com.pixelweather.core.data

import android.content.Context
import android.util.Log
import com.pixelweather.core.model.DefaultLocations
import com.pixelweather.core.model.GeocodingResult
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class WeatherRepository(
    context: Context,
    private val cache: WeatherCacheDatabase = WeatherCacheDatabase.get(context),
    private val client: OpenMeteoClient = OpenMeteoClient(),
    private val sunCalc: SunCalcService = SunCalcService(),
    val locationProvider: DeviceLocationProvider = DeviceLocationProvider(context)
) {
    suspend fun getSavedLocations(): List<SavedLocation> = cache.getSavedLocations()

    suspend fun upsertLocation(location: SavedLocation) = cache.upsertLocation(location)

    suspend fun deleteLocation(id: String) = cache.deleteLocation(id)

    suspend fun loadCachedOrFallback(location: SavedLocation): WeatherSnapshot {
        val cached = cache.getSnapshot(location.id)
        if (cached != null) {
            val freshAstro = sunCalc.compute(
                latitude = cached.location.latitude,
                longitude = cached.location.longitude,
                timezoneId = cached.location.timezoneId
            )
            return cached.copy(astronomy = freshAstro)
        }
        return DefaultLocations.fallbackSnapshot(location)
    }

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
            )
            cache.saveSnapshot(snapshot)
            cache.upsertLocation(snapshot.location)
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

    suspend fun searchCities(query: String): List<GeocodingResult> =
        runCatching { client.searchLocations(query) }.getOrDefault(emptyList())

    companion object {
        private const val TAG = "PixelWeatherData"
    }
}
