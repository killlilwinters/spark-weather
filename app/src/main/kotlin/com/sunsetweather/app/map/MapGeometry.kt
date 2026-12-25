package com.sunsetweather.app.map

import com.sunsetweather.core.data.GridWindow
import com.sunsetweather.core.model.WeatherGrid
import com.sunsetweather.core.model.WebMercator
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

internal const val MIN_MAP_ZOOM = 2.6
internal const val MAX_MAP_ZOOM = 10.0
internal const val REGIONAL_MAP_ZOOM = 5.15

/** Lattice levels worth asking for: beyond 7 the points would be closer than the models resolve. */
private const val MIN_GRID_LEVEL = 2
private const val MAX_GRID_LEVEL = 7

internal data class MapCamera(val x: Double, val y: Double, val zoom: Double)

internal fun pixelsPerWorld(zoom: Double, density: Float): Double =
    WebMercator.WORLD_DP * density * 2.0.pow(zoom)

/** Map pixels are two app pixels wide: lines one cell thick stay visible on a dense screen. */
internal fun mapCellPx(pixelSizePx: Float): Int = (pixelSizePx * 2f).roundToInt().coerceIn(2, 12)

/** A rectangle of map cells. The corner sits on a multiple of 8 so the Bayer pattern never jumps. */
internal class PlateGeometry private constructor(
    val firstCellX: Long,
    val firstCellY: Long,
    val columns: Int,
    val rows: Int,
    val cellsPerWorld: Double,
    val zoom: Double
) {
    val left: Double get() = firstCellX / cellsPerWorld
    val top: Double get() = firstCellY / cellsPerWorld
    val right: Double get() = (firstCellX + columns) / cellsPerWorld
    val bottom: Double get() = (firstCellY + rows) / cellsPerWorld

    companion object {
        fun around(camera: MapCamera, widthPx: Float, heightPx: Float, density: Float, cellPx: Int, margin: Float): PlateGeometry {
            val cellsPerWorld = pixelsPerWorld(camera.zoom, density) / cellPx
            val halfColumns = widthPx / cellPx * (0.5 + margin)
            val halfRows = heightPx / cellPx * (0.5 + margin)
            val x0 = floor((camera.x * cellsPerWorld - halfColumns) / 8).toLong() * 8
            val y0 = floor((camera.y * cellsPerWorld - halfRows) / 8).toLong() * 8
            val x1 = ceil(camera.x * cellsPerWorld + halfColumns).toLong()
            val y1 = ceil(camera.y * cellsPerWorld + halfRows).toLong()
            return PlateGeometry(x0, y0, (x1 - x0).toInt(), (y1 - y0).toInt(), cellsPerWorld, camera.zoom)
        }
    }
}

/** The lattice points the screen needs, with one spare point all round for smooth interpolation. */
internal fun gridWindow(
    camera: MapCamera,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    levelOffset: Int = 0
): GridWindow {
    val level = (floor(camera.zoom).toInt() + levelOffset).coerceIn(MIN_GRID_LEVEL, MAX_GRID_LEVEL)
    val perWorld = WeatherGrid.pointsPerWorld(level)
    val scale = pixelsPerWorld(camera.zoom, density)
    val c0 = floor((camera.x - widthPx / 2 / scale) * perWorld).toInt() - 1
    val c1 = ceil((camera.x + widthPx / 2 / scale) * perWorld).toInt() + 1
    val r0 = (floor((camera.y - heightPx / 2 / scale) * perWorld).toInt() - 1).coerceAtLeast(0)
    val r1 = (ceil((camera.y + heightPx / 2 / scale) * perWorld).toInt() + 1).coerceAtMost(perWorld)
    return GridWindow(level, c0, r0, c1 - c0 + 1, r1 - r0 + 1)
}

/** True when [this] holds everything the screen shows, spare points aside. */
internal fun GridWindow.stillServes(needed: GridWindow): Boolean =
    level == needed.level &&
        firstColumn <= needed.firstColumn + 1 && firstRow <= needed.firstRow + 1 &&
        firstColumn + columns >= needed.firstColumn + needed.columns - 1 &&
        firstRow + rows >= needed.firstRow + needed.rows - 1
