package com.sparkweather.app.map

import android.graphics.Paint
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherIcon
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.MapRamps
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.WebMercator
import com.sparkweather.core.shaders.LightLevel
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.LocalHdrLight
import com.sparkweather.core.shaders.MAP_ANCHOR_WRAP
import com.sparkweather.core.shaders.MapEffects
import com.sparkweather.core.shaders.MapFlash
import com.sparkweather.core.shaders.WeatherMapShader
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The map itself, recorded into [recording] so glass controls can refract it. Nothing here
 * recomposes while the map moves: camera, time and streaks are only read while drawing or placing.
 */
@Composable
internal fun WeatherMapSurface(
    state: WeatherMapState,
    motion: MapMotion,
    recording: GraphicsLayer,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    prefs: AppPreferences,
    morph: MapMorph,
    onSelect: (SavedLocation) -> Unit,
    modifier: Modifier = Modifier
) {
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val shader = remember { WeatherMapShader() }
    val streaks = remember { WindStreaks() }
    var streakFrame by remember { mutableLongStateOf(0L) }
    val isWindShown by remember { derivedStateOf {
        state.layer == WeatherMapLayer.WIND && state.field?.layer == WeatherMapLayer.WIND && state.weatherStrength > 0.5f
    } }

    // Streaks exist only by moving, so Reduce Motion leaves the colour field and the figures
    if (isWindShown && !LocalAccessibilityStyle.current.reduceMotion) {
        LaunchedEffect(streaks) { animateStreaks(state, streaks) { streakFrame = it } }
    }

    // Snow twinkles and storms flash by the clock, playing or paused. Neither with Reduce Motion,
    // and a forecast with no snow and no thunder never starts this
    val live = remember(state) { MapLiveEffects() }
    var liveFrame by remember { mutableLongStateOf(0L) }
    val hdr = LocalHdrLight.current
    val isLive by remember(state) { derivedStateOf {
        state.layer == WeatherMapLayer.PRECIPITATION && state.weatherStrength > 0f &&
            state.field?.let { it.layer == WeatherMapLayer.PRECIPITATION && (it.hasSnow || state.storms != null) } == true
    } }
    val hasStorms by remember(state) { derivedStateOf { state.storms != null } }
    if (isLive && !LocalAccessibilityStyle.current.reduceMotion) {
        LaunchedEffect(state, live) { animateWeather(state, live) { liveFrame = it } }
        // Room above white for the middle of a flash, where the display has any
        if (hasStorms) {
            DisposableEffect(hdr) {
                hdr.mapRequest = LightLevel.NIGHT_HEADROOM
                onDispose { hdr.mapRequest = 1f }
            }
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {}
            .onSizeChanged { state.viewport = it.toSize() }
            .pointerInput(state, motion) { mapGestures(state, motion) }
            .drawWithContent {
                recording.record { this@drawWithContent.drawContent() }
                drawLayer(recording)
            }
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                // Kept as a texture while wind streaks move over a still map; drawn directly while
                // panning or zooming so a pinch does not pay for a full-screen offscreen copy.
                .graphicsLayer {
                    compositingStrategy = if (isWindShown && !state.isMoving) {
                        CompositingStrategy.Offscreen
                    } else {
                        CompositingStrategy.Auto
                    }
                }
                .drawBehind {
                    @Suppress("UNUSED_EXPRESSION")
                    liveFrame
                    val frame = state.frame()
                    val effects = frame?.let {
                        live.on(it.plate, state.timeSec, state.storms, MapFlash.peakGain(hdr.mapHeadroom))
                    }
                    drawGround(
                        frame, state.plate, state.field, state.layer, state.timeSec, shader, state.weatherStrength, effects
                    )
                }
        )
        if (isWindShown) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    // Own render node: a streak step must not record the pins and labels again
                    .graphicsLayer { }
                    .drawBehind {
                        @Suppress("UNUSED_EXPRESSION")
                        streakFrame
                        val frame = state.frame() ?: return@drawBehind
                        drawIntoCanvas { streaks.draw(it.nativeCanvas, frame.plate, frame.originX, frame.originY, frame.cellPx) }
                    }
            )
        }
        // What the card and the full map both name stays put; the rest goes out before the rest comes in
        Spacer(
            Modifier.fillMaxSize().graphicsLayer {}.drawBehind {
                val frame = state.frame()
                val blend = state.labelBlend ?: return@drawBehind
                val t = morph.labels.value
                // The clock and status icons stay clear of names once the map lies under them
                val reserved = statusBar.toPx() * morph.box.value
                drawLabels(frame, blend.shared, reserved)
                drawLabels(frame, blend.onlyCard, reserved, 1f - 2f * t)
                drawLabels(frame, blend.onlyMap, reserved, 2f * t - 1f)
            }
        )
        for (location in locations) {
            key(location.id) {
                val isSelected = state.selectedId == location.id
                MapPin(state, location, snapshots[location.id], prefs, isSelected, morph, onClick = { onSelect(location) })
            }
        }
    }
}

private suspend fun animateStreaks(state: WeatherMapState, streaks: WindStreaks, onFrame: (Long) -> Unit) {
    var wind: WindMoment? = null
    var source: MapField? = null
    var last = withFrameNanos { it }
    while (true) {
        withFrameNanos { now ->
            val field = state.field ?: return@withFrameNanos
            val plate = state.plate?.geometry ?: return@withFrameNanos
            if (field.layer != WeatherMapLayer.WIND) return@withFrameNanos
            if (source !== field) {
                source = field
                wind = WindMoment(field.grid)
            }
            val moment = wind?.takeIf { it.moveTo(state.timeSec) } ?: return@withFrameNanos
            val halfX = state.viewport.width / 2 / state.pixelsPerWorld
            val halfY = state.viewport.height / 2 / state.pixelsPerWorld
            streaks.advance(
                seconds = ((now - last) / 1e9f).coerceIn(0f, 0.1f),
                wind = moment,
                cells = plate.cellsPerWorld,
                cellsPerDp = (plate.cellsPerWorld / state.pixelsPerWorld * state.pixelsPerDp).toFloat(),
                left = state.centerX - halfX,
                top = state.centerY - halfY,
                right = state.centerX + halfX,
                bottom = state.centerY + halfY
            )
            last = now
            onFrame(now)
        }
        // About 30 steps a second: cells are coarse, more would not look smoother
        delay(20L)
    }
}

private suspend fun animateWeather(state: WeatherMapState, live: MapLiveEffects, onFrame: (Long) -> Unit) {
    // Frames are timed from when the phone started; the clock that every map shares is this far ahead
    var ahead = Double.NaN
    try {
        while (true) {
            withFrameNanos { frame ->
                if (ahead.isNaN()) ahead = System.currentTimeMillis() / 1000.0 - frame / 1e9
                val halfX = state.viewport.width / 2 / state.pixelsPerWorld
                val halfY = state.viewport.height / 2 / state.pixelsPerWorld
                val changed = live.advance(
                    nowSec = frame / 1e9 + ahead,
                    forecastSec = state.timeSec,
                    storms = state.storms,
                    hasSnow = state.field?.hasSnow == true,
                    left = state.centerX - halfX,
                    top = state.centerY - halfY,
                    right = state.centerX + halfX,
                    bottom = state.centerY + halfY,
                    zoom = state.zoom
                )
                if (changed) onFrame(frame)
            }
            // Every frame while something flashes; otherwise often enough to catch the next one
            if (!live.isFlashing) delay(LIVE_IDLE_MS)
        }
    } finally {
        live.stop()
        onFrame(-1L)
    }
}

/** Between flashes the map is looked at this often: the first light of one comes within two frames. */
private const val LIVE_IDLE_MS = 24L

/** Without [effects] snowflakes are still and nothing flashes. */
internal fun DrawScope.drawGround(
    frame: MapFrame?,
    plate: MapPlate?,
    field: MapField?,
    layer: WeatherMapLayer,
    timeSec: Double,
    shader: WeatherMapShader,
    strength: Float,
    effects: MapEffects? = null
) {
    val slice = if (frame != null) field.sliceToDraw(layer, timeSec, frame.plate, strength) else null
    with(shader) {
        drawMap(
            plate = plate?.bitmap,
            origin = Offset(frame?.originX ?: 0f, frame?.originY ?: 0f),
            cellPx = frame?.cellPx ?: 1f,
            field = slice,
            palette = paletteOf(layer, strength),
            anchorX = frame?.plate?.let { Math.floorMod(it.firstCellX, MAP_ANCHOR_WRAP.toLong()).toFloat() } ?: 0f,
            anchorY = frame?.plate?.let { Math.floorMod(it.firstCellY, MAP_ANCHOR_WRAP.toLong()).toFloat() } ?: 0f,
            effects = effects
        )
    }
}

/** Labels never enter the top [reserved] px, where the clock and status icons are. */
internal fun DrawScope.drawLabels(frame: MapFrame?, labels: List<PlacedLabel>, reserved: Float = 0f, alpha: Float = 1f) {
    if (frame == null || alpha <= 0f) return
    val paint = if (alpha >= 1f) null else Paint().apply { this.alpha = (alpha * 255f).roundToInt() }
    val shown = alpha.coerceAtMost(1f)
    drawIntoCanvas { canvas ->
        for (label in labels) {
            val x = floor(frame.x(label.x))
            val y = floor(frame.y(label.place.y))
            val bitmap = label.art.bitmap
            val left = x + label.dx
            val top = y + label.dy
            if (left > size.width || top > size.height || left + bitmap.width < 0 || top < reserved - bitmap.height * 0.25f || top + bitmap.height < 0) continue
            if (label.place.kind != PlaceKind.COUNTRY && label.place.kind != PlaceKind.STATE) {
                val dot = label.art.dot.toFloat()
                val corner = Offset(x - 1.5f * dot, y - 1.5f * dot)
                drawRect(LabelOutline, corner - Offset(dot, dot), Size(5 * dot, 5 * dot), shown)
                drawRect(LabelInk, corner, Size(3 * dot, 3 * dot), shown)
                if (label.place.rank <= 10) drawRect(LabelOutline, corner + Offset(dot, dot), Size(dot, dot), shown)
            }
            canvas.nativeCanvas.drawBitmap(bitmap, left, top, paint)
        }
    }
}

private val LabelInk = Color(0xFFF6FAFF)
private val LabelOutline = Color(0xFF0A121B)

@Composable
private fun BoxScope.MapPin(
    state: WeatherMapState,
    location: SavedLocation,
    snapshot: WeatherSnapshot?,
    prefs: AppPreferences,
    isSelected: Boolean,
    morph: MapMorph,
    onClick: () -> Unit
) {
    val reading by remember(state, location, snapshot, prefs) {
        derivedStateOf {
            pinReadingFor(state.layer, state.places[location.id], snapshot, state.hourOffset, state.timeSec, prefs)
        }
    }
    val worldX = remember(location.longitude) { WebMercator.x(location.longitude) }
    val worldY = remember(location.latitude) { WebMercator.y(location.latitude) }
    val bubble = if (isSelected) 60.dp else 42.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .align(Alignment.TopStart)
            .zIndex(if (isSelected) 1f else 0f)
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                layout(0, 0) {
                    val frame = state.frame() ?: return@layout
                    val x = frame.x(WebMercator.nearestCopy(worldX, state.centerX))
                    val y = frame.y(worldY)
                    val isNear = x > -placeable.width && x < state.viewport.width + placeable.width &&
                        y > -placeable.height && y < state.viewport.height + placeable.height
                    if (isNear) {
                        // In its own render node, which moves without being recorded again
                        placeable.placeWithLayer(
                            x.roundToInt() - placeable.width / 2,
                            (y - pinPoint((bubble + pinStem(isSelected)).toPx(), state.cellPx)).roundToInt()
                        ) { alpha = morph.pin.value }
                    }
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "${location.mapName}, ${state.layer.title}: ${reading.description}"
                selected = isSelected
                onClick {
                    onClick()
                    true
                }
            }
    ) {
        PinBubble(state.layer, reading, isSelected, bubble, state.cellPx)
        Spacer(Modifier.height(2.dp))
        Text(text = location.mapName, style = PixelTheme.typography.caption.copy(color = LabelInk, shadow = PinShadow))
    }
}

private fun pinStem(isSelected: Boolean): Dp = if (isSelected) 20.dp else 14.dp
/** Distance from the top of a pin to the spot it marks. */
private fun pinPoint(height: Float, cellPx: Int): Float = (floor(height / cellPx) - 3f) * cellPx

internal val PinShadow = Shadow(color = LabelOutline, offset = Offset(0f, 3f), blurRadius = 3f)

/** Round bubble with a tail and a dot marking the exact spot, all on map cells. */
@Composable
internal fun PinBubble(layer: WeatherMapLayer, reading: PlaceReading, isSelected: Boolean, diameter: Dp, cellPx: Int) {
    val typography = PixelTheme.typography
    val fill = remember(layer, reading.number) { bubbleColor(layer, reading.number) }
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .size(width = diameter, height = diameter + pinStem(isSelected))
            .drawBehind { drawBubble(fill, if (layer == WeatherMapLayer.PRECIPITATION) LabelOutline else LabelInk, isSelected, diameter.toPx(), cellPx.toFloat()) }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            // The pixel font keeps its full height whatever the line height says, so lines overlap instead
            verticalArrangement = Arrangement.spacedBy(if (reading.icon == null) (-6).dp else 0.dp, Alignment.CenterVertically),
            modifier = Modifier.size(diameter)
        ) {
            val small = typography.caption.copy(
                color = LabelInk.copy(alpha = 0.78f),
                fontSize = typography.caption.fontSize * 0.74f,
                lineHeight = typography.caption.lineHeight * 0.6f
            )
            if (isSelected && reading.above.isNotEmpty()) Text(reading.above, style = small, maxLines = 1)
            Text(
                text = reading.value,
                style = (if (isSelected) typography.metricValueLarge else typography.metricValue).let {
                    it.copy(color = LabelInk, fontWeight = FontWeight.Bold, lineHeight = it.lineHeight * 0.8f)
                },
                maxLines = 1,
                softWrap = false
            )
            if (isSelected && reading.icon != null) PixelWeatherIcon(reading.icon, Modifier.size(24.dp))
            if (isSelected && reading.unit.isNotEmpty()) Text(reading.unit, style = small, maxLines = 1, softWrap = false)
        }
    }
}

/** The colour the map has for the value, held dark enough for white figures. */
private fun bubbleColor(layer: WeatherMapLayer, number: Float): Color {
    if (layer == WeatherMapLayer.PRECIPITATION) return PlaceFill
    if (number.isNaN()) return Color(0xFF1C2B39)
    val c = Color(MapRamps.of(layer).steps(64)[(MapRamps.of(layer).position(number) * 63).roundToInt()])
    val dim = minOf(1f, 0.44f / (0.30f * c.red + 0.59f * c.green + 0.11f * c.blue))
    return Color(c.red * dim, c.green * dim, c.blue * dim)
}

private fun DrawScope.drawBubble(fill: Color, ring: Color, isSelected: Boolean, diameter: Float, cell: Float) {
    val cells = (diameter / cell).roundToInt()
    val radius = cells / 2f
    val left = floor((size.width - cells * cell) / 2)
    val middle = left + radius * cell

    fun row(y: Int, r: Float): Int {
        val dy = y + 0.5f - radius
        return sqrt((r * r - dy * dy).coerceAtLeast(0f)).roundToInt()
    }
    for (y in 0 until cells) {
        val half = row(y, radius)
        if (half > 0) drawRect(ring, Offset(left + (radius - half) * cell, y * cell), Size(2 * half * cell, cell))
    }
    // The tail widens into the ring
    val tail = if (isSelected) TAIL else SMALL_TAIL
    tail.forEachIndexed { k, half ->
        drawRect(ring, Offset(middle - half * cell, (cells + k - 1) * cell), Size(2 * half * cell, cell))
    }
    val ringCells = if (isSelected) 2f else 1f
    for (y in 0 until cells) {
        val dy = abs(y + 0.5f - radius)
        val half = if (dy < radius - ringCells) row(y, radius - ringCells) else 0
        if (half > 0) drawRect(fill, Offset(left + (radius - half) * cell, y * cell), Size(2 * half * cell, cell))
    }
    // A round dot on the spot itself
    val dot = pinPoint(size.height, cell.toInt())
    val r = if (isSelected) 3 else 2
    fun round(color: Color, r: Int) {
        drawRect(color, Offset(middle - (r - 1) * cell, dot - r * cell), Size(2 * (r - 1) * cell, 2 * r * cell))
        drawRect(color, Offset(middle - r * cell, dot - (r - 1) * cell), Size(2 * r * cell, 2 * (r - 1) * cell))
    }
    round(if (ring == LabelInk) LabelOutline.copy(alpha = 0.45f) else LabelInk.copy(alpha = 0.45f), r + 1)
    round(ring, r)
}

/** Half widths of the tail's rows, in cells. */
private val TAIL = intArrayOf(6, 4, 2, 1)
private val SMALL_TAIL = intArrayOf(3, 2, 1)

/** Colour of a disc that shows how warm it is now rather than a value of the layer. */
private val PlaceFill = Color(0xFF5F7A93)

/** The filled disc of [PlaceDot], on whole cells and with a dark rim. */
internal fun DrawScope.drawPlaceDisc(cell: Float) {
    val cells = (size.width / cell).roundToInt()
    fun disc(color: Color, inset: Int) {
        val radius = cells / 2f - inset
        for (y in inset until cells - inset) {
            val dy = y + 0.5f - cells / 2f
            val half = sqrt((radius * radius - dy * dy).coerceAtLeast(0f)).roundToInt()
            if (half > 0) drawRect(color, Offset((cells / 2f - half) * cell, y * cell), Size(2 * half * cell, cell))
        }
    }
    disc(LabelOutline, 0)
    disc(PlaceFill, 1)
}
