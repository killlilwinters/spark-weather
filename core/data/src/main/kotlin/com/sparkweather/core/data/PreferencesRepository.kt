package com.sparkweather.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.HdrIntensity
import com.sparkweather.core.model.PixelScale
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.TypographyMode
import com.sparkweather.core.model.WindUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.weatherPrefsStore: DataStore<Preferences> by preferencesDataStore(
    name = "pixel_weather_prefs"
)

class PreferencesRepository(private val context: Context) {
    private val keyTypography = stringPreferencesKey("typography_mode")
    private val keyTintAmount = floatPreferencesKey("tint_amount")
    private val keyPixelSize = floatPreferencesKey("pixel_size_px")
    private val keyUseFahrenheit = booleanPreferencesKey("use_fahrenheit")
    private val keySystemTemperature = booleanPreferencesKey("system_temperature")
    private val keyWindUnit = stringPreferencesKey("wind_unit")
    private val keyPrecipUnit = stringPreferencesKey("precip_unit")
    private val keyPressureUnit = stringPreferencesKey("pressure_unit")
    private val keyDistanceUnit = stringPreferencesKey("distance_unit")
    private val keySelectedLoc = stringPreferencesKey("selected_location_id")
    private val keyReduceTransparency = booleanPreferencesKey("reduce_transparency")
    private val keyReduceMotion = booleanPreferencesKey("reduce_motion")
    private val keyIncreaseContrast = booleanPreferencesKey("increase_contrast")
    private val keyHdrEnabled = booleanPreferencesKey("hdr_enabled")
    private val keyHdrIntensity = floatPreferencesKey("hdr_intensity")
    private val keyVibrations = booleanPreferencesKey("vibrations")
    private val keyFrozenGlass = booleanPreferencesKey("frozen_glass")
    private val keyGravityEffects = booleanPreferencesKey("gravity_effects")
    private val keyCityLandmarks = booleanPreferencesKey("city_landmarks")

    val preferences: Flow<AppPreferences> = context.applicationContext.weatherPrefsStore.data.map { p ->
        val typo = p[keyTypography]
            ?.let { runCatching { TypographyMode.valueOf(it) }.getOrNull() }
            ?: TypographyMode.CRISP_PIXEL_SANS
        val wind = p[keyWindUnit]
            ?.let { runCatching { WindUnit.valueOf(it) }.getOrNull() }
            ?: WindUnit.MS

        val usesSystemTemperature = p[keySystemTemperature] ?: false

        AppPreferences(
            typographyMode = typo,
            tintAmount = (p[keyTintAmount] ?: 0f).coerceIn(0f, 1f),
            pixelSizePx = PixelScale.clean(p[keyPixelSize] ?: PixelScale.DEFAULT),
            useFahrenheit = if (usesSystemTemperature) systemUsesFahrenheit() else p[keyUseFahrenheit] ?: false,
            usesSystemTemperature = usesSystemTemperature,
            windUnit = wind,
            precipUnit = PrecipUnit.entries.firstOrNull { it.name == p[keyPrecipUnit] } ?: PrecipUnit.MM,
            pressureUnit = PressureUnit.entries.firstOrNull { it.name == p[keyPressureUnit] } ?: PressureUnit.HPA,
            distanceUnit = DistanceUnit.entries.firstOrNull { it.name == p[keyDistanceUnit] } ?: DistanceUnit.KM,
            selectedLocationId = p[keySelectedLoc] ?: DefaultLocations.MY_LOCATION_ID,
            reduceTransparency = p[keyReduceTransparency] ?: false,
            reduceMotion = p[keyReduceMotion] ?: false,
            increaseContrast = p[keyIncreaseContrast] ?: false,
            hdrEnabled = p[keyHdrEnabled] ?: false,
            hdrIntensity = HdrIntensity.clean(p[keyHdrIntensity] ?: HdrIntensity.DEFAULT),
            vibrations = p[keyVibrations] ?: true,
            frozenGlass = p[keyFrozenGlass] ?: true,
            gravityEffects = p[keyGravityEffects] ?: true,
            cityLandmarks = p[keyCityLandmarks] ?: false
        )
    }

    suspend fun setTypographyMode(mode: TypographyMode) {
        context.applicationContext.weatherPrefsStore.edit { it[keyTypography] = mode.name }
    }

    suspend fun setTintAmount(value: Float) {
        context.applicationContext.weatherPrefsStore.edit { it[keyTintAmount] = value.coerceIn(0f, 1f) }
    }

    suspend fun setPixelSizePx(px: Float) {
        context.applicationContext.weatherPrefsStore.edit { it[keyPixelSize] = PixelScale.clean(px) }
    }

    suspend fun setUseFahrenheit(useFahrenheit: Boolean) {
        context.applicationContext.weatherPrefsStore.edit {
            it[keyUseFahrenheit] = useFahrenheit
            it[keySystemTemperature] = false
        }
    }

    suspend fun useSystemTemperature() {
        context.applicationContext.weatherPrefsStore.edit { it[keySystemTemperature] = true }
    }

    /** Every unit back to what is customary in the phone's region. */
    suspend fun restoreDefaultUnits() {
        val units = RegionalUnits.current()
        context.applicationContext.weatherPrefsStore.edit {
            it[keySystemTemperature] = true
            it[keyWindUnit] = units.wind.name
            it[keyPrecipUnit] = units.precip.name
            it[keyPressureUnit] = units.pressure.name
            it[keyDistanceUnit] = units.distance.name
        }
    }

    suspend fun setWindUnit(unit: WindUnit) {
        context.applicationContext.weatherPrefsStore.edit { it[keyWindUnit] = unit.name }
    }

    suspend fun setPrecipUnit(unit: PrecipUnit) {
        context.applicationContext.weatherPrefsStore.edit { it[keyPrecipUnit] = unit.name }
    }

    suspend fun setPressureUnit(unit: PressureUnit) {
        context.applicationContext.weatherPrefsStore.edit { it[keyPressureUnit] = unit.name }
    }

    suspend fun setDistanceUnit(unit: DistanceUnit) {
        context.applicationContext.weatherPrefsStore.edit { it[keyDistanceUnit] = unit.name }
    }

    suspend fun setReduceTransparency(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyReduceTransparency] = enabled }
    }

    suspend fun setReduceMotion(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyReduceMotion] = enabled }
    }

    suspend fun setIncreaseContrast(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyIncreaseContrast] = enabled }
    }

    suspend fun setHdrEnabled(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyHdrEnabled] = enabled }
    }

    suspend fun setHdrIntensity(value: Float) {
        context.applicationContext.weatherPrefsStore.edit { it[keyHdrIntensity] = HdrIntensity.clean(value) }
    }

    suspend fun setVibrations(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyVibrations] = enabled }
    }

    suspend fun setFrozenGlass(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyFrozenGlass] = enabled }
    }

    suspend fun setGravityEffects(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyGravityEffects] = enabled }
    }

    suspend fun setCityLandmarks(enabled: Boolean) {
        context.applicationContext.weatherPrefsStore.edit { it[keyCityLandmarks] = enabled }
    }

    suspend fun setSelectedLocationId(id: String) {
        context.applicationContext.weatherPrefsStore.edit { it[keySelectedLoc] = id }
    }
}
