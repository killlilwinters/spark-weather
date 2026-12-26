package com.sparkweather.core.data

import com.sparkweather.core.model.WaveForecast
import kotlinx.serialization.Serializable
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
internal data class MarineForecast(
    val latitude: Double,
    val longitude: Double,
    val hourly: Hours
) {
    @Serializable
    data class Hours(val time: List<Long>, val wave_height: List<Float?>)

    fun near(lat: Double, lon: Double, nowMs: Long): WaveForecast {
        // Sea selection can snap an inland coordinate to a distant model cell.
        val dy = sin(Math.toRadians(latitude - lat) / 2)
        val dx = sin(Math.toRadians(longitude - lon) / 2)
        val h = dy * dy + cos(Math.toRadians(lat)) * cos(Math.toRadians(latitude)) * dx * dx
        val distanceKm = 12742.0 * atan2(sqrt(h), sqrt((1 - h).coerceAtLeast(0.0)))
        val times = hourly.time
        require(times.isNotEmpty() && times.size == hourly.wave_height.size)
        require(times.indices.all { times[it] == times.first() + it * 3600L })
        val heights = hourly.wave_height.map { it?.takeIf { m -> m.isFinite() && m >= 0f } }
        if (distanceKm > 30 || heights.all { it == null }) return WaveForecast(nowMs, 0, emptyList())
        return WaveForecast(nowMs, times.first(), heights)
    }
}
