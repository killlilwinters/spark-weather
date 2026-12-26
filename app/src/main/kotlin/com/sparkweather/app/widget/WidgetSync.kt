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
    // Waves arrive after the weather, from a server of their own
    val fetched = locations.map { city -> snapshots[city.id]?.let { it.fetchedAtEpochMs to it.waves?.checkedAtMs } }
    // Whatever the user can see change on a widget
    val shown = listOf(
        prefs.useFahrenheit, prefs.windUnit, prefs.precipUnit, prefs.pressureUnit, prefs.distanceUnit,
        prefs.pixelSizePx, prefs.typographyMode, prefs.increaseContrast, prefs.reduceTransparency, prefs.reduceMotion
    )
    LaunchedEffect(shown, locations, fetched) {
        // Cities refresh one after another, and a deletion reaches the database just after the list.
        delay(700)
        Widgets.updateAll(context)
        WidgetPickerPreviews.renew(context)
    }
}
