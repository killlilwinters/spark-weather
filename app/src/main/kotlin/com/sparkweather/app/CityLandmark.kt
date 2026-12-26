package com.sparkweather.app

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.core.model.PixelScale
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import kotlin.math.roundToInt

internal data class LandmarkGrid(val width: Int, val height: Int, val cell: Int)

/** Cap coarse cells before dropping the picture. Spires need at least 24 rows to stay legible. */
internal fun landmarkSize(width: Int, room: Int, requestedCell: Int): LandmarkGrid? {
    val available = minOf(room, width * LandmarkArt.HEIGHT / LandmarkArt.WIDTH)
    val cell = minOf(requestedCell, available / 24)
    if (cell < PixelScale.FINEST) return null
    val rows = available / cell
    val columns = (rows.toFloat() * LandmarkArt.WIDTH / LandmarkArt.HEIGHT).roundToInt()
    return LandmarkGrid(minOf(columns, width / cell), rows, cell)
}

internal fun landmarkAlpha(spare: Float, closed: Float, pageAlpha: Float): Float =
    pageAlpha * HeaderCollapse.fade(spare - closed, spare)

internal fun WeatherCondition.landmarkWeather() = when {
    isSnow -> LandmarkWeather.SNOW
    isFog -> LandmarkWeather.FOG
    isStorm || this == WeatherCondition.HEAVY_RAIN -> LandmarkWeather.RAIN
    else -> LandmarkWeather.CLEAR
}

/** Decorative only. It belongs to its own page, not to the shared, transitioning sky. */
@Composable
internal fun cityLandmark(
    snapshot: WeatherSnapshot,
    demo: WeatherCondition?,
    cellPx: Float,
    pageAlpha: () -> Float,
    room: () -> Int,
    closed: () -> Float
): Modifier {
    val place = snapshot.location
    var previous by remember(place.id) { mutableStateOf(place) }
    val anchor = place.skylineAnchor(previous)
    if (place.isCurrentLocation && anchor != previous) SideEffect { previous = anchor }
    val skyline = remember(anchor) { anchor.skyline() } ?: return Modifier
    val elevation = demo?.defaultSolarElevationDeg ?: snapshot.astronomy.solarElevationDeg
    val light = LandmarkLight.at(elevation)
    val weather = (demo ?: snapshot.current.condition).landmarkWeather()
    val cell = cellPx.roundToInt()
    return remember(skyline, light, weather, cell, pageAlpha, room, closed) {
        Modifier.drawWithCache {
            // Keep the skyline inside the rounded corners and clear of the last line of text.
            val gap = room()
            val grid = landmarkSize(
                minOf(size.width.roundToInt() - 44.dp.roundToPx(), 360.dp.roundToPx()),
                gap - 12.dp.roundToPx(), cell
            ) ?: return@drawWithCache onDrawBehind { }
            val pixels = LandmarkArt.raster(skyline, light, grid.width, grid.height, weather)
            val bitmap = Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            val extent = IntSize(grid.width * grid.cell, grid.height * grid.cell)
            val foot = IntOffset((size.width.roundToInt() - extent.width) / 2, size.height.roundToInt() - extent.height)
            val spare = (gap - extent.height).toFloat()
            onDrawBehind {
                val alpha = landmarkAlpha(spare, closed(), pageAlpha())
                if (alpha > 0f) drawImage(bitmap, dstOffset = foot, dstSize = extent, alpha = alpha, filterQuality = FilterQuality.None)
            }
        }
    }
}
