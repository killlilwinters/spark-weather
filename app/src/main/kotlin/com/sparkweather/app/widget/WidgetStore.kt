package com.sparkweather.app.widget

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Which city each placed widget shows, under its id as in every version, and how it looks. */
internal class WidgetStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("pixel_widgets", Context.MODE_PRIVATE))

    fun locationId(widgetId: Int): String? = prefs.getString(widgetId.toString(), null)

    fun setLocationId(widgetId: Int, locationId: String) = prefs.edit { putString(widgetId.toString(), locationId) }

    fun settings(widgetId: Int): WidgetSettings = WidgetSettings.decode(prefs.getString(lookKey(widgetId), null))

    fun setSettings(widgetId: Int, settings: WidgetSettings) = prefs.edit { putString(lookKey(widgetId), settings.encode()) }

    /** What the film on a widget was shown under, or null when it shows a still picture. */
    fun filmStamp(widgetId: Int): String? = prefs.getString(filmKey(widgetId), null)

    fun setFilmStamp(widgetId: Int, stamp: String?) = prefs.edit { putString(filmKey(widgetId), stamp) }

    /** What the pictures in the widget picker were made of, see [WidgetPickerPreviews]. */
    var previewStamp: Int
        get() = prefs.getInt(PREVIEWS, 0)
        set(value) = prefs.edit { putInt(PREVIEWS, value) }

    fun remove(widgetIds: IntArray) = prefs.edit {
        widgetIds.forEach {
            remove(it.toString())
            remove(lookKey(it))
            remove(filmKey(it))
        }
    }

    fun move(oldIds: IntArray, newIds: IntArray) {
        val cities = oldIds.map(::locationId)
        val looks = oldIds.map { prefs.getString(lookKey(it), null) }
        prefs.edit {
            oldIds.forEach {
                remove(it.toString())
                remove(lookKey(it))
                remove(filmKey(it))
            }
            newIds.forEachIndexed { index, id ->
                cities.getOrNull(index)?.let { putString(id.toString(), it) }
                looks.getOrNull(index)?.let { putString(lookKey(id), it) }
            }
        }
    }

    private fun lookKey(widgetId: Int) = "$widgetId.look"

    private fun filmKey(widgetId: Int) = "$widgetId.film"

    private companion object {
        const val PREVIEWS = "previews"
    }
}
