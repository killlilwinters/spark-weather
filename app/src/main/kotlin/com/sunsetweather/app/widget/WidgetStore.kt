package com.sunsetweather.app.widget

import android.content.Context
import androidx.core.content.edit

/** Which city each placed widget shows. */
internal class WidgetStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pixel_widgets", Context.MODE_PRIVATE)

    fun locationId(widgetId: Int): String? = prefs.getString(widgetId.toString(), null)

    fun setLocationId(widgetId: Int, locationId: String) = prefs.edit { putString(widgetId.toString(), locationId) }

    fun remove(widgetIds: IntArray) = prefs.edit { widgetIds.forEach { remove(it.toString()) } }

    fun move(oldIds: IntArray, newIds: IntArray) {
        val cities = oldIds.map(::locationId)
        prefs.edit {
            oldIds.forEach { remove(it.toString()) }
            newIds.forEachIndexed { index, id -> cities.getOrNull(index)?.let { putString(id.toString(), it) } }
        }
    }
}
