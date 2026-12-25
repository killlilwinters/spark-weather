package com.pixelweather.app.detail

import androidx.compose.runtime.Composable
import com.pixelweather.core.data.PreferencesRepository
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.DetailRequest
import com.pixelweather.core.model.WeatherDetailSource
import com.pixelweather.core.model.WeatherSnapshot

@Composable
internal fun MetricDetailSheet(
    request: DetailRequest,
    snapshot: WeatherSnapshot,
    source: WeatherDetailSource,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    onDismiss: () -> Unit
) {
}
