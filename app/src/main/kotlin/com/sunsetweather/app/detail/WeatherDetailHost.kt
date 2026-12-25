package com.sunsetweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.sunsetweather.app.map.MapOrigin
import com.sunsetweather.core.data.PreferencesRepository
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.model.DetailMetric
import com.sunsetweather.core.model.DetailRequest
import com.sunsetweather.core.model.WeatherSnapshot

/**
 * Presents the detail sheet for [request] above the whole app; null hides it.
 *
 * [onCoveringChange] reports when the sheet is fully open, so the caller can stop drawing what is
 * behind it.
 */
@Composable
internal fun WeatherDetailHost(
    request: DetailRequest?,
    snapshot: WeatherSnapshot,
    store: DetailStore,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    onOpenWindMap: (MapOrigin) -> Unit,
    onDismiss: () -> Unit,
    onCoveringChange: (Boolean) -> Unit = {}
) {
    BackHandler(enabled = request != null, onBack = onDismiss)

    val sheet = rememberDetailSheetState(onDismiss)
    // What is on screen, kept while it animates away
    var shown by remember { mutableStateOf<Shown?>(null) }
    var openings by remember { mutableIntStateOf(0) }

    LaunchedEffect(request) {
        if (request != null) {
            if (shown?.request != request) shown = Shown(request, snapshot, ++openings)
            // Compose and lay out off screen first, so that cost is not paid mid-slide
            withFrameNanos { }
            withFrameNanos { }
            sheet.animateTo(0f)
        } else if (shown != null) {
            sheet.animateTo(1f) { shown = null }
        }
    }
    LaunchedEffect(sheet) {
        snapshotFlow { sheet.isCovering }.collect { onCoveringChange(it) }
    }

    val current = shown ?: return
    // The live snapshot while open; the one it was opened with if the city changes during the close
    val live = if (request != null && snapshot.location.id == current.snapshot.location.id) {
        snapshot
    } else {
        current.snapshot
    }

    DetailSheetShell(
        state = sheet,
        interactive = request != null,
        pixelSizePx = prefs.pixelSizePx,
        // The Moon sheet is darker than the others, and the shell shows under the navigation bar
        surface = if (current.request.metric == DetailMetric.MOON) MoonColors.Sheet else DetailColors.Sheet
    ) {
        key(current.opening) {
            if (current.request.metric == DetailMetric.MOON) {
                MoonDetailSheet(snapshot = live, onDismiss = onDismiss)
            } else {
                CompositionLocalProvider(LocalGlassTint provides prefs.tintAmount) {
                    MetricDetailSheet(
                        request = current.request,
                        snapshot = live,
                        store = store,
                        prefs = prefs,
                        prefsRepository = prefsRepository,
                        onOpenWindMap = onOpenWindMap,
                        onDismiss = onDismiss
                    )
                }
            }
        }
    }
}

private class Shown(val request: DetailRequest, val snapshot: WeatherSnapshot, val opening: Int)
