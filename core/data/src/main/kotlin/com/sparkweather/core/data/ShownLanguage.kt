package com.sparkweather.core.data

import java.util.Locale

/**
 * The language of the texts on the screen, for names that come from elsewhere: cities, countries
 * and places on the map. It is not always the phone's: a phone in a language that Spark does not
 * have shows Spark in English, and then its names and dates are English too.
 */
object ShownLanguage {
    @Volatile
    var locale: Locale = Locale.ENGLISH
}
