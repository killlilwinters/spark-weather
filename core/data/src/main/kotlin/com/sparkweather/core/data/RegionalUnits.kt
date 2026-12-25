package com.sparkweather.core.data

import android.icu.util.LocaleData
import android.icu.util.ULocale
import androidx.core.text.util.LocalePreferences
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.WindUnit

/** The units customary where the phone's region setting says it is. */
data class RegionalUnits(
    val wind: WindUnit,
    val precip: PrecipUnit,
    val pressure: PressureUnit,
    val distance: DistanceUnit
) {
    companion object {
        val Metric = RegionalUnits(WindUnit.MS, PrecipUnit.MM, PressureUnit.HPA, DistanceUnit.KM)
        val American = RegionalUnits(WindUnit.MPH, PrecipUnit.INCH, PressureUnit.INHG, DistanceUnit.MI)
        val British = RegionalUnits(WindUnit.MPH, PrecipUnit.MM, PressureUnit.HPA, DistanceUnit.MI)

        fun current(): RegionalUnits = when (LocaleData.getMeasurementSystem(ULocale.getDefault())) {
            LocaleData.MeasurementSystem.US -> American
            LocaleData.MeasurementSystem.UK -> British
            else -> Metric
        }
    }
}

/** The phone's temperature setting, or its region's custom when it has none. */
fun systemUsesFahrenheit(): Boolean =
    LocalePreferences.getTemperatureUnit() == LocalePreferences.TemperatureUnit.FAHRENHEIT
