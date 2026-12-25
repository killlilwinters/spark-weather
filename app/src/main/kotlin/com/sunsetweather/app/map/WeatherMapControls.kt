package com.sunsetweather.app.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import com.sunsetweather.core.shaders.PixelLiquidGlassSegmentedPill
import kotlin.math.abs
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.model.MapRamp
import com.sunsetweather.core.model.MapRamps
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.model.WeatherSnapshot
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.ControlPanelScope
import com.sunsetweather.core.shaders.ControlPanelGlass
import com.sunsetweather.core.shaders.ControlPanelButton
import com.sunsetweather.core.shaders.PixelGlassControlPanel
import com.sunsetweather.core.shaders.glassButtonTint
import kotlinx.coroutines.delay
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What every glass control over the map needs to refract it. */
internal class MapGlass(
    /** The map itself, for the large panels, which frost it themselves. */
    val recording: GraphicsLayer,
    /** The map under the icon buttons, softened so a place name does not compete with an icon. */
    val softened: GraphicsLayer,
    val pixelSizePx: Float,
    val tintAmount: Float
) {
    /** Never fully clear: a place name bent under an icon would make it unreadable. */
    val iconTintAmount = 0.4f + 0.6f * tintAmount

    /** As clear as the round buttons, but white place names under it are held further back. */
    val iconPill = ControlPanelGlass(
        isFrosted = false,
        tint = glassButtonTint(tintAmount),
        maxLuma = 0.46f,
        foldStrength = 0.30f,
        glow = 0.75f
    )

    /**
     * Takes the colour of the map it lies on. The blur has already dissolved place names, so the
     * tint only has to keep white text readable: it lifts dark ground and dims bright weather.
     */
    val panel = ControlPanelGlass(
        isFrosted = true,
        tint = Color(0xFF26384A).copy(alpha = 0.10f + 0.56f * tintAmount),
        maxLuma = 0.38f - 0.06f * tintAmount,
        foldStrength = 0.62f,
        glow = 0.7f
    )
}

/** Glass that holds other controls: frosted if it [holdsText], otherwise as clear as the buttons. */
@Composable
internal fun MapGlassPanel(
    glass: MapGlass,
    modifier: Modifier = Modifier,
    corner: Dp = 26.dp,
    holdsText: Boolean = true,
    content: @Composable ControlPanelScope.() -> Unit
) {
    PixelGlassControlPanel(
        cornerRadius = corner,
        backdropLayer = if (holdsText) glass.recording else glass.softened,
        backdropOrigin = { Offset.Zero },
        pixelSizePx = glass.pixelSizePx,
        tintAmount = if (holdsText) glass.tintAmount else glass.iconTintAmount,
        style = if (holdsText) glass.panel else glass.iconPill,
        // Panels swallow touches: a drag on glass must not move the map below
        modifier = modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        content = content
    )
}

@Composable
internal fun MapIconTarget(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    // Dims for a frame under the finger, like the icon of a glass button; the lit glass needs it white
    val iconAlpha = remember { Animatable(1f) }
    LaunchedEffect(isPressed) {
        if (isPressed) iconAlpha.animateTo(1f, keyframes { durationMillis = 67; 0.5f at 16 }) else iconAlpha.snapTo(1f)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
    ) {
        PixelTinyIcon(type = icon, modifier = Modifier.size(22.dp).graphicsLayer { alpha = iconAlpha.value })
    }
}

@Composable
private fun ControlPanelScope.PanelCloseButton(label: String, onClose: () -> Unit) {
    ControlPanelButton(onClose, 44.dp, Modifier.semantics { contentDescription = label }) {
        PixelTinyIcon(type = "close", modifier = Modifier.size(20.dp))
    }
}

private val RAIN_NAMES = listOf("Extreme" to 0.06f, "Heavy" to 0.36f, "Moderate" to 0.66f, "Light" to 0.95f)

/** Colour scale. Not glass: it must read the same over any weather. */
@Composable
internal fun MapLegend(
    layer: WeatherMapLayer,
    prefs: AppPreferences,
    cellPx: Int,
    showsSnow: Boolean,
    modifier: Modifier = Modifier
) {
    val typography = PixelTheme.typography
    val isPrecipitation = layer == WeatherMapLayer.PRECIPITATION
    val ramp = MapRamps.of(layer)
    // Dry has no colour of its own, so the precipitation scale starts with the first visible step
    val hidden = if (isPrecipitation) 1 else 0
    val labels = remember(layer, prefs.useFahrenheit, prefs.windUnit) {
        if (isPrecipitation) return@remember RAIN_NAMES
        val every = if (ramp.values.size > 8) 2 else 1
        ramp.values.mapIndexedNotNull { i, value ->
            if (i % every == 0) legendLabel(layer, value, prefs) to 1f - i.toFloat() / ramp.values.lastIndex else null
        }
    }
    val barHeight = when {
        isPrecipitation -> 120.dp
        labels.size <= 4 -> 36.dp * (labels.size - 1)
        else -> 18.dp * (labels.size - 1)
    }
    val legendFill = if (LocalAccessibilityStyle.current.reduceTransparency) Color(0xFF0E1924) else Color(0xD60E1924)
    Column(
        modifier = modifier
            .width(IntrinsicSize.Max)
            .drawBehind { drawSteppedPanel(legendFill, 12.dp.toPx(), cellPx.toFloat()) }
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Text(
            legendTitle(layer, prefs),
            style = typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
            maxLines = 1,
            softWrap = false
        )
        Spacer(
            Modifier.padding(vertical = 7.dp).fillMaxWidth().height(1.dp).background(PixelWeatherPalette.Divider)
        )
        if (showsSnow && isPrecipitation) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PixelTinyIcon(type = "drop_blue", modifier = Modifier.size(14.dp).semantics { contentDescription = "Rain" })
                PixelTinyIcon(type = "snow", modifier = Modifier.size(14.dp).semantics { contentDescription = "Snow" })
            }
            Spacer(Modifier.height(4.dp))
        }
        Row(Modifier.padding(vertical = 5.dp)) {
            LegendBar(ramp, hidden, barHeight, cellPx, Modifier.width(if (showsSnow && isPrecipitation) 14.dp else 8.dp))
            if (showsSnow && isPrecipitation) {
                Spacer(Modifier.width(4.dp))
                LegendBar(MapRamps.snowMm, hidden, barHeight, cellPx, Modifier.width(14.dp))
            }
            Spacer(Modifier.width(8.dp))
            Layout(
                content = {
                    labels.forEach {
                        Text(it.first, style = typography.caption.copy(color = PixelWeatherPalette.TextMuted), maxLines = 1)
                    }
                },
                measurePolicy = remember(labels) { ScaleLabels(labels.map { it.second }) },
                modifier = Modifier.height(barHeight)
            )
        }
    }
}

/** Each name sits level with its own colour. */
private class ScaleLabels(private val fractions: List<Float>) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val placeables = measurables.map { it.measure(Constraints()) }
        return layout(placeables.maxOfOrNull { it.width } ?: 0, constraints.maxHeight) {
            placeables.forEachIndexed { i, it ->
                it.place(0, (fractions[i] * constraints.maxHeight).roundToInt() - it.height / 2)
            }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
}

@Composable
private fun LegendBar(ramp: MapRamp, hiddenStops: Int, height: Dp, cellPx: Int, modifier: Modifier) {
    val steps = remember(ramp) { ramp.mapSteps().drop(hiddenStops * ramp.stepsPerStop) }
    Box(
        modifier
            .height(height)
            .drawBehind {
                val cell = cellPx.toFloat()
                val rows = floor(size.height / cell).toInt()
                val columns = floor(size.width / cell).toInt()
                for (r in 0 until rows) {
                    val at = (1f - (r + 0.5f) / rows) * steps.size
                    drawRect(Color(steps[at.toInt().coerceIn(0, steps.lastIndex)]), Offset(0f, r * cell), Size(columns * cell, cell))
                }
            }
    )
}

/** Rounded rectangle whose corners step on the pixel grid. */
internal fun DrawScope.drawSteppedPanel(color: Color, radius: Float, cell: Float) {
    val rows = (size.height / cell).roundToInt()
    val r = min(radius / cell, rows / 2f)
    var straightFrom = -1
    for (row in 0 until rows) {
        // Distance of the row's middle into the corner circle, from either end
        val dy = r - min(row + 0.5f, rows - row - 0.5f)
        val inset = if (dy > 0f) (r - sqrt((r * r - dy * dy).coerceAtLeast(0f))).roundToInt() else 0
        if (inset == 0) {
            if (straightFrom < 0) straightFrom = row
            if (row < rows - 1) continue
        }
        if (straightFrom >= 0) {
            val end = if (inset == 0) row + 1 else row
            drawRect(color, Offset(0f, straightFrom * cell), Size(size.width, (end - straightFrom) * cell))
            straightFrom = -1
        }
        if (inset > 0) drawRect(color, Offset(inset * cell, row * cell), Size(size.width - 2 * inset * cell, cell))
    }
}

/** Under the legend at all times: leads to everyone whose data the map shows. */
@Composable
internal fun MapDataLink(cellPx: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val plate = if (LocalAccessibilityStyle.current.reduceTransparency) Color(0xFF0E1924) else Color(0x9E0E1924)
    Text(
        text = "Map Data",
        style = PixelTheme.typography.caption.copy(
            color = Color(0xC8DDE7F2),
            fontSize = PixelTheme.typography.caption.fontSize * 0.9f,
            textDecoration = TextDecoration.Underline,
            shadow = Shadow(Color(0xFF0A121B), Offset(0f, 2f), 3f)
        ),
        maxLines = 1,
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Show data sources",
                onClick = onClick
            )
            .padding(top = 5.dp, bottom = 5.dp)
            .drawBehind { drawSteppedPanel(plate, 6.dp.toPx(), cellPx.toFloat()) }
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

/**
 * The credit the map's licences ask for, in full. The OpenStreetMap guidelines let it go after five
 * seconds as long as [MapDataLink] stays.
 */
@Composable
internal fun MapAttribution(cellPx: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val plate = if (LocalAccessibilityStyle.current.reduceTransparency) Color(0xFF0E1924) else Color(0x9E0E1924)
    Text(
        text = "OpenFreeMap © OpenMapTiles  Data from OpenStreetMap · Open-Meteo",
        style = PixelTheme.typography.caption.copy(
            color = Color(0xC8DDE7F2),
            fontSize = PixelTheme.typography.caption.fontSize * 0.76f,
            shadow = Shadow(Color(0xFF0A121B), Offset(0f, 2f), 3f)
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Show data sources",
                onClick = onClick
            )
            .padding(top = 4.dp)
            .drawBehind { drawSteppedPanel(plate, 6.dp.toPx(), cellPx.toFloat()) }
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
internal fun LayerMenu(selected: WeatherMapLayer, onSelect: (WeatherMapLayer) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 8.dp)) {
        WeatherMapLayer.entries.forEach { layer ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton
                    ) { onSelect(layer) }
                    .semantics { this.selected = layer == selected }
                    .padding(horizontal = 14.dp)
            ) {
                Box(Modifier.size(22.dp)) {
                    if (layer == selected) PixelTinyIcon(type = "check", modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(6.dp))
                PixelTinyIcon(type = layer.icon, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(layer.title, style = PixelTheme.typography.body.copy(color = PixelWeatherPalette.TextPrimary), maxLines = 1)
            }
        }
    }
}

/**
 * Play button, date, the choice of span where [hasSpans], and the bar. Without that choice its
 * place tells the time that is shown.
 */
@Composable
internal fun ControlPanelScope.MapTimeline(
    state: WeatherMapState,
    zone: ZoneId,
    isPlaying: Boolean,
    hasSpans: Boolean,
    onPlayingChange: (Boolean) -> Unit,
    onSpanChange: (MapSpan) -> Unit,
    onScrub: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val typography = PixelTheme.typography
    val moment by remember(state, zone) {
        derivedStateOf { if (abs(state.hourOffset) < 0.01f) "Now" else scrubLabel(localTime(state.timeSec, zone)) }
    }
    val date by remember(state, zone) { derivedStateOf { dateLabel(localTime(state.timeSec, zone)) } }
    Column(modifier.padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ControlPanelButton(
                onClick = { onPlayingChange(!isPlaying) },
                size = 40.dp,
                modifier = Modifier.semantics { contentDescription = if (isPlaying) "Pause forecast" else "Play forecast" }
            ) {
                PixelTinyIcon(type = if (isPlaying) "pause" else "play", modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(state.layer.timelineTitle(), style = typography.body.copy(color = PixelWeatherPalette.TextPrimary), maxLines = 1)
                TimelineSubtitle(state.status, state.isBasemapMissing, date, zone)
            }
            Spacer(Modifier.width(8.dp))
            if (hasSpans) {
                PixelLiquidGlassSegmentedPill(
                    selectedIndex = state.span.ordinal,
                    onSelect = { onSpanChange(MapSpan.entries[it]) },
                    itemCount = MapSpan.entries.size,
                    height = 32.dp,
                    modifier = Modifier.width(100.dp),
                    itemLabel = { if (it == 0) "Next hour" else "Next 12 hours" }
                ) { index, isSelected ->
                    Text(
                        MapSpan.entries[index].title,
                        style = typography.caption.copy(color = if (isSelected) Color.White else PixelWeatherPalette.TextMuted),
                        maxLines = 1
                    )
                }
            } else {
                Text(moment, style = typography.sectionLabel.copy(color = PixelWeatherPalette.TextPrimary), maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        TimelineBar(state, zone, moment, onScrub)
    }
}

@Composable
private fun TimelineSubtitle(status: MapDataStatus, isBasemapMissing: Boolean, date: String, zone: ZoneId) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (status is MapDataStatus.RateLimited) {
        LaunchedEffect(status) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val (text, isWarning) = when (status) {
        MapDataStatus.Loading -> "Loading forecast…" to false
        MapDataStatus.Ready -> if (isBasemapMissing) "Map tiles unavailable" to true else date to false
        MapDataStatus.Partial -> "No data in hatched areas" to true
        is MapDataStatus.Offline ->
            (if (status.savedAtMs > 0) "Offline · saved ${clockLabel(status.savedAtMs, zone)}" else "Offline · no saved forecast") to true
        is MapDataStatus.RateLimited -> {
            val seconds = ((status.retryAtMs - now) / 1000).coerceAtLeast(0)
            "Data limit · ${if (seconds < 120) "$seconds s" else "${seconds / 60} min"} left" to true
        }
        MapDataStatus.Failed -> "Forecast unavailable" to true
    }
    Text(
        text,
        style = PixelTheme.typography.caption.copy(color = if (isWarning) Color(0xFFFFDE8A) else PixelWeatherPalette.TextMuted),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun TimelineBar(state: WeatherMapState, zone: ZoneId, label: String, onScrub: (Float) -> Unit) {
    val typography = PixelTheme.typography
    val span = state.span
    val ticks = remember(zone, span, floor(state.nowSec / 60).toLong()) { timelineTicks(state.nowSec, zone, span) }
    val currentScrub by rememberUpdatedState(onScrub)
    val hours = -span.pastHours..span.aheadHours
    Column(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Forecast time"
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(state.hourOffset, hours, ticks.size)
                setProgress {
                    onScrub(it.coerceIn(hours))
                    true
                }
            }
            .pointerInput(span) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    currentScrub(span.hourAt(down.position.x / size.width))
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        currentScrub(span.hourAt(change.position.x / size.width))
                    }
                }
            }
    ) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                // Own render node: it moves on with every frame of the playback
                .graphicsLayer {}
                .drawBehind {
                    val cell = state.cellPx.toFloat()
                    fun snap(x: Float) = (x / cell).roundToInt() * cell
                    val bar = snap(6.dp.toPx())
                    val top = snap((size.height - bar) / 2)
                    val end = snap(size.width)
                    val shown = snap(size.width * span.fraction(state.hourOffset))
                    // Its ends step in by one cell, like every other round shape on the map
                    fun fill(color: Color, from: Float, to: Float) {
                        val left = maxOf(from, cell)
                        val right = minOf(to, end - cell)
                        if (right > left) drawRect(color, Offset(left, top), Size(right - left, bar))
                        if (from <= 0f && to > 0f) drawRect(color, Offset(0f, top + cell), Size(cell, bar - 2 * cell))
                        if (to >= end) drawRect(color, Offset(end - cell, top + cell), Size(cell, bar - 2 * cell))
                    }
                    fill(Color(0x52FFFFFF), shown, end)
                    fill(Color(0xFFF6FAFF), 0f, shown)
                    ticks.forEach { tick ->
                        val x = snap(size.width * span.fraction(tick.offset))
                        if (x > 2 * cell && x < end - 2 * cell) {
                            drawRect(if (x < shown) Color(0x59203040) else Color(0x73FFFFFF), Offset(x, top), Size(cell, bar))
                        }
                    }
                }
        )
        Box(Modifier.fillMaxWidth().height(16.dp)) {
            TickLabel("Now", span.fraction(0f), PixelWeatherPalette.TextPrimary)
            ticks.forEach { tick ->
                if (tick.label != null) TickLabel(tick.label, span.fraction(tick.offset), typography.caption.color)
            }
        }
    }
}

/** Name that begins at its place along the bar. Left out where the bar ends too soon for it. */
@Composable
private fun TickLabel(text: String, fraction: Float, color: Color) {
    Text(
        text,
        style = PixelTheme.typography.caption.copy(color = color),
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints())
            layout(constraints.maxWidth, placeable.height) {
                val x = (constraints.maxWidth * fraction).roundToInt()
                if (x + placeable.width <= constraints.maxWidth + 2.dp.roundToPx()) placeable.place(x, 0)
            }
        }
    )
}

@Composable
internal fun ControlPanelScope.MapLocationsSheet(
    state: WeatherMapState,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    onSelect: (SavedLocation) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val typography = PixelTheme.typography
    Column(modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelTinyIcon(type = state.layer.icon, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(state.layer.title, style = typography.body.copy(color = PixelWeatherPalette.TextPrimary))
                Text("Your Locations", style = typography.caption)
            }
            PanelCloseButton("Close locations", onClose)
        }
        Spacer(Modifier.height(8.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())
        ) {
            locations.forEach { location ->
                val reading by remember(location, snapshots[location.id], prefs) {
                    derivedStateOf {
                        readingFor(state.layer, state.places[location.id], snapshots[location.id], state.hourOffset, state.timeSec, prefs)
                    }
                }
                val isSelected = state.selectedId == location.id
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawSteppedPanel(if (isSelected) Color(0x38BFD8F0) else Color(0x1CBFD8F0), 14.dp.toPx(), state.cellPx.toFloat())
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(location) }
                        .semantics { selected = isSelected }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            location.mapName,
                            style = typography.body.copy(color = PixelWeatherPalette.TextPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(reading.description, style = typography.caption, maxLines = 1)
                    }
                    Text(reading.value, style = typography.metricValueLarge)
                }
            }
        }
    }
}

@Composable
internal fun ControlPanelScope.MapSourcesSheet(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val typography = PixelTheme.typography
    val uriHandler = LocalUriHandler.current
    Column(modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Map Data",
                style = typography.body.copy(color = PixelWeatherPalette.TextPrimary),
                modifier = Modifier.weight(1f)
            )
            PanelCloseButton("Close map data", onClose)
        }
        Text(
            "Weather layers are a model forecast, not radar: hourly, or every 15 minutes where 1h is offered. Colours between forecast points are interpolated. " +
                "Hatched areas have no data.",
            style = typography.caption
        )
        Spacer(Modifier.height(10.dp))
        listOf(
            Triple("Open-Meteo", "Forecast and air quality (CAMS)", "https://open-meteo.com/"),
            Triple("OpenFreeMap", "Map tiles", "https://openfreemap.org"),
            Triple("© OpenMapTiles", "Tile schema", "https://www.openmaptiles.org/"),
            Triple("© OpenStreetMap contributors", "Map data", "https://www.openstreetmap.org/copyright")
        ).forEach { (name, role, url) ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Open website"
                    ) { runCatching { uriHandler.openUri(url) } }
                    .padding(vertical = 7.dp)
            ) {
                Text(name, style = typography.sectionLabel.copy(color = PixelWeatherPalette.RainBlue))
                Text(role, style = typography.caption)
            }
        }
    }
}
