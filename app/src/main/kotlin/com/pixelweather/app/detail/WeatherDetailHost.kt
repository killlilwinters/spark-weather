package com.pixelweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import com.pixelweather.core.data.PreferencesRepository
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.DetailMetric
import com.pixelweather.core.model.DetailRequest
import com.pixelweather.core.model.WeatherDetailSource
import com.pixelweather.core.model.WeatherSnapshot

/** Presents the detail sheet for [request] above the whole app; null hides it. */
@Composable
internal fun WeatherDetailHost(
    request: DetailRequest?,
    snapshot: WeatherSnapshot,
    source: WeatherDetailSource,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = request != null, onBack = onDismiss)
    var shown by remember { mutableStateOf(request) }
    if (request != null) shown = request

    AnimatedVisibility(
        visible = request != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it }
    ) {
        val current = shown ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E141B))
                .pointerInput(Unit) {}
        ) {
            if (current.metric == DetailMetric.MOON) {
                MoonDetailSheet(snapshot = snapshot, onDismiss = onDismiss)
            } else {
                MetricDetailSheet(
                    request = current,
                    snapshot = snapshot,
                    source = source,
                    prefs = prefs,
                    prefsRepository = prefsRepository,
                    onDismiss = onDismiss
                )
            }
        }
    }
}
