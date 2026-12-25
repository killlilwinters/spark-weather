package com.pixelweather.app.detail

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import com.pixelweather.core.model.ClimateNormals
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherDetailData
import com.pixelweather.core.model.WeatherDetailSource
import kotlinx.coroutines.CancellationException

/** One on-demand load: the last good value survives a later failure. */
internal data class Loaded<T>(
    val value: T? = null,
    val isLoading: Boolean = false,
    val failed: Boolean = false
)

/** Holds what the sheets have loaded, per location, for as long as the app is on screen. */
@Stable
internal class DetailStore(private val source: WeatherDetailSource) {
    private val forecasts = mutableStateMapOf<String, Loaded<WeatherDetailData>>()
    private val climates = mutableStateMapOf<String, Loaded<ClimateNormals>>()

    fun forecast(locationId: String): Loaded<WeatherDetailData> =
        forecasts[locationId] ?: Loaded(isLoading = true)

    fun climate(locationId: String): Loaded<ClimateNormals> =
        climates[locationId] ?: Loaded(isLoading = true)

    suspend fun refreshForecast(location: SavedLocation) =
        refresh(forecasts, location.id) { source.loadDetail(location) }

    suspend fun refreshClimate(location: SavedLocation) =
        refresh(climates, location.id) { source.loadClimate(location) }

    private suspend fun <T> refresh(
        into: MutableMap<String, Loaded<T>>,
        id: String,
        load: suspend () -> Result<T>
    ) {
        val previous = into[id]?.value
        into[id] = Loaded(value = previous, isLoading = true)
        val result = try {
            load()
        } catch (cancelled: CancellationException) {
            into[id] = Loaded(value = previous)
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        into[id] = result.fold(
            onSuccess = { Loaded(value = it) },
            onFailure = {
                if (it is CancellationException) throw it
                Loaded(value = previous, failed = true)
            }
        )
    }
}
