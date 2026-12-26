package com.sparkweather.app.map

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.app.titleRes
import com.sparkweather.core.data.GridStatus
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.PointSeries
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.WebMercator
import com.sparkweather.core.shaders.CardWeatherBounds
import com.sparkweather.core.shaders.LocalWeatherCardRegistry
import com.sparkweather.core.shaders.WeatherMapShader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.round
import kotlin.random.Random

/** What a card shows, whatever the hour: while it is the same, a new picture takes the place of the old one. */
internal data class CardView(
    val locationId: String,
    val latitude: Double,
    val longitude: Double,
    val layer: WeatherMapLayer,
    val size: IntSize,
    val cellPx: Int
)

internal data class CardKey(val view: CardView, val hour: Long, val language: String, val hasWaves: Boolean)

internal fun cardKey(
    location: SavedLocation,
    layer: WeatherMapLayer,
    size: IntSize,
    cellPx: Int,
    snapshot: WeatherSnapshot?,
    language: String,
    nowMs: Long
) = CardKey(
    CardView(location.id, location.latitude, location.longitude, layer, size, cellPx),
    hour = nowMs / 3_600_000L,
    language = language,
    hasWaves = snapshot.isCoastal
)

private class CardPicture(val image: ImageBitmap, val series: PointSeries?, val hour: Long, val isFinal: Boolean)

private val pictures = LruCache<CardKey, CardPicture>(6)

/**
 * Still weather map around [location] at the current hour, for use inside scrolling screens. It is
 * rendered once per place, layer and hour into a bitmap; after that it costs one image draw.
 *
 * The caller sets the size through [modifier]. [onClick] should open the full map on [layer].
 * Shows a quiet notice instead of the picture while loading or when there is no data.
 */
@Composable
internal fun WeatherMapCard(
    location: SavedLocation,
    layer: WeatherMapLayer,
    prefs: AppPreferences,
    onClick: (MapOrigin) -> Unit,
    modifier: Modifier = Modifier,
    snapshot: WeatherSnapshot? = null
) {
    val origin = remember { MapOrigin(16.dp) }
    val context = LocalContext.current
    val strings = rememberAppStrings()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val canvasLayer = rememberGraphicsLayer()
    val cellPx = mapCellPx(prefs.pixelSizePx)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val wave = currentWaveLabel(snapshot, prefs)
    val key = cardKey(location, layer, size, cellPx, snapshot, strings.locale.language, System.currentTimeMillis())
    // The one on screen stays until the next one is ready
    var picture by remember(key.view) { mutableStateOf(pictures.get(key)) }
    var noticeRes by remember(key.view) { mutableStateOf(R.string.map_loading) }

    LaunchedEffect(key) {
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        val assets = WeatherMapAssets.get(context)
        var made = pictures.get(key)
        if (made != null) picture = made
        while (made?.isFinal != true) {
            made = renderCard(assets, key, location, density, direction, canvasLayer)
            if (made != null) {
                picture = made
                pictures.put(key, made)
            } else {
                noticeRes = R.string.map_unavailable
                // Weather of an earlier hour must not pass for that of now
                if (picture?.hour != key.hour) picture = null
            }
            if (made?.isFinal != true) delay(60_000L)
        }
    }

    val now = System.currentTimeMillis() / 1000.0
    val reading = readingFor(layer, picture?.series, snapshot, 0f, now, prefs, strings)
    val mapName = location.mapName(strings)
    val layerName = stringResource(layer.titleRes())
    val cardCd = if (wave == null) {
        stringResource(R.string.map_card_cd, layerName, mapName, reading.description)
    } else {
        stringResource(R.string.map_card_waves_cd, layerName, mapName, reading.description, wave)
    }
    val weatherRegistry = LocalWeatherCardRegistry.current
    val cornerRadiusPx = with(density) { 16.dp.toPx() }
    val occlusionKey = remember { Any() }
    val occlusionBounds = remember { CardWeatherBounds(Rect.Zero, cornerRadiusPx, collidesWithWeather = false) }
    DisposableEffect(weatherRegistry, occlusionKey, cornerRadiusPx) {
        occlusionBounds.cornerRadiusPx = cornerRadiusPx
        occlusionBounds.collidesWithWeather = false
        weatherRegistry?.register(occlusionKey, occlusionBounds)
        onDispose { weatherRegistry?.unregister(occlusionKey, occlusionBounds) }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = origin.follow(modifier)
            .onGloballyPositioned { coords ->
                occlusionBounds.rectInRoot = Rect(
                    coords.positionInRoot(),
                    Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                )
            }
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF17232F))
            .onSizeChanged { size = it }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick(origin) }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = cardCd
                onClick {
                    onClick(origin)
                    true
                }
            }
    ) {
        val shown = picture
        if (shown == null) {
            Text(stringResource(noticeRes), style = PixelTheme.typography.caption)
        } else {
            Image(
                bitmap = shown.image,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxSize()
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                PinBubble(layer, reading, isSelected = false, diameter = 40.dp, cellPx = cellPx)
                Text(
                    mapName,
                    style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary)
                )
                if (wave != null) {
                    // Hangs below the name without a height of its own, or the pin would leave its place
                    MapWaveBadge(wave, cellPx, Modifier.layout { measurable, constraints ->
                        val badge = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                        layout(badge.width, 0) { badge.place(0, 0) }
                    })
                }
            }
        }
    }
}

/** Null when neither a map nor a forecast could be had. Not final means worth trying again. */
private suspend fun renderCard(
    assets: WeatherMapAssets,
    key: CardKey,
    location: SavedLocation,
    density: Density,
    direction: LayoutDirection,
    layer: GraphicsLayer
): CardPicture? = coroutineScope {
    val camera = MapCamera(WebMercator.x(key.view.longitude), WebMercator.y(key.view.latitude), REGIONAL_MAP_ZOOM)
    val width = key.view.size.width.toFloat()
    val height = key.view.size.height.toFloat()
    // The full map's own points, so opening it asks only for what lies around the card
    val window = gridWindow(camera, width, height, density.density)
    val source = key.view.layer.source
    val status = async { assets.grids.refresh(source, window, listOf(location)) }

    val geometry = PlateGeometry.around(camera, width, height, density.density, key.view.cellPx, 0.02f)
    val pin = listOf(PinSpace(camera.x, camera.y, location.name, key.hasWaves))
    var plate = assets.renderer.render(geometry, key.view.cellPx, density.density, pin)
    if (plate.missing.isNotEmpty()) {
        plate.missing.map { async { assets.tiles.load(it) } }.awaitAll()
        plate = assets.renderer.render(geometry, key.view.cellPx, density.density, pin)
    }

    val isForecastComplete = status.await() == GridStatus.Complete
    val grid = assets.grids.cached(source, window)
    if (!grid.covers) return@coroutineScope null
    val field = MapField.build(key.view.layer, grid)
    val series = assets.grids.cachedPlaces(source, listOf(location))[location.id]
    val now = System.currentTimeMillis() / 1000.0

    val scale = pixelsPerWorld(camera.zoom, density.density)
    val frame = MapFrame(
        geometry,
        round((geometry.left - camera.x) * scale + width / 2).toFloat(),
        round((geometry.top - camera.y) * scale + height / 2).toFloat(),
        key.view.cellPx.toFloat()
    )
    val streaks = if (key.view.layer != WeatherMapLayer.WIND) null else withContext(Dispatchers.Default) {
        WindStreaks(Random(7)).apply {
            val wind = WindMoment(grid)
            if (wind.moveTo(now)) {
                repeat(45) {
                    advance(
                        seconds = 0.05f,
                        wind = wind,
                        cells = geometry.cellsPerWorld,
                        cellsPerDp = density.density / key.view.cellPx,
                        left = camera.x - width / 2 / scale,
                        top = camera.y - height / 2 / scale,
                        right = camera.x + width / 2 / scale,
                        bottom = camera.y + height / 2 / scale
                    )
                }
            }
        }
    }
    val shader = WeatherMapShader()
    layer.record(density, direction, key.view.size) {
        drawGround(frame, plate, field, key.view.layer, now, shader, strength = 1f)
        streaks?.let { drawIntoCanvas { canvas -> it.draw(canvas.nativeCanvas, geometry, frame.originX, frame.originY, frame.cellPx) } }
        drawLabels(frame, plate.labels)
    }
    CardPicture(layer.toImageBitmap(), series, key.hour, isForecastComplete && plate.missing.isEmpty())
}
