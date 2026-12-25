package com.pixelweather.app.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.MapRamps
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherMapLayer
import com.pixelweather.core.model.WeatherSnapshot
import com.pixelweather.core.model.WebMercator
import com.pixelweather.core.shaders.MapUpscaler
import com.pixelweather.core.shaders.WeatherMapShader
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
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
    onSelect: (SavedLocation) -> Unit,
    modifier: Modifier = Modifier
) {
    val shader = remember { WeatherMapShader() }
    val upscaler = remember { MapUpscaler() }
    val cellLayer = rememberGraphicsLayer()
    val streaks = remember { WindStreaks() }
    var streakFrame by remember { mutableLongStateOf(0L) }
    val isWindShown by remember { derivedStateOf { state.layer == WeatherMapLayer.WIND && state.field?.layer == WeatherMapLayer.WIND } }

    if (isWindShown) {
        LaunchedEffect(streaks) { animateStreaks(state, streaks) { streakFrame = it } }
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
                .graphicsLayer {
                    val frame = state.frame() ?: return@graphicsLayer
                    renderEffect = upscaler.effect(frame.firstCellCorner(), frame.cellPx)
                    clip = true
                }
                .drawBehind {
                    val frame = state.frame() ?: return@drawBehind
                    val corner = frame.firstCellCorner()
                    val cells = IntSize(
                        ceil((size.width - corner.x) / frame.cellPx).toInt(),
                        ceil((size.height - corner.y) / frame.cellPx).toInt()
                    )
                    cellLayer.record(size = cells) {
                        drawGround(frame.inCells(corner), state.plate, state.field, state.layer, state.timeSec, shader)
                    }
                    drawLayer(cellLayer)
                }
        )
        if (isWindShown) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        @Suppress("UNUSED_EXPRESSION")
                        streakFrame
                        val frame = state.frame() ?: return@drawBehind
                        drawIntoCanvas { streaks.draw(it.nativeCanvas, frame.plate, frame.originX, frame.originY, frame.cellPx) }
                    }
            )
        }
        Spacer(Modifier.fillMaxSize().drawBehind { drawLabels(state.frame(), state.plate) })
        for (location in locations) {
            key(location.id) {
                val isSelected = state.selectedId == location.id
                MapPin(state, location, snapshots[location.id], prefs, isSelected, onClick = { onSelect(location) })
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

/** Screen position of the first cell that shows, up to one cell above and left of the corner. */
private fun MapFrame.firstCellCorner(): Offset =
    Offset(originX - ceil(originX / cellPx) * cellPx, originY - ceil(originY / cellPx) * cellPx)

/** The same ground at one pixel per cell, counted from the cell at [corner]. */
private fun MapFrame.inCells(corner: Offset): MapFrame = MapFrame(
    plate,
    ((originX - corner.x) / cellPx).roundToInt().toFloat(),
    ((originY - corner.y) / cellPx).roundToInt().toFloat(),
    1f
)

internal fun DrawScope.drawGround(
    frame: MapFrame?,
    plate: MapPlate?,
    field: MapField?,
    layer: WeatherMapLayer,
    timeSec: Double,
    shader: WeatherMapShader
) {
    val slice = if (frame != null && field?.layer == layer) field.slice(timeSec, frame.plate) else null
    with(shader) {
        drawMap(
            plate = plate?.bitmap,
            origin = Offset(frame?.originX ?: 0f, frame?.originY ?: 0f),
            cellPx = frame?.cellPx ?: 1f,
            field = slice,
            palette = paletteOf(layer)
        )
    }
}

internal fun DrawScope.drawLabels(frame: MapFrame?, plate: MapPlate?) {
    if (frame == null || plate == null) return
    drawIntoCanvas { canvas ->
        for (label in plate.labels) {
            val x = floor(frame.x(label.x))
            val y = floor(frame.y(label.place.y))
            val bitmap = label.art.bitmap
            val left = x + label.dx
            val top = y + label.dy
            if (left > size.width || top > size.height || left + bitmap.width < 0 || top + bitmap.height < 0) continue
            if (label.place.kind != PlaceKind.COUNTRY && label.place.kind != PlaceKind.STATE) {
                val dot = label.art.dot.toFloat()
                val corner = Offset(x - 1.5f * dot, y - 1.5f * dot)
                drawRect(LabelOutline, corner - Offset(dot, dot), Size(5 * dot, 5 * dot))
                drawRect(LabelInk, corner, Size(3 * dot, 3 * dot))
                if (label.place.rank <= 10) drawRect(LabelOutline, corner + Offset(dot, dot), Size(dot, dot))
            }
            canvas.nativeCanvas.drawBitmap(bitmap, left, top, null)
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
    onClick: () -> Unit
) {
    val reading by remember(state, location, snapshot, prefs) {
        derivedStateOf {
            readingFor(state.layer, state.places[location.id], snapshot, state.hourOffset, state.timeSec, prefs)
        }
    }
    val worldX = remember(location.longitude) { WebMercator.x(location.longitude) }
    val worldY = remember(location.latitude) { WebMercator.y(location.latitude) }
    val bubble = if (isSelected) 70.dp else 42.dp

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
                        placeable.place(
                            x.roundToInt() - placeable.width / 2,
                            (y - pinPoint((bubble + PIN_STEM).toPx(), state.cellPx)).roundToInt()
                        )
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

private val PIN_STEM = 14.dp
/** Distance from the top of a pin to the spot it marks. */
private fun pinPoint(height: Float, cellPx: Int): Float = (floor(height / cellPx) - 3f) * cellPx

private val PinShadow = Shadow(color = LabelOutline, offset = Offset(0f, 3f), blurRadius = 3f)

/** Round bubble with a tail and a dot marking the exact spot, all on map cells. */
@Composable
internal fun PinBubble(layer: WeatherMapLayer, reading: PlaceReading, isSelected: Boolean, diameter: Dp, cellPx: Int) {
    val typography = PixelTheme.typography
    val fill = remember(layer, reading.number) { bubbleColor(layer, reading.number) }
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .size(width = diameter, height = diameter + PIN_STEM)
            .drawBehind { drawBubble(fill, isSelected, diameter.toPx(), cellPx.toFloat()) }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.size(diameter)
        ) {
            val small = typography.caption.copy(
                color = LabelInk.copy(alpha = 0.78f),
                fontSize = typography.caption.fontSize * 0.82f,
                lineHeight = typography.caption.lineHeight * 0.75f
            )
            if (isSelected && reading.above.isNotEmpty()) Text(reading.above, style = small, maxLines = 1)
            Text(
                text = reading.value,
                style = (if (isSelected) typography.metricValueLarge else typography.metricValue).let {
                    it.copy(color = LabelInk, lineHeight = it.lineHeight * 0.86f)
                },
                maxLines = 1,
                softWrap = false
            )
            if (isSelected && reading.unit.isNotEmpty()) Text(reading.unit, style = small, maxLines = 1, softWrap = false)
        }
    }
}

private fun bubbleColor(layer: WeatherMapLayer, number: Float): Color {
    val neutral = Color(0xFF1C2B39)
    if (number.isNaN() || (layer == WeatherMapLayer.PRECIPITATION && number < 0.05f)) return neutral
    val steps = MapRamps.of(layer).steps(64)
    val at = steps[(MapRamps.of(layer).position(number) * 63).roundToInt()]
    // Kept dark enough for white figures
    fun mix(c: Float, n: Float) = c * 0.62f + n * 0.38f * 0.6f
    val c = Color(at)
    return Color(mix(c.red, neutral.red), mix(c.green, neutral.green), mix(c.blue, neutral.blue))
}

private fun DrawScope.drawBubble(fill: Color, isSelected: Boolean, diameter: Float, cell: Float) {
    val cells = (diameter / cell).roundToInt()
    val radius = cells / 2f
    val left = floor((size.width - cells * cell) / 2)
    val ring = if (isSelected) LabelInk else LabelInk.copy(alpha = 0.72f)

    fun row(y: Int, r: Float): Int {
        val dy = y + 0.5f - radius
        return sqrt((r * r - dy * dy).coerceAtLeast(0f)).roundToInt()
    }
    for (y in 0 until cells) {
        val half = row(y, radius)
        if (half > 0) drawRect(ring, Offset(left + (radius - half) * cell, y * cell), Size(2 * half * cell, cell))
    }
    val ringCells = if (isSelected) 2f else 1f
    for (y in 0 until cells) {
        val dy = abs(y + 0.5f - radius)
        val half = if (dy < radius - ringCells) row(y, radius - ringCells) else 0
        if (half > 0) drawRect(fill, Offset(left + (radius - half) * cell, y * cell), Size(2 * half * cell, cell))
    }
    val middle = left + radius * cell
    val tail = if (isSelected) 3 else 2
    for (k in 0 until tail) {
        val half = tail - k
        drawRect(ring, Offset(middle - half * cell, (cells + k) * cell - cell), Size(2 * half * cell, cell))
    }
    val dot = pinPoint(size.height, cell.toInt())
    drawRect(LabelOutline, Offset(middle - 3 * cell, dot - 2 * cell), Size(6 * cell, 4 * cell))
    drawRect(LabelInk, Offset(middle - 2 * cell, dot - 2 * cell), Size(4 * cell, 4 * cell))
}
