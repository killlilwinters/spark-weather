package com.sparkweather.core.data

import com.sparkweather.core.model.GeocodingResult
import java.text.Normalizer
import java.util.Locale

/** What the search field shows. [isLoading] while city results are still on their way. */
data class SearchResults(
    val items: List<GeocodingResult>,
    val isLoading: Boolean,
    val citiesUnavailable: Boolean = false
)

/** Airports from `airports.tsv` (built by tools/build_airports.py from OurAirports), searched offline. */
internal class AirportIndex(lines: Sequence<String>) {
    private class Airport(
        val iata: String,
        val icao: String,
        val name: String,
        val city: String,
        val country: String,
        val latitude: Double,
        val longitude: Double,
        val sizeRank: Int
    ) {
        val nameKey = normalize(name)
        val cityKey = normalize(city)
        val words = "$cityKey $nameKey".split(' ').filter { it.isNotEmpty() }
    }

    private val airports: List<Airport> = lines.mapNotNull { line ->
        val f = line.split('\t')
        if (f.size < 8) return@mapNotNull null
        Airport(
            iata = f[0],
            icao = f[1],
            name = f[2],
            city = f[3],
            country = f[4],
            latitude = f[5].toDoubleOrNull() ?: return@mapNotNull null,
            longitude = f[6].toDoubleOrNull() ?: return@mapNotNull null,
            sizeRank = when (f[7]) { "L" -> 0; "M" -> 1; else -> 2 }
        )
    }.toList()

    /**
     * Exact IATA or ICAO matches first, then names and cities that start with the query, then
     * ones whose words do, then (from four letters) ones that merely contain it. Larger airports
     * win ties.
     */
    fun search(query: String, limit: Int = 12): List<GeocodingResult> {
        val key = normalize(query)
        if (key.length < 2) return emptyList()
        val code = key.uppercase(Locale.ROOT)
        val tokens = key.split(' ')
        return airports.mapNotNull { airport ->
            val score = when {
                airport.iata == code || airport.icao == code -> 0
                airport.cityKey == key || airport.nameKey.startsWith(key) -> 1
                airport.cityKey.startsWith(key) -> 2
                tokens.all { token -> airport.words.any { it.startsWith(token) } } -> 3
                key.length >= 4 && airport.nameKey.contains(key) -> 4
                else -> return@mapNotNull null
            }
            score to airport
        }.sortedWith(
            compareBy<Pair<Int, Airport>>({ it.first }, { it.second.sizeRank })
                .thenBy { it.second.name.length }
                .thenBy { it.second.iata }
        ).take(limit).map { it.second.toResult() }
    }

    private fun Airport.toResult() = GeocodingResult(
        id = iata.fold(0L) { acc, c -> acc * 128 + c.code },
        name = name,
        admin1 = city,
        country = countryName(country),
        latitude = latitude,
        longitude = longitude,
        timezoneId = "",
        iata = iata,
        icao = icao
    )

    private fun countryName(code: String): String = runCatching {
        Locale.Builder().setRegion(code).build().getDisplayCountry(ShownLanguage.locale)
    }.getOrDefault(code)

    companion object {
        private val Marks = Regex("\\p{M}+")
        private val Separators = Regex("[^\\p{L}\\p{N}]+")

        /** Lower case without accents or punctuation, so "Zurich" finds "Zürich". */
        fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Marks, "")
            .lowercase(Locale.ROOT)
            .replace(Separators, " ")
            .trim()

        /** Cities listed ahead of airports, so a name search still shows its airport. */
        private const val LEADING_CITIES = 3
        private const val TOTAL_LIMIT = 9

        /**
         * Airports named by their code, then cities, then the other airports. The geocoder also
         * returns airports, unlabelled; those are dropped when the bundled list has matches.
         */
        fun merge(
            query: String,
            cities: List<GeocodingResult>,
            airports: List<GeocodingResult>
        ): List<GeocodingResult> {
            val code = query.trim().uppercase(Locale.ROOT)
            val (exact, others) = airports.partition { it.iata == code || it.icao == code }
            val places = if (airports.isEmpty()) cities else cities.filterNot { "Airport" in it.name }
            val leading = places.take(LEADING_CITIES)
            return (exact + leading + others.take(TOTAL_LIMIT / 2) + places.drop(LEADING_CITIES) + others)
                .distinct()
                .take(TOTAL_LIMIT)
        }
    }
}

private val AirportSuffix = Regex("\\s+(International\\s+)?Airport\\b", RegexOption.IGNORE_CASE)

/** The name a saved airport goes by, short enough for a card: "London Heathrow". */
fun shortAirportName(name: String): String =
    name.replace(AirportSuffix, "").trim().ifEmpty { name }
