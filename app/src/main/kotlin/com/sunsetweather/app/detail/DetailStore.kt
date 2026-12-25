package com.sunsetweather.app.detail

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import com.sunsetweather.core.data.DetailRepository
import com.sunsetweather.core.data.OpenMeteoHttpException
import com.sunsetweather.core.model.ClimateNormals
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.WeatherDetailData
import com.sunsetweather.core.model.WeatherDetailSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** One on-demand load: the last good value survives a later failure. */
internal data class Loaded<T>(
    val value: T? = null,
    val isLoading: Boolean = false,
    val error: Throwable? = null
) {
    val failed: Boolean get() = error != null
}

/**
 * What the sheets and the Averages card have loaded, per place. Downloads run in [scope], not in the
 * screen that asked, so closing a sheet never throws away a request whose quota is already spent.
 * Call from the main thread.
 */
@Stable
internal class DetailStore(
    private val source: WeatherDetailSource,
    private val scope: CoroutineScope
) {
    private val forecasts = mutableStateMapOf<String, Loaded<WeatherDetailData>>()
    private val climates = mutableStateMapOf<String, Loaded<ClimateNormals>>()
    private val running = HashSet<String>()

    fun forecast(location: SavedLocation): Loaded<WeatherDetailData> =
        forecasts[place(location)] ?: Loaded(isLoading = true)

    fun climate(location: SavedLocation): Loaded<ClimateNormals> =
        climates[place(location)] ?: Loaded(isLoading = true)

    /** The loaded normals if they are for today's date at [location], for the main screen card. */
    fun todaysNormals(location: SavedLocation): ClimateNormals? {
        val today = runCatching { LocalDate.now(ZoneId.of(location.timezoneId)).toString() }.getOrNull()
        return climates[place(location)]?.value?.takeIf { it.date == today }
    }

    fun isLoadingClimate(location: SavedLocation): Boolean =
        climates[place(location)]?.isLoading == true

    fun requestForecast(location: SavedLocation) =
        request(forecasts, "forecast", location) { source.loadDetail(location) }

    /** Costs hundreds of API calls the first time for a place: only ask when Averages is on screen. */
    fun requestClimate(location: SavedLocation) =
        request(climates, "climate", location) { source.loadClimate(location) }

    private fun <T> request(
        into: MutableMap<String, Loaded<T>>,
        kind: String,
        location: SavedLocation,
        load: suspend () -> Result<T>
    ) {
        val id = place(location)
        val job = "$kind:$id"
        if (!running.add(job)) return
        val previous = into[id]?.value
        into[id] = Loaded(value = previous, isLoading = true)
        scope.launch {
            val result = try {
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            into[id] = result.fold(
                onSuccess = { Loaded(value = it) },
                onFailure = { Loaded(value = previous, error = it) }
            )
        }.invokeOnCompletion { running.remove(job) }
    }

    /** "My location" keeps its id when it moves, so the coordinates are part of the key. */
    private fun place(location: SavedLocation): String =
        String.format(Locale.ROOT, "%s:%.2f,%.2f", location.id, location.latitude, location.longitude)

    companion object {
        private var instance: DetailStore? = null

        /** One per process, so that concurrent requests for a place share one download. */
        fun get(context: Context): DetailStore = instance ?: DetailStore(
            DetailRepository(context.applicationContext),
            MainScope()
        ).also { instance = it }
    }
}

/** What to tell the user about a load that failed. */
internal fun loadErrorText(error: Throwable?): String = when {
    error is OpenMeteoHttpException && error.code == 429 ->
        "Open-Meteo's free request limit has been reached. Try again later."
    error is OpenMeteoHttpException -> "Open-Meteo couldn't answer just now. Try again in a while."
    error is UnknownHostException || error is ConnectException || error is InterruptedIOException ->
        "Check your connection and try again."
    else -> "The data couldn't be read. Try again in a while."
}
