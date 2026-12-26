package com.sparkweather.app.detail

import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.labelRes
import com.sparkweather.app.rateRes
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.WindUnit
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

/** Shown wherever the source has no value. */
internal const val NO_VALUE = "--"

/**
 * Every measurement on screen goes through here. Inputs are in the data contract's units
 * (°C, m/s, mm, cm, hPa, km, m); outputs follow the user's preferences and current locale.
 */
internal data class UnitFormat(
    val strings: AppStrings,
    val useFahrenheit: Boolean = false,
    val wind: WindUnit = WindUnit.MS,
    val precip: PrecipUnit = PrecipUnit.MM,
    val pressure: PressureUnit = PressureUnit.HPA,
    val distance: DistanceUnit = DistanceUnit.KM
) {
    val locale: Locale get() = strings.locale
    val windLabel: String get() = strings.get(wind.labelRes())
    val precipLabel: String get() = strings.get(precip.labelRes())
    val pressureLabel: String get() = strings.get(pressure.labelRes())
    val distanceLabel: String get() = strings.get(distance.labelRes())
    val ugM3Label: String get() = strings.get(R.string.unit_ug_m3)

    private val decimalZeroSuffix: String
        get() = "${DecimalFormatSymbols.getInstance(locale).decimalSeparator}0"

    fun decimals(value: Float, places: Int): String = String.format(locale, "%.${places}f", value)

    fun tempValue(celsius: Float): Float = if (useFahrenheit) celsius * 9f / 5f + 32f else celsius

    fun temp(celsius: Float?): String = celsius?.let { "${tempValue(it).roundToInt()}°" } ?: NO_VALUE

    /** A difference between two temperatures, which has no 32° offset. */
    fun tempDelta(celsius: Float): Int = (if (useFahrenheit) celsius * 9f / 5f else celsius).roundToInt()

    val tempName: String
        get() = strings.get(if (useFahrenheit) R.string.unit_fahrenheit_full else R.string.unit_celsius_full)

    fun speedValue(ms: Float): Float = when (wind) {
        WindUnit.MS -> ms
        WindUnit.KMH -> ms * 3.6f
        WindUnit.MPH -> ms * 2.23694f
    }

    fun speedNumber(ms: Float?): String = ms?.let { speedValue(it).roundToInt().toString() } ?: NO_VALUE

    /** The same for a speed already in the chosen unit. */
    fun shownSpeed(value: Float): String = if (value.isNaN()) NO_VALUE else "${value.roundToInt()} $windLabel"

    fun speed(ms: Float?): String = ms?.let { "${speedNumber(it)} $windLabel" } ?: NO_VALUE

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
                mm <= 0f -> "0 $precipLabel"
                inches < 0.01f -> "<${decimals(0.01f, 2)} $precipLabel"
                else -> "${decimals(inches, 2)} $precipLabel"
            }
        }
        return when {
            mm <= 0f -> "0 $precipLabel"
            mm < 1f -> "<1 $precipLabel"
            else -> "${mm.roundToInt()} $precipLabel"
        }
    }

    /** A rate or legend figure in the chosen unit, without the unit: "1.4", or "0.06" in inches. */
    fun precipRate(mm: Float): String = when {
        precip == PrecipUnit.INCH -> (mm / MM_PER_INCH).let { if (it < 0.005f) "<${decimals(0.01f, 2)}" else decimals(it, 2) }
        mm < 10f -> decimals(mm, 1)
        else -> mm.roundToInt().toString()
    }

    val precipRateUnit: String get() = strings.get(precip.rateRes())

    /** Snow depth, which follows the precipitation unit: cm beside mm, inches beside inches. */
    fun snowDepth(cm: Float?): String {
        if (cm == null) return NO_VALUE
        val inches = precip == PrecipUnit.INCH
        // A thin cover is given in millimetres, as the rain beside it is
        if (!inches && cm < 1f) return precipAmount(cm * 10f)
        val value = if (inches) cm / CM_PER_INCH else cm
        val unit = if (inches) precipLabel else strings.get(R.string.unit_cm)
        return when {
            cm <= 0f -> "0 $unit"
            value < 0.1f -> "<${decimals(0.1f, 1)} $unit"
            value < 10f -> "${decimals(value, 1).removeSuffix(decimalZeroSuffix)} $unit"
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

    fun pressureText(hpa: Float?): String = hpa?.let { "${pressureNumber(it)} $pressureLabel" } ?: NO_VALUE

    fun distanceValue(km: Float): Float = if (distance == DistanceUnit.MI) km * 0.621371f else km

    fun distanceNumber(km: Float?): String {
        if (km == null) return NO_VALUE
        val value = distanceValue(km)
        return if (value < 0.95f) decimals(value, 1).removeSuffix(decimalZeroSuffix) else value.roundToInt().toString()
    }

    fun distanceText(km: Float?): String = km?.let { "${distanceNumber(it)} $distanceLabel" } ?: NO_VALUE

    private val wavesInFeet: Boolean get() = distance == DistanceUnit.MI
    private val waveLabel: String get() = strings.get(if (wavesInFeet) R.string.unit_ft else R.string.unit_m)

    /** The height of waves, in feet beside miles and in meters beside kilometers. */
    fun waveValue(m: Float): Float = if (wavesInFeet) m * FEET_PER_METER else m

    /** A calm sea is "0 m", and a step of an axis "0.5 m" and "1 m". */
    private fun waveNumber(value: Float): String {
        val text = decimals(value, if (wavesInFeet) 1 else 2)
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return if (separator in text) text.trimEnd('0').trimEnd(separator) else text
    }

    /** The same for a height already in the shown unit. */
    fun shownWave(value: Float): String = strings.get(R.string.wave_height_value, waveNumber(value), waveLabel)

    fun waveHeight(m: Float?): String = m?.let { shownWave(waveValue(it)) } ?: NO_VALUE

    /** A height that stands right above its range: all three with the same decimals, "0.80 m" over "0.72–3.18 m". */
    fun waveHeightAndRange(m: Float, lowM: Float, highM: Float): Pair<String, String> {
        val (now, low, high) = listOf(m, lowM, highM).map { height ->
            decimals(waveValue(height), if (wavesInFeet) 1 else 2).let { if (it.all { c -> c == '0' || !c.isDigit() }) "0" else it }
        }
        val range = if (low == high) strings.get(R.string.wave_height_value, high, waveLabel) else strings.get(R.string.wave_height_range, low, high, waveLabel)
        return strings.get(R.string.wave_height_value, now, waveLabel) to range
    }

    /** From the lowest to the highest, or one figure where the two read the same. */
    fun waveRange(lowM: Float, highM: Float): String {
        val low = waveNumber(waveValue(lowM))
        val high = waveNumber(waveValue(highM))
        return if (low == high) waveHeight(highM) else strings.get(R.string.wave_height_range, low, high, waveLabel)
    }

    companion object {
        private const val FEET_PER_METER = 3.28084f
        private const val MM_PER_INCH = 25.4f
        private const val CM_PER_INCH = 2.54f
    }
}

/** Thousands set apart by a narrow space: "1 024". */
internal fun grouped(value: Int): String = String.format(Locale.US, "%,d", value).replace(',', '\u2009')

internal fun AppPreferences.unitFormat(strings: AppStrings) = UnitFormat(
    strings = strings,
    useFahrenheit = useFahrenheit,
    wind = windUnit,
    precip = precipUnit,
    pressure = pressureUnit,
    distance = distanceUnit
)
