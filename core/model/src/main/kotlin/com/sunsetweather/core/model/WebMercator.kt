package com.sunsetweather.core.model

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Web Mercator in world units: the whole world is 1 x 1, x grows east from 180W and y grows south
 * from 85.05N. x may leave 0..1 when the map is panned across the antimeridian.
 */
object WebMercator {
    /** Logical size of the world at zoom 0, in dp, as in MapLibre. */
    const val WORLD_DP = 512.0
    const val MAX_LATITUDE = 85.05112877980659

    fun x(longitude: Double): Double = (longitude + 180.0) / 360.0

    fun y(latitude: Double): Double {
        val rad = Math.toRadians(latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))
        return ((1.0 - asinh(tan(rad)) / PI) / 2.0).coerceIn(0.0, 1.0)
    }

    /** Longitude in -180..180, whichever copy of the world [x] is on. */
    fun longitude(x: Double): Double = (x - floor(x)) * 360.0 - 180.0

    fun latitude(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y))))

    /** The copy of [x] that lies nearest to [reference]. */
    fun nearestCopy(x: Double, reference: Double): Double = x + floor(reference - x + 0.5)
}
