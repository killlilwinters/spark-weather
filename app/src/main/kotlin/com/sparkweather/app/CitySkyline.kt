package com.sparkweather.app

import com.sparkweather.core.data.isAwayFrom
import com.sparkweather.core.model.SavedLocation
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/** An illustration, not a reconstruction of actual buildings from map data. */
internal data class CitySkyline(val landmark: Landmark?, val seed: Int = 0) {
    // A landmark belongs to the city. Crossing solar noon must not move it across the screen.
    val onRight = when (landmark) {
        Landmark.TOKYO_TOWER, Landmark.GRIFFITH_OBSERVATORY -> true
        null -> seed and 2 != 0
        else -> false
    }
    val highRise = when (landmark) {
        Landmark.TOKYO_TOWER, Landmark.EMPIRE_STATE -> true
        null -> seed and 1 == 0
        else -> false
    }
}

private val SavedLocation.canShowSkyline: Boolean
    get() = airportCode.isEmpty() && latitude in -90.0..90.0 && longitude in -180.0..180.0

/** Keep the first fix across small corrections, including those straddling a grid boundary. */
internal fun SavedLocation.skylineAnchor(previous: SavedLocation): SavedLocation =
    if (isCurrentLocation && previous.isCurrentLocation && id == previous.id && canShowSkyline &&
        previous.canShowSkyline && !isAwayFrom(previous)
    ) previous else this

internal fun SavedLocation.skyline(): CitySkyline? {
    if (!canShowSkyline) return null
    Landmark.near(latitude, longitude, isCurrentLocation)?.let { return CitySkyline(it) }
    // Saved place IDs survive translation. My Location keeps the same ID everywhere, so use
    // broad coordinate cells there rather than changing the roofs on every small GPS correction.
    val seed = if (isCurrentLocation) {
        (latitude * 10).roundToInt() * 4001 + (longitude * 10).roundToInt()
    } else id.hashCode()
    return CitySkyline(null, seed)
}

/** A cluster of stepped towers or gabled houses, in the same alphabet as the hand-drawn art.
 * Windows have fixed places; the palette decides which ones shine after sunset. */
internal fun CitySkyline.townRows(): List<String> {
    val random = Random(seed.toLong())
    val rows = Array(38) { CharArray(51) { '.' } }
    fun put(x: Int, up: Int, material: Char) {
        rows[rows.lastIndex - up][rows[0].size / 2 + x] = material
    }

    fun building(x: Int, half: Int, floors: Int, main: Boolean) {
        val top = floors * 3
        val wall = if (main || random.nextBoolean()) 'w' else 's'
        val trim = if (highRise || random.nextBoolean()) 't' else 'r'
        val setbacks = if (highRise) random.nextInt(3) + 1 else 0
        for (up in 0 until top) {
            val step = if (highRise) (setbacks - (top - up) / 4).coerceAtLeast(0) else 0
            val span = maxOf(2, half - step)
            for (dx in -span..span) {
                val material = when {
                    dx >= span - 1 -> 'b'
                    dx == -span -> wall
                    up % 3 == 2 -> if (highRise) 's' else wall
                    (dx + half) % 2 == 0 -> if (random.nextInt(3) == 0) 'o' else 'b'
                    else -> wall
                }
                put(x + dx, up, material)
            }
        }
        if (highRise) {
            val cap = maxOf(2, half - setbacks)
            for (dx in -cap..cap) put(x + dx, top, if (main) 'g' else 't')
            for (dx in -1..1) put(x + dx, top + 1, 's')
            if (main) {
                for (up in 2..5) put(x, top + up, 'w')
                put(x, top + 6, '*')
            }
        } else {
            for (dx in -half..half) {
                val rise = half - abs(dx)
                for (dy in 0..rise) put(x + dx, top + dy, if (dx > 0) 'b' else trim)
            }
            if (main) {
                put(x, top + half + 1, 'g')
                put(x, top + half + 2, '*')
            }
        }
    }

    for (side in listOf(-1, 1)) {
        building(side * 20, 4 + random.nextInt(2), 3 + random.nextInt(3), false)
        building(side * 11, 5 + random.nextInt(2), 4 + random.nextInt(4), false)
    }
    building(0, 5 + random.nextInt(3), 8 + random.nextInt(2), true)
    return rows.map { it.concatToString() }
}
