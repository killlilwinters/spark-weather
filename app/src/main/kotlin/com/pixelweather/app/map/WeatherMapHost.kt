package com.pixelweather.app.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherSnapshot

/** Full-screen weather map above the whole app. */
@Composable
internal fun WeatherMapHost(
    visible: Boolean,
    activeLocation: SavedLocation,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E141B))
                .pointerInput(Unit) {}
        )
    }
}
