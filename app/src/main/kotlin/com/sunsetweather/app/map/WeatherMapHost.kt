package com.sunsetweather.app.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.model.WeatherSnapshot
import com.sunsetweather.core.model.WebMercator
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.PixelLiquidGlassCircleButton
import com.sunsetweather.core.shaders.glassButtonTint
import com.sunsetweather.core.shaders.rememberSoftBackdrop
import kotlinx.coroutines.delay

private enum class MapPanel { NONE, LAYERS, LOCATIONS, SOURCES }

/**
 * Full-screen weather map above the whole app.
 *
 * [onCoveringChange] reports when the map hides everything below it, so the screen underneath can
 * stop drawing. [onSelectLocation] follows the city chosen on the map.
 */
@Composable
internal fun WeatherMapHost(
    visible: Boolean,
    activeLocation: SavedLocation,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    onDismiss: () -> Unit,
    initialLayer: WeatherMapLayer? = null,
    onSelectLocation: (SavedLocation) -> Unit = {},
    onCoveringChange: (Boolean) -> Unit = {}
) {
    var lastLayer by rememberSaveable { mutableStateOf(WeatherMapLayer.PRECIPITATION) }
    val report by rememberUpdatedState(onCoveringChange)
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
        val isCovering = transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
        LaunchedEffect(isCovering) { report(isCovering) }
        DisposableEffect(Unit) { onDispose { report(false) } }
        WeatherMapScreen(
            activeLocation = activeLocation,
            locations = locations,
            snapshots = snapshots,
            prefs = prefs,
            startLayer = initialLayer ?: lastLayer,
            onLayerChange = { lastLayer = it },
            onSelectLocation = onSelectLocation,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun WeatherMapScreen(
    activeLocation: SavedLocation,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    startLayer: WeatherMapLayer,
    onLayerChange: (WeatherMapLayer) -> Unit,
    onSelectLocation: (SavedLocation) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val assets = remember { WeatherMapAssets.get(context) }
    val cellPx = mapCellPx(prefs.pixelSizePx)
    val state = remember(cellPx) {
        WeatherMapState(assets, density, cellPx, activeLocation).apply { layer = startLayer }
    }
    val motion = remember(state) { MapMotion(state, scope) }
    val reduceMotion = LocalAccessibilityStyle.current.reduceMotion
    motion.reduceMotion = reduceMotion
    val recording = rememberGraphicsLayer()
    val softened = rememberSoftBackdrop(shrink = 2f, blur = 1.5f + 5f * prefs.tintAmount)
    val glass = remember(recording, softened, prefs.pixelSizePx, prefs.tintAmount) {
        MapGlass(recording, softened.layer, prefs.pixelSizePx, prefs.tintAmount)
    }
    val currentLocations by rememberUpdatedState(locations)
    var panel by remember { mutableStateOf(MapPanel.NONE) }
    var isPlaying by remember { mutableStateOf(false) }

    BackHandler { if (panel != MapPanel.NONE) panel = MapPanel.NONE else onDismiss() }
    DisposableEffect(assets) { onDispose { assets.trim() } }
    LaunchedEffect(state) {
        state.maintainBasemap {
            currentLocations.map { PinSpace(WebMercator.x(it.longitude), WebMercator.y(it.latitude), it.name) }
        }
    }
    LaunchedEffect(state) { state.maintainForecast { currentLocations } }
    LaunchedEffect(state) {
        while (true) {
            state.nowSec = System.currentTimeMillis() / 1000.0
            delay(60_000L)
        }
    }
    if (isPlaying) {
        LaunchedEffect(state) {
            var last = withFrameNanos { it }
            if (state.hourOffset >= TIMELINE_HOURS - 0.05f) state.hourOffset = 0f
            while (true) {
                withFrameNanos { now ->
                    val next = state.hourOffset + (now - last) / 1e9f * PLAY_HOURS_PER_SECOND
                    last = now
                    state.hourOffset = if (next > TIMELINE_HOURS) 0f else next
                }
            }
        }
    }

    fun choose(location: SavedLocation) {
        state.selectedId = location.id
        motion.flyTo(location)
        onSelectLocation(location)
    }

    val selected = locations.firstOrNull { it.id == state.selectedId } ?: activeLocation
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(Color(0xFF17232F))) {
        WeatherMapSurface(
            state = state,
            motion = motion,
            recording = recording,
            locations = locations,
            snapshots = snapshots,
            prefs = prefs,
            onSelect = ::choose,
            modifier = Modifier.fillMaxSize()
        )
        // The strip along the top that holds every icon button; drawn after the map, which records it
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val strip = Rect(0f, 0f, size.width, (statusBar + ICON_STRIP).toPx())
                softened.run { record(recording, Offset.Zero, strip) }
            }
        )

        Column(Modifier.padding(start = 14.dp, top = statusBar + 8.dp)) {
            GlassButton(glass, "close", "Close map", onDismiss)
            Spacer(Modifier.height(12.dp))
            MapLegend(state.layer, prefs, cellPx)
        }

        Column(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = statusBar + 8.dp)) {
            MapGlassPanel(glass, Modifier.width(48.dp).height(98.dp), corner = 24.dp, holdsText = false) {
                Column {
                    MapIconTarget("layers", "Choose layer, now ${state.layer.title}", { panel = MapPanel.LAYERS }, Modifier.size(48.dp, 49.dp))
                    MapIconTarget("nav", "Centre on ${selected.mapName}", { motion.flyTo(selected) }, Modifier.size(48.dp, 49.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassButton(glass, "list", "Your locations") { panel = MapPanel.LOCATIONS }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = navigationBar + 4.dp)
        ) {
            MapGlassPanel(glass, Modifier.fillMaxWidth().height(112.dp)) {
                MapTimeline(state, zoneOf(selected), isPlaying, onPlayingChange = { isPlaying = it })
            }
            MapAttribution(cellPx, onClick = { panel = MapPanel.SOURCES })
        }

        if (panel != MapPanel.NONE) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { panel = MapPanel.NONE } })
        }
        AnimatedVisibility(
            visible = panel == MapPanel.LAYERS,
            enter = if (reduceMotion) {
                fadeIn(tween(120))
            } else {
                fadeIn(tween(120)) + scaleIn(tween(180), 0.6f, TransformOrigin(1f, 0f))
            },
            exit = if (reduceMotion) {
                fadeOut(tween(110))
            } else {
                fadeOut(tween(110)) + scaleOut(tween(140), 0.7f, TransformOrigin(1f, 0f))
            },
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = statusBar + 8.dp)
        ) {
            MapGlassPanel(glass, Modifier.width(236.dp).height(200.dp)) {
                LayerMenu(state.layer, onSelect = {
                    state.layer = it
                    onLayerChange(it)
                    panel = MapPanel.NONE
                })
            }
        }
        val bottomPanel = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 10.dp, end = 10.dp, bottom = navigationBar + 8.dp)
        AnimatedVisibility(
            visible = panel == MapPanel.LOCATIONS,
            enter = sheetEnter(reduceMotion),
            exit = sheetExit(reduceMotion),
            modifier = bottomPanel
        ) {
            MapGlassPanel(glass, Modifier.fillMaxWidth(), corner = 30.dp) {
                MapLocationsSheet(state, locations, snapshots, prefs, onSelect = {
                    panel = MapPanel.NONE
                    choose(it)
                }, onClose = { panel = MapPanel.NONE })
            }
        }
        AnimatedVisibility(
            visible = panel == MapPanel.SOURCES,
            enter = sheetEnter(reduceMotion),
            exit = sheetExit(reduceMotion),
            modifier = bottomPanel
        ) {
            MapGlassPanel(glass, Modifier.fillMaxWidth(), corner = 30.dp) {
                MapSourcesSheet(onClose = { panel = MapPanel.NONE })
            }
        }
    }
}

private fun sheetEnter(reduceMotion: Boolean): EnterTransition =
    if (reduceMotion) fadeIn(tween(140)) else fadeIn(tween(140)) + slideInVertically(tween(240)) { it / 2 }

private fun sheetExit(reduceMotion: Boolean): ExitTransition =
    if (reduceMotion) fadeOut(tween(140)) else fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 2 }

@Composable
private fun GlassButton(glass: MapGlass, icon: String, label: String, onClick: () -> Unit) {
    PixelLiquidGlassCircleButton(
        onClick = onClick,
        size = 48.dp,
        customBackdropLayer = glass.softened,
        customBackdropRootOrigin = Offset.Zero,
        pixelSizePxOverride = glass.pixelSizePx,
        tintAmountOverride = glass.iconTintAmount,
        customTint = glassButtonTint(glass.tintAmount),
        modifier = Modifier.semantics { contentDescription = label }
    ) {
        PixelTinyIcon(type = icon, modifier = Modifier.size(22.dp))
    }
}

/** From the status bar to a little below the lowest icon button. */
private val ICON_STRIP = 190.dp

/** 24 hours in about 16 seconds. */
private const val PLAY_HOURS_PER_SECOND = 1.5f
