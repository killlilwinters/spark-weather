package com.sparkweather.app.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.delay

/** Redraws placed widgets when the app's data, cities or units change. */
@Composable
fun WidgetSync(prefs: AppPreferences, locations: List<SavedLocation>, snapshots: Map<String, WeatherSnapshot>) {
    val context = LocalContext.current.applicationContext
    val fetched = locations.map { snapshots[it.id]?.fetchedAtEpochMs }
    LaunchedEffect(prefs.useFahrenheit, locations, fetched) {
        // Cities refresh one after another, and a deletion reaches the database just after the list.
        delay(700)
        Widgets.updateAll(context)
    }
}
