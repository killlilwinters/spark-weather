package com.sparkweather.app

import android.content.Context
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.WeatherRepository
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.LocationList
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * What the phone has stored: the first frame already shows it. Without this the app would open on
 * a stand-in sky and turn into the real one while the user is looking.
 */
internal class StartState(
    /** As stored: not every one has a page, see [LocationList.shown]. */
    val locations: List<SavedLocation>,
    val snapshots: Map<String, WeatherSnapshot>,
    val prefs: AppPreferences
) {
    /** The page a widget asked for, else the first. */
    fun pageOf(cityId: String?): Int = LocationList.pageOf(locations, cityId).coerceAtLeast(0)

    companion object {
        suspend fun load(context: Context): StartState = withContext(Dispatchers.Default) {
            val prefs = async { PreferencesRepository(context).preferences.first() }
            val repository = WeatherRepository(context)
            val locations = repository.getSavedLocations()
            // Side by side: each city's sun and moon take a while to work out
            val snapshots = locations.map { async { it.id to repository.loadCachedOrClearSky(it) } }
            StartState(locations, snapshots.awaitAll().toMap(), prefs.await())
        }
    }
}
