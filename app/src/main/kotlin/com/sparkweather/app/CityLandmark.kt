package com.sparkweather.app

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import kotlin.math.roundToInt

/** Fit the illustration in existing space. Below this size the spires lose their outlines. */
internal fun landmarkSize(width: Int, room: Int, cell: Int): IntSize? {
    val rows = minOf(room / cell, width / cell * LandmarkArt.HEIGHT / LandmarkArt.WIDTH)
    if (rows < 24) return null
    return IntSize((rows.toFloat() * LandmarkArt.WIDTH / LandmarkArt.HEIGHT).roundToInt(), rows)
}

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
    room: () -> Int,
    closed: () -> Float
): Modifier {
    val place = snapshot.location
    val skyline = remember(place) { place.skyline() } ?: return Modifier
    val elevation = demo?.defaultSolarElevationDeg ?: snapshot.astronomy.solarElevationDeg
    val light = LandmarkLight.at(elevation)
    val weather = (demo ?: snapshot.current.condition).landmarkWeather()
    val morning = demo == null && snapshot.astronomy.solarAzimuthDeg < 180f
    val cell = cellPx.roundToInt().coerceAtLeast(1)
    return remember(skyline, light, weather, morning, cell, room, closed) {
        Modifier.drawWithCache {
            // Keep the skyline inside the rounded corners and clear of the last line of text.
            val gap = room()
            val grid = landmarkSize(
                minOf(size.width.roundToInt() - 44.dp.roundToPx(), 360.dp.roundToPx()),
                gap - 12.dp.roundToPx(), cell
            ) ?: return@drawWithCache onDrawBehind { }
            val pixels = LandmarkArt.raster(skyline, light, morning, grid.width, grid.height, weather)
            val bitmap = Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            val extent = IntSize(grid.width * cell, grid.height * cell)
            val foot = IntOffset((size.width.roundToInt() - extent.width) / 2, size.height.roundToInt() - extent.height)
            val spare = (gap - extent.height).toFloat()
            onDrawBehind {
                val alpha = HeaderCollapse.fade(spare - closed(), spare)
                if (alpha > 0f) drawImage(bitmap, dstOffset = foot, dstSize = extent, alpha = alpha, filterQuality = FilterQuality.None)
            }
        }
    }
}
