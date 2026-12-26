package com.sparkweather.core.model

import java.text.Normalizer
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Whether two places are the same city. The name decides, and a distance keeps apart the many places
 * that share one: a suburb has a name of its own, however near it is. Where the names cannot be
 * compared, only the distance is left, and it is a short one.
 */
object SamePlace {
    /** From the middle of a town to its last house, and as far again as Android's rough position may be off. */
    private const val TOWN_KM = 10.0

    /** What a million people add to that. Los Angeles comes to 49 km, and its farthest corners are 40 km out. */
    private const val PER_ROOT_MILLION_KM = 20.0
    private const val MOST_KM = 50.0

    /** Nearer than that it is the same forecast anyway. Also how far two maps may differ on the middle of a city. */
    private const val SAME_FORECAST_KM = 5.0

    /** Whether the phone, at [here], is in [city]. An airport is never just the city around the phone. */
    fun isIn(here: SavedLocation, city: SavedLocation): Boolean {
        if (!here.isCurrentLocation || !here.isLocated) return false
        if (city.isCurrentLocation || city.airportCode.isNotEmpty()) return false
        val km = distanceKm(here.latitude, here.longitude, city.latitude, city.longitude)
        return if (areComparable(here.name, city.name)) {
            plain(here.name) == plain(city.name) && km <= reachKm(city.population)
        } else {
            km <= SAME_FORECAST_KM
        }
    }

    /** Whether two places somebody looked up are one. By name only if it is in the same language. */
    fun isSameCity(a: SavedLocation, b: SavedLocation): Boolean = when {
        a.isCurrentLocation || b.isCurrentLocation -> false
        DefaultLocations.searchId(a.id) == DefaultLocations.searchId(b.id) -> true
        a.airportCode.isNotEmpty() || b.airportCode.isNotEmpty() -> false
        else -> plain(a.name) == plain(b.name) &&
            distanceKm(a.latitude, a.longitude, b.latitude, b.longitude) <= SAME_FORECAST_KM
    }

    /** How far from its middle one can be and still be in a city. Null: saved before Spark kept the figure. */
    internal fun reachKm(population: Int?): Double {
        if (population == null) return MOST_KM
        return min(MOST_KM, TOWN_KM + PER_ROOT_MILLION_KM * sqrt(population / 1_000_000.0))
    }

    /** False if they are in different scripts, as after a change of language, or one is not a name at all. */
    private fun areComparable(a: String, b: String): Boolean =
        a != DefaultLocations.UNNAMED && b != DefaultLocations.UNNAMED && scripts(a).any { it in scripts(b) }

    private fun scripts(name: String): Set<Character.UnicodeScript> = name.codePoints().toArray()
        .filter(Character::isLetter)
        .map(Character.UnicodeScript::of)
        // Japanese writes one name in any of the three
        .mapTo(HashSet()) { if (it in Kana) Character.UnicodeScript.HAN else it }

    private val Kana = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)

    /** Without case, accents, spaces and hyphens, and without the word for "city" that some maps add. */
    private fun plain(name: String): String {
        val letters = Normalizer.normalize(name, Normalizer.Form.NFKD)
            .filter(Char::isLetterOrDigit)
            .lowercase(Locale.ROOT)
        val composed = Normalizer.normalize(letters, Normalizer.Form.NFC)
        val suffix = CitySuffixes.firstOrNull { composed.endsWith(it) && composed.length > it.length + 1 }
        return composed.removeSuffix(suffix.orEmpty())
    }

    /** 北京市 on one map is 北京 on the other. Longer ones first. */
    private val CitySuffixes = listOf("특별시", "광역시", "시", "市")
}

fun distanceKm(lat: Double, lon: Double, otherLat: Double, otherLon: Double): Double {
    val dy = sin(Math.toRadians(otherLat - lat) / 2)
    val dx = sin(Math.toRadians(otherLon - lon) / 2)
    val h = dy * dy + cos(Math.toRadians(lat)) * cos(Math.toRadians(otherLat)) * dx * dx
    return 12742.0 * atan2(sqrt(h), sqrt((1 - h).coerceAtLeast(0.0)))
}
