package com.sunsetweather.app.map

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.sunsetweather.core.data.GridSource
import com.sunsetweather.core.data.GridStatus
import com.sunsetweather.core.data.GridWindow
import com.sunsetweather.core.data.MapTileSource
import com.sunsetweather.core.data.WeatherGridRepository
import com.sunsetweather.core.model.PointSeries
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.WeatherGrid
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.model.WebMercator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/** Process-wide caches shared by the full map and every card. */
internal class WeatherMapAssets private constructor(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val grids = WeatherGridRepository(context)
    val tiles = BasemapTiles(MapTileSource(context), scope)
    val labels = LabelPainter(context, context.resources.displayMetrics.density)
    val renderer = BasemapRenderer(tiles, labels)

    init {
        scope.launch { grids.pruneDisk() }
    }

    fun trim() {
        tiles.trim()
        grids.trimMemory()
    }

    companion object {
        @Volatile private var instance: WeatherMapAssets? = null

        fun get(context: Context): WeatherMapAssets = instance ?: synchronized(this) {
            instance ?: WeatherMapAssets(context.applicationContext).also { instance = it }
        }
    }
}

internal val WeatherMapLayer.source: GridSource
    get() = if (this == WeatherMapLayer.AIR_QUALITY) GridSource.AIR_QUALITY else GridSource.WEATHER

internal sealed interface MapDataStatus {
    data object Loading : MapDataStatus
    data object Ready : MapDataStatus
    /** Shown, but some places have no value from the source. */
    data object Partial : MapDataStatus
    data class Offline(val savedAtMs: Long) : MapDataStatus
    data class RateLimited(val retryAtMs: Long) : MapDataStatus
    data object Failed : MapDataStatus
}

/** Where the plate sits on the screen this frame. Everything on the map is positioned through it. */
internal class MapFrame(val plate: PlateGeometry, val originX: Float, val originY: Float, val cellPx: Float) {
    fun x(world: Double): Float = originX + ((world - plate.left) * plate.cellsPerWorld * cellPx).toFloat()
    fun y(world: Double): Float = originY + ((world - plate.top) * plate.cellsPerWorld * cellPx).toFloat()
}

@Stable
internal class WeatherMapState(
    private val assets: WeatherMapAssets,
    private val density: Float,
    val cellPx: Int,
    start: SavedLocation
) {
    var centerX by mutableDoubleStateOf(WebMercator.x(start.longitude))
        private set
    var centerY by mutableDoubleStateOf(WebMercator.y(start.latitude))
        private set
    var zoom by mutableDoubleStateOf(REGIONAL_MAP_ZOOM)
        private set
    var viewport by mutableStateOf(Size.Zero)
    /** While true the plate is only stretched, not redrawn for every zoom step. */
    var isMoving by mutableStateOf(false)

    var layer by mutableStateOf(WeatherMapLayer.PRECIPITATION)
    var selectedId by mutableStateOf(start.id)
    var hourOffset by mutableFloatStateOf(0f)
    var nowSec by mutableDoubleStateOf(System.currentTimeMillis() / 1000.0)

    var plate by mutableStateOf<MapPlate?>(null)
        private set
    var isBasemapMissing by mutableStateOf(false)
        private set
    var field by mutableStateOf<MapField?>(null)
        private set
    var places by mutableStateOf<Map<String, PointSeries>>(emptyMap())
        private set
    var status by mutableStateOf<MapDataStatus>(MapDataStatus.Loading)
        private set
    private var tileRevision by mutableIntStateOf(0)

    val timeSec: Double get() = nowSec + hourOffset * 3600.0
    val pixelsPerDp: Float get() = density
    val camera: MapCamera get() = MapCamera(centerX, centerY, zoom)
    val pixelsPerWorld: Double get() = pixelsPerWorld(zoom, density)

    fun moveTo(x: Double, y: Double, toZoom: Double) {
        zoom = toZoom.coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
        val halfHeight = viewport.height / 2 / pixelsPerWorld
        centerX = x
        centerY = if (halfHeight >= 0.5) 0.5 else y.coerceIn(halfHeight, 1.0 - halfHeight)
    }

    fun panBy(delta: Offset) {
        val scale = pixelsPerWorld
        moveTo(centerX - delta.x / scale, centerY - delta.y / scale, zoom)
    }

    /** Zooms so that the ground under [focus] (screen px) stays there. */
    fun zoomBy(levels: Double, focus: Offset) {
        val target = (zoom + levels).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
        val dx = focus.x - viewport.width / 2
        val dy = focus.y - viewport.height / 2
        val before = pixelsPerWorld
        val after = before * 2.0.pow(target - zoom)
        moveTo(centerX + dx / before - dx / after, centerY + dy / before - dy / after, target)
    }

    fun frame(): MapFrame? {
        val geometry = plate?.geometry ?: return null
        val scale = pixelsPerWorld
        val exact = scale / geometry.cellsPerWorld
        val isNative = abs(exact - cellPx) < 1e-3
        val cell = if (isNative) cellPx.toFloat() else exact.toFloat()
        // Whole screen pixels, or cells would come out uneven
        val x = floor((geometry.left - centerX) * scale + viewport.width / 2 + 0.5)
        val y = floor((geometry.top - centerY) * scale + viewport.height / 2 + 0.5)
        return MapFrame(geometry, x.toFloat(), y.toFloat(), cell)
    }

    /** Keeps the plate under the camera. Conflated: while one is drawn, only the newest view waits. */
    suspend fun maintainBasemap(pins: () -> List<PinSpace>): Unit = coroutineScope {
        data class View(val camera: MapCamera, val viewport: Size, val moving: Boolean, val revision: Int, val pins: List<PinSpace>)

        val pending = HashSet<TileKey>()
        var drawnRevision = -1
        var drawnPins: List<PinSpace> = emptyList()
        snapshotFlow { View(camera, viewport, isMoving, tileRevision, pins()) }.conflate().collect { view ->
            if (view.viewport.width <= 0f) return@collect
            val current = plate
            val isCurrent = current != null && view.revision == drawnRevision &&
                view.pins.map { it.name } == drawnPins.map { it.name } &&
                !needsNewPlate(current.geometry, view.camera, view.viewport, view.moving)
            if (isCurrent) return@collect
            val geometry = PlateGeometry.around(
                view.camera, view.viewport.width, view.viewport.height, density, cellPx, PLATE_MARGIN
            )
            val next = assets.renderer.render(geometry, cellPx, density, view.pins)
            plate = next
            drawnRevision = view.revision
            drawnPins = view.pins
            if (next.missing.isEmpty()) {
                isBasemapMissing = false
            } else {
                next.missing.filter(pending::add).forEach { key ->
                    launch {
                        val isNew = assets.tiles.peek(key) == null
                        if (assets.tiles.load(key) != null) {
                            pending.remove(key)
                            if (isNew) tileRevision++
                        } else {
                            isBasemapMissing = true
                            delay(TILE_RETRY_MS)
                            pending.remove(key)
                            tileRevision++
                        }
                    }
                }
            }
        }
    }

    private fun needsNewPlate(plate: PlateGeometry, camera: MapCamera, size: Size, moving: Boolean): Boolean {
        val stretch = 2.0.pow(camera.zoom - plate.zoom)
        if (stretch !in 0.72..1.45) return true
        if (!moving && abs(stretch - 1.0) > 1e-9) return true
        val scale = pixelsPerWorld(camera.zoom, density)
        val halfX = size.width * 0.58 / scale
        val halfY = size.height * 0.56 / scale
        return camera.x - halfX < plate.left || camera.x + halfX > plate.right ||
            (camera.y - halfY < plate.top && plate.top > 0) || (camera.y + halfY > plate.bottom && plate.bottom < 1)
    }

    /** Loads the forecast for what is on screen: cache first, then the network once the map rests. */
    suspend fun maintainForecast(locations: () -> List<SavedLocation>) {
        data class Need(val layer: WeatherMapLayer, val window: GridWindow, val places: List<SavedLocation>, val hour: Long)

        var held: GridWindow? = null
        snapshotFlow {
            if (viewport.width <= 0f) return@snapshotFlow null
            val exact = gridWindow(camera, viewport.width, viewport.height, density)
            val window = held?.takeIf { it.stillServes(exact) } ?: exact
            Need(layer, window, locations(), floor(nowSec / 3600).toLong())
        }.distinctUntilChanged().collectLatest { need ->
            if (need == null) return@collectLatest
            held = need.window
            val source = need.layer.source
            places = assets.grids.cachedPlaces(source, need.places)
            showCached(need.layer, need.window)
            if (field?.let { it.layer == need.layer && it.isComplete && it.grid.matches(need.window) } != true) {
                status = MapDataStatus.Loading
            }
            delay(SETTLE_MS)
            while (true) {
                val result = assets.grids.refresh(source, need.window, need.places)
                places = assets.grids.cachedPlaces(source, need.places)
                showCached(need.layer, need.window)
                val shown = field?.takeIf { it.layer == need.layer }
                status = when (result) {
                    GridStatus.Complete -> if (shown?.isComplete == false) MapDataStatus.Partial else MapDataStatus.Ready
                    GridStatus.Offline ->
                        MapDataStatus.Offline(shown?.grid?.takeIf { it.touches(need.window) }?.fetchedAtMs ?: 0L)
                    is GridStatus.RateLimited -> MapDataStatus.RateLimited(result.retryAtMs)
                    is GridStatus.Failed -> MapDataStatus.Failed
                }
                when (result) {
                    GridStatus.Complete -> break
                    is GridStatus.RateLimited ->
                        delay((result.retryAtMs - System.currentTimeMillis()).coerceAtLeast(5_000L))
                    GridStatus.Offline -> delay(15_000L)
                    is GridStatus.Failed -> delay(60_000L)
                }
            }
        }
    }

    private suspend fun showCached(layer: WeatherMapLayer, window: GridWindow) {
        val grid = assets.grids.cached(layer.source, window)
        when {
            grid.covers -> field = MapField.build(layer, grid)
            // Another layer's colours would be read with the wrong legend
            field?.layer != layer -> field = null
        }
    }

    /** Whether any of the saved forecast lies in [window]: the camera may have left it behind. */
    private fun WeatherGrid.touches(window: GridWindow): Boolean {
        val step = 1.0 / WeatherGrid.pointsPerWorld(window.level)
        return firstColumn * spacing < (window.firstColumn + window.columns - 1) * step &&
            (firstColumn + columns - 1) * spacing > window.firstColumn * step &&
            firstRow * spacing < (window.firstRow + window.rows - 1) * step &&
            (firstRow + rows - 1) * spacing > window.firstRow * step
    }

    private fun WeatherGrid.matches(window: GridWindow): Boolean =
        level == window.level && firstColumn == window.firstColumn && firstRow == window.firstRow &&
            columns == window.columns && rows == window.rows

    private companion object {
        /** Spare ground on every side, as a share of the screen. */
        const val PLATE_MARGIN = 0.28f
        const val SETTLE_MS = 380L
        const val TILE_RETRY_MS = 12_000L
    }
}
