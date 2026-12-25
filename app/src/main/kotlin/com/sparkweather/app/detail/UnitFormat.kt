package com.sparkweather.app.detail

import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.WindUnit
import java.util.Locale
import kotlin.math.roundToInt

/** Shown wherever the source has no value. */
internal const val NO_VALUE = "--"

/**
 * Every measurement on screen goes through here. Inputs are in the data contract's units
 * (°C, m/s, mm, cm, hPa, km); outputs follow the user's preferences.
 */
internal data class UnitFormat(
    val useFahrenheit: Boolean = false,
    val wind: WindUnit = WindUnit.MS,
    val precip: PrecipUnit = PrecipUnit.MM,
    val pressure: PressureUnit = PressureUnit.HPA,
    val distance: DistanceUnit = DistanceUnit.KM
) {
    fun tempValue(celsius: Float): Float = if (useFahrenheit) celsius * 9f / 5f + 32f else celsius

    fun temp(celsius: Float?): String = celsius?.let { "${tempValue(it).roundToInt()}°" } ?: NO_VALUE

    /** A difference between two temperatures, which has no 32° offset. */
    fun tempDelta(celsius: Float): Int = (if (useFahrenheit) celsius * 9f / 5f else celsius).roundToInt()

    val tempName: String get() = if (useFahrenheit) "Fahrenheit (°F)" else "Celsius (°C)"

    fun speedValue(ms: Float): Float = when (wind) {
        WindUnit.MS -> ms
        WindUnit.KMH -> ms * 3.6f
        WindUnit.MPH -> ms * 2.23694f
    }

    fun speedNumber(ms: Float?): String = ms?.let { speedValue(it).roundToInt().toString() } ?: NO_VALUE

    /** The same for a speed already in the chosen unit. */
    fun shownSpeed(value: Float): String = if (value.isNaN()) NO_VALUE else "${value.roundToInt()} ${wind.label}"

    fun speed(ms: Float?): String = ms?.let { "${speedNumber(it)} ${wind.label}" } ?: NO_VALUE

    fun precipValue(mm: Float): Float = if (precip == PrecipUnit.INCH) mm / MM_PER_INCH else mm

    /** [a] minus [b] as shown: the difference of the rounded figures, so the three add up on screen. */
    fun tempDifference(a: Float, b: Float): Int = tempValue(a).roundToInt() - tempValue(b).roundToInt()

    /** The same for rain, in millimetres. */
    fun precipDifference(aMm: Float, bMm: Float): Float =
        if (precip == PrecipUnit.INCH) {
            ((aMm / MM_PER_INCH * 100f).roundToInt() - (bMm / MM_PER_INCH * 100f).roundToInt()) / 100f * MM_PER_INCH
        } else {
            (aMm.roundToInt() - bMm.roundToInt()).toFloat()
        }

    /** Trace amounts read "<1 mm" rather than rounding down to a dry "0 mm". */
    fun precipAmount(mm: Float?): String {
        if (mm == null) return NO_VALUE
        if (precip == PrecipUnit.INCH) {
            val inches = mm / MM_PER_INCH
            return when {
                mm <= 0f -> "0 in"
                inches < 0.01f -> "<0.01 in"
                else -> "${decimals(inches, 2)} in"
            }
        }
        return when {
            mm <= 0f -> "0 mm"
            mm < 1f -> "<1 mm"
            else -> "${mm.roundToInt()} mm"
        }
    }

    /** A rate or legend figure in the chosen unit, without the unit: "1.4", or "0.06" in inches. */
    fun precipRate(mm: Float): String = when {
        precip == PrecipUnit.INCH -> (mm / MM_PER_INCH).let { if (it < 0.005f) "<0.01" else decimals(it, 2) }
        mm < 10f -> decimals(mm, 1)
        else -> mm.roundToInt().toString()
    }

    val precipRateUnit: String get() = "${precip.label}/h"

    /** Snow depth, which follows the precipitation unit: cm beside mm, inches beside inches. */
    fun snowDepth(cm: Float?): String {
        if (cm == null) return NO_VALUE
        val inches = precip == PrecipUnit.INCH
        // A thin cover is given in millimetres, as the rain beside it is
        if (!inches && cm < 1f) return precipAmount(cm * 10f)
        val value = if (inches) cm / CM_PER_INCH else cm
        val unit = if (inches) "in" else "cm"
        return when {
            cm <= 0f -> "0 $unit"
            value < 0.1f -> "<0.1 $unit"
            value < 10f -> "${decimals(value, 1).removeSuffix(".0")} $unit"
            else -> "${value.roundToInt()} $unit"
        }
    }

    fun pressureValue(hpa: Float): Float = when (pressure) {
        PressureUnit.HPA, PressureUnit.MBAR -> hpa
        PressureUnit.MMHG -> hpa * 0.750062f
        PressureUnit.INHG -> hpa * 0.02953f
    }

    fun pressureNumber(hpa: Float?): String = when {
        hpa == null -> NO_VALUE
        pressure == PressureUnit.INHG -> decimals(pressureValue(hpa), 2)
        else -> grouped(pressureValue(hpa).roundToInt())
    }

    fun pressureText(hpa: Float?): String = hpa?.let { "${pressureNumber(it)} ${pressure.label}" } ?: NO_VALUE

    fun distanceValue(km: Float): Float = if (distance == DistanceUnit.MI) km * 0.621371f else km

    fun distanceNumber(km: Float?): String {
        if (km == null) return NO_VALUE
        val value = distanceValue(km)
        return if (value < 0.95f) decimals(value, 1).removeSuffix(".0") else value.roundToInt().toString()
    }

    fun distanceText(km: Float?): String = km?.let { "${distanceNumber(it)} ${distance.label}" } ?: NO_VALUE

    companion object {
        private const val MM_PER_INCH = 25.4f
        private const val CM_PER_INCH = 2.54f

        fun decimals(value: Float, places: Int): String = String.format(Locale.US, "%.${places}f", value)
    }
}

/** Thousands set apart by a narrow space: "1 024". */
internal fun grouped(value: Int): String = String.format(Locale.US, "%,d", value).replace(',', '\u2009')

internal fun AppPreferences.unitFormat() = UnitFormat(
    useFahrenheit = useFahrenheit,
    wind = windUnit,
    precip = precipUnit,
    pressure = pressureUnit,
    distance = distanceUnit
)
