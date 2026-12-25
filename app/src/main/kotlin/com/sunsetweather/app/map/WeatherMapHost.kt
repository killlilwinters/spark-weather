package com.sunsetweather.app.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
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
import kotlinx.coroutines.flow.first
import kotlin.math.abs

private enum class MapPanel { NONE, LAYERS, LOCATIONS, SOURCES }

/**
 * Full-screen weather map above the whole app, growing out of [MapMorph.origin].
 *
 * [onCoveringChange] reports when the map hides everything below it, so the screen underneath can
 * stop drawing. [onReopen] is a touch on the map while it is on its way back.
 */
@Composable
internal fun WeatherMapHost(
    visible: Boolean,
    morph: MapMorph,
    activeLocation: SavedLocation,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    onDismiss: () -> Unit,
    onReopen: () -> Unit,
    initialLayer: WeatherMapLayer? = null,
    onSelectLocation: (SavedLocation) -> Unit = {},
    onCoveringChange: (Boolean) -> Unit = {}
) {
    var lastLayer by rememberSaveable { mutableStateOf(WeatherMapLayer.PRECIPITATION) }
    val report by rememberUpdatedState(onCoveringChange)
    val reduceMotion = LocalAccessibilityStyle.current.reduceMotion
    LaunchedEffect(visible) { if (visible) morph.open(reduceMotion) else morph.close(reduceMotion) }
    LaunchedEffect(morph) { snapshotFlow { morph.isCovering }.collect { report(it) } }
    if (visible || morph.isShown) {
        // The place it opened on: a page swiped to meanwhile must not start another map
        val start = remember { activeLocation }
        WeatherMapScreen(
            morph = morph,
            isOpen = visible,
            activeLocation = start,
            locations = locations,
            snapshots = snapshots,
            prefs = prefs,
            startLayer = remember { initialLayer ?: lastLayer },
            onLayerChange = { lastLayer = it },
            onSelectLocation = onSelectLocation,
            onDismiss = onDismiss,
            onReopen = onReopen
        )
    }
}

@Composable
private fun WeatherMapScreen(
    morph: MapMorph,
    isOpen: Boolean,
    activeLocation: SavedLocation,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    startLayer: WeatherMapLayer,
    onLayerChange: (WeatherMapLayer) -> Unit,
    onSelectLocation: (SavedLocation) -> Unit,
    onDismiss: () -> Unit,
    onReopen: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val assets = remember { WeatherMapAssets.get(context) }
    val cellPx = mapCellPx(prefs.pixelSizePx)
    val screen = LocalWindowInfo.current.containerSize
    val state = remember(cellPx) {
        val stage = assets.stage(stageKey(activeLocation, locations, screen, cellPx))
        WeatherMapState(assets, density, cellPx, activeLocation, screen.toSize(), stage).apply { layer = startLayer }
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
    val playback = remember(state) { MapPlayback() }
    // Like the iPhone, only rain starts by itself
    var isPlaying by remember { mutableStateOf(startLayer == WeatherMapLayer.PRECIPITATION && !reduceMotion) }

    // A second press while it closes is one press too many, not a wish to leave the app
    BackHandler { if (panel != MapPanel.NONE) panel = MapPanel.NONE else if (isOpen) onDismiss() }
    if (!isOpen && panel != MapPanel.NONE) panel = MapPanel.NONE
    val home = remember(state) { state.camera }
    var glides by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state) {
        var away: MapCamera? = null
        snapshotFlow { morph.isClosing }.collect { isClosing ->
            if (isClosing && away == null) {
                motion.stop()
                state.isMoving = true
                away = state.camera.takeIf { it != home && it.isNear(home, state) }
                glides = away != null
            }
            // The ground glides back under the card while the window closes around it
            morph.onBox = { t -> away?.let { state.glide(home, it, t) } }
            if (!isClosing) {
                state.isMoving = false
                away = null
                glides = false
            }
        }
    }
    val fadesIntoOrigin = { morph.origin?.matchesMap != true || (state.camera != home && !glides) }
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
    // The first forecast comes in while the window opens. Closing takes the weather off at once
    val isWeatherOn by remember(state) { derivedStateOf { morph.isWeatherDue && state.isWeatherReady } }
    LaunchedEffect(state, isWeatherOn) {
        if (isWeatherOn) {
            animate(state.weatherStrength, 1f, animationSpec = tween(200, easing = LinearEasing)) { value, _ ->
                state.weatherStrength = value
            }
        } else {
            state.weatherStrength = 0f
        }
    }
    val showsRain = state.layer == WeatherMapLayer.PRECIPITATION
    if (isPlaying && isWeatherOn) {
        LaunchedEffect(state) {
            var last = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    playback.advance((now - last) / 1e9f, state.span)
                    last = now
                    state.hourOffset = playback.hourOffset
                }
            }
        }
    }
    fun seek(hour: Float) {
        playback.seek(hour)
        state.hourOffset = hour
    }
    val hasQuarterHours = showsRain && state.selectedId in state.quarterHourPlaces
    if (!hasQuarterHours && state.span == MapSpan.ONE_HOUR) {
        SideEffect {
            state.span = MapSpan.TWELVE_HOURS
            seek(0f)
        }
    }

    fun choose(location: SavedLocation) {
        state.selectedId = location.id
        motion.flyTo(location)
        onSelectLocation(location)
    }

    val selected = locations.firstOrNull { it.id == state.selectedId } ?: activeLocation
    if (showsRain && isWeatherOn) LaunchedEffect(state, selected.id) { state.checkQuarterHours(selected) }
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().mapWindow(morph, fadesIntoOrigin).background(Color(0xFF17232F))) {
        Box(Modifier.fillMaxSize().mapShift(morph)) {
            WeatherMapSurface(
                state = state,
                motion = motion,
                recording = recording,
                locations = locations,
                snapshots = snapshots,
                prefs = prefs,
                morph = morph,
                onSelect = ::choose,
                modifier = Modifier.fillMaxSize()
            )
            morph.origin?.badge?.let { badge ->
                Box(Modifier.align(Alignment.Center).graphicsLayer {
                    // Gone at the first touch, back as the pin leaves and the map nears the card
                    alpha = if (!morph.isClosing) 0f else
                        (1f - 2f * morph.pin.value).coerceIn(0f, 1f) * (1f - 2f * morph.box.value).coerceIn(0f, 1f)
                }) { badge() }
            }
        }
        if (!morph.hasControls) {
            TurnRound(isOpen, onReopen)
            return@Box
        }
        val buttonsFade = Modifier.graphicsLayer { alpha = morph.buttons.value }
        val panelsFade = Modifier.graphicsLayer { alpha = morph.panels.value }
        // The strip along the top that holds every icon button; drawn after the map, which records it
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val strip = Rect(0f, 0f, size.width, (statusBar + ICON_STRIP).toPx())
                softened.run { record(recording, Offset.Zero, strip) }
            }
        )

        Column(Modifier.padding(start = 14.dp, top = statusBar + 8.dp)) {
            Box(buttonsFade) { GlassButton(glass, "close", "Close map", onDismiss) }
            Spacer(Modifier.height(12.dp))
            MapLegend(state.layer, prefs, cellPx, showsSnow = state.field?.hasSnow == true, modifier = panelsFade)
            MapDataLink(cellPx, onClick = { panel = MapPanel.SOURCES }, modifier = panelsFade)
        }

        Column(buttonsFade.align(Alignment.TopEnd).padding(end = 14.dp, top = statusBar + 8.dp)) {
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
            modifier = panelsFade
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = navigationBar + 4.dp)
        ) {
            MapGlassPanel(glass, Modifier.fillMaxWidth().height(112.dp)) {
                MapTimeline(
                    state, zoneOf(selected), isPlaying && isOpen,
                    hasSpans = hasQuarterHours,
                    onPlayingChange = { isPlaying = it },
                    onSpanChange = {
                        state.span = it
                        seek(0f)
                    },
                    onScrub = {
                        isPlaying = false
                        seek(it)
                    }
                )
            }
            // Fades but keeps its place, so the panel above does not move
            val credit = remember { Animatable(1f) }
            LaunchedEffect(credit) {
                snapshotFlow { morph.panels.value >= 1f || morph.fade.value < 1f }.first { it }
                delay(CREDIT_MS)
                credit.animateTo(0f, tween(400))
            }
            val isCredited by remember { derivedStateOf { credit.value > 0f } }
            if (isCredited) {
                MapAttribution(
                    cellPx,
                    onClick = { panel = MapPanel.SOURCES },
                    modifier = Modifier.height(CREDIT_HEIGHT).graphicsLayer { alpha = credit.value }
                )
            } else {
                Spacer(Modifier.height(CREDIT_HEIGHT))
            }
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
                    if (it != state.layer) {
                        state.layer = it
                        isPlaying = it == WeatherMapLayer.PRECIPITATION && !reduceMotion
                        seek(0f)
                    }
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
        if (!morph.isSettled) TurnRound(isOpen, onReopen)
    }
}

/** While the map is on its way it only answers to one touch: on the way out, by coming back. */
@Composable
private fun TurnRound(isOpen: Boolean, onReopen: () -> Unit) {
    Box(Modifier.fillMaxSize().pointerInput(isOpen) { detectTapGestures { if (!isOpen) onReopen() } })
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

private const val CREDIT_MS = 6_000L
private val CREDIT_HEIGHT = 22.dp

/** From the status bar to a little below the lowest icon button. */
private val ICON_STRIP = 190.dp

/** Close enough for the map to glide home rather than fade: about two screens and one zoom level. */
private fun MapCamera.isNear(home: MapCamera, state: WeatherMapState): Boolean {
    val scale = state.pixelsPerWorld
    return abs(zoom - home.zoom) <= 1.2 && abs(x - home.x) * scale <= state.viewport.width * 2 &&
        abs(y - home.y) * scale <= state.viewport.height
}
