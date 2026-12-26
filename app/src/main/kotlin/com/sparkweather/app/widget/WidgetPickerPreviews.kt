package com.sparkweather.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import android.util.SizeF
import androidx.annotation.RequiresApi
import com.sparkweather.app.ContextStrings
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.WeatherCacheDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Since Android 15 the widget picker can show pictures made by the app: the user's own city, in their
 * language and units, where older versions have the drawables of the widgets' xml files. They are renewed
 * while the app is in use, at most once a day, as Android allows only a few in an hour.
 */
internal object WidgetPickerPreviews {
    suspend fun renew(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) withContext(Dispatchers.Default) { renewAll(context) }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private suspend fun renewAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val prefs = PreferencesRepository(context).preferences.first()
        val strings = ContextStrings(context)
        val studio = WidgetStudio(context, prefs, prefs.unitFormat(strings))
        val cache = WeatherCacheDatabase.get(context)
        val cities = cache.getSavedLocations().filter { cache.getSnapshot(it.id) != null }
        val city = Widgets.cityFor(context, WidgetKind.FORECAST, cities, strings) ?: return
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val stamp = listOf(LocalDate.now(), studio.style, prefs.useFahrenheit, city.id, version).hashCode()
        val store = WidgetStore(context)
        if (store.previewStamp == stamp) return
        // Also when Android refuses: asking again and again would not help
        store.previewStamp = stamp
        Widgets.providers.forEach { (provider, kind) ->
            val size = sizes.getValue(provider)
            val place = Widgets.cityFor(context, kind, cities, strings) ?: return@forEach
            runCatching {
                val views = WidgetPreviewer(AppWidgetManager.INVALID_APPWIDGET_ID, context, prefs, kind, size).still(place, WidgetSettings())
                if (!manager.setWidgetPreview(ComponentName(context, provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views)) return
            }.onFailure { Log.w("PixelWidgets", "No preview for ${provider.simpleName}", it) }
        }
    }

    /** What the picker shows a widget at, in dp: the cells it first takes on an ordinary phone. */
    private val sizes = mapOf(
        SmallWidgetProvider::class.java to SizeF(165f, 180f),
        MediumWidgetProvider::class.java to SizeF(345f, 180f),
        LargeWidgetProvider::class.java to SizeF(345f, 370f),
        DailyWidgetProvider::class.java to SizeF(165f, 180f),
        DetailsWidgetProvider::class.java to SizeF(165f, 180f),
        TileWidgetProvider::class.java to SizeF(78f, 88f),
        MoonWidgetProvider::class.java to SizeF(165f, 180f),
        WavesWidgetProvider::class.java to SizeF(345f, 180f)
    )
}
