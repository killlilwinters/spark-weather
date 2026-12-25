package com.sunsetweather.app.map

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import com.sunsetweather.core.model.GridVariable
import com.sunsetweather.core.model.MapRamp
import com.sunsetweather.core.model.MapRamps
import com.sunsetweather.core.model.TimeSample
import com.sunsetweather.core.model.WeatherGrid
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.model.bilinear
import com.sunsetweather.core.model.refineGrid
import com.sunsetweather.core.model.sampleTime
import com.sunsetweather.core.model.windSpeed
import com.sunsetweather.core.shaders.MapFieldSlice
import com.sunsetweather.core.shaders.MapPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val REFINE = 4

/** Two dithered steps between neighbouring legend stops. */
private const val STEPS_PER_STOP = 2

internal val WeatherMapLayer.mainVariable: GridVariable
    get() = when (this) {
        WeatherMapLayer.PRECIPITATION -> GridVariable.PRECIPITATION_MM
        WeatherMapLayer.TEMPERATURE -> GridVariable.TEMPERATURE_C
        WeatherMapLayer.WIND -> GridVariable.WIND_U
        WeatherMapLayer.AIR_QUALITY -> GridVariable.EUROPEAN_AQI
    }

private val palettes = HashMap<WeatherMapLayer, MapPalette>()

internal fun paletteOf(layer: WeatherMapLayer): MapPalette = synchronized(palettes) {
    palettes.getOrPut(layer) {
        fun MapRamp.row() = steps((values.size - 1) * STEPS_PER_STOP + 1)
        val main = MapRamps.of(layer).row()
        val rows = if (layer == WeatherMapLayer.PRECIPITATION) main + MapRamps.snowMm.row() else main
        MapPalette(Bitmap.createBitmap(rows, main.size, rows.size / main.size, Bitmap.Config.ARGB_8888))
    }
}

/** Every hour of one layer as small textures: ramp position, snow share, data present. */
internal class MapField(val layer: WeatherMapLayer, val grid: WeatherGrid, private val hours: List<Bitmap>) {
    val isComplete: Boolean = (0..25).none { grid.hasGaps(layer.mainVariable, it) }

    fun slice(epochSec: Double, plate: PlateGeometry): MapFieldSlice? {
        val time = TimeSample.at(grid.startHour, grid.hours, layer.sampleTime(epochSec)) ?: return null
        val texelsPerWorld = REFINE / grid.spacing
        val texelsPerCell = texelsPerWorld / plate.cellsPerWorld
        return MapFieldSlice(
            before = hours[time.index],
            after = hours[time.next],
            hourMix = time.fraction,
            offset = Offset(
                ((plate.left - grid.left) * texelsPerWorld + texelsPerCell / 2 + 0.5).toFloat(),
                ((plate.top - grid.top) * texelsPerWorld + texelsPerCell / 2 + 0.5).toFloat()
            ),
            texelsPerCell = texelsPerCell.toFloat()
        )
    }

    companion object {
        suspend fun build(layer: WeatherMapLayer, grid: WeatherGrid): MapField = withContext(Dispatchers.Default) {
            MapField(layer, grid, List(grid.hours) { texture(layer, grid, it) })
        }

        private fun texture(layer: WeatherMapLayer, grid: WeatherGrid, hour: Int): Bitmap {
            val width = (grid.columns - 1) * REFINE + 1
            val height = (grid.rows - 1) * REFINE + 1
            fun fine(variable: GridVariable): FloatArray? =
                grid.slice(variable, hour)?.let { refineGrid(it, grid.columns, grid.rows, REFINE) }

            val main = fine(layer.mainVariable)
            val north = if (layer == WeatherMapLayer.WIND) fine(GridVariable.WIND_V) else null
            val snow = if (layer == WeatherMapLayer.PRECIPITATION) fine(GridVariable.SNOW_FRACTION) else null
            val ramp = MapRamps.of(layer)
            val pixels = IntArray(width * height) { i ->
                val value = when {
                    main == null -> Float.NaN
                    north != null -> windSpeed(main[i], north[i])
                    else -> main[i]
                }
                if (value.isNaN()) {
                    0xFF shl 24
                } else {
                    val position = (ramp.position(value) * 255f + 0.5f).toInt()
                    val share = ((snow?.get(i)?.takeIf { !it.isNaN() } ?: 0f) * 255f + 0.5f).toInt()
                    (0xFF shl 24) or (position shl 16) or (share shl 8) or 0xFF
                }
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}

/** The wind lattice frozen at one moment, for cheap lookups by hundreds of streaks. */
internal class WindMoment(private val grid: WeatherGrid) {
    private val size = grid.columns * grid.rows
    private val u = FloatArray(size)
    private val v = FloatArray(size)
    private var time = Double.NaN
    private var hour = -1
    private var u0 = FloatArray(0)
    private var u1 = FloatArray(0)
    private var v0 = FloatArray(0)
    private var v1 = FloatArray(0)

    fun moveTo(epochSec: Double): Boolean {
        if (epochSec == time) return true
        val sample = TimeSample.at(grid.startHour, grid.hours, epochSec) ?: return false
        if (sample.index != hour) {
            u0 = grid.slice(GridVariable.WIND_U, sample.index) ?: return false
            u1 = grid.slice(GridVariable.WIND_U, sample.next) ?: return false
            v0 = grid.slice(GridVariable.WIND_V, sample.index) ?: return false
            v1 = grid.slice(GridVariable.WIND_V, sample.next) ?: return false
            hour = sample.index
        }
        for (i in 0 until size) {
            u[i] = u0[i] + (u1[i] - u0[i]) * sample.fraction
            v[i] = v0[i] + (v1[i] - v0[i]) * sample.fraction
        }
        time = epochSec
        return true
    }

    fun east(x: Double, y: Double): Float =
        bilinear(u, 0, grid.columns, grid.rows, (x - grid.left) / grid.spacing, (y - grid.top) / grid.spacing)

    fun north(x: Double, y: Double): Float =
        bilinear(v, 0, grid.columns, grid.rows, (x - grid.left) / grid.spacing, (y - grid.top) / grid.spacing)
}
