package com.pixelweather.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.net.toUri
import com.pixelweather.app.MainActivity
import com.pixelweather.app.R
import com.pixelweather.core.data.PreferencesRepository
import com.pixelweather.core.data.SunCalcService
import com.pixelweather.core.data.WeatherCacheDatabase
import com.pixelweather.core.data.WeatherRepository
import com.pixelweather.core.model.DefaultLocations
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherSnapshot
import com.pixelweather.core.model.formatTemp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Draws the placed widgets from the app's own cache. Nothing here touches the network. */
internal object Widgets {
    private const val TAG = "PixelWidgets"
    private val lock = Mutex()
    private var cacheInstance: WeatherCacheDatabase? = null

    private val providers = listOf(
        SmallWidgetProvider::class.java,
        MediumWidgetProvider::class.java,
        LargeWidgetProvider::class.java
    )

    @Synchronized
    fun cache(context: Context): WeatherCacheDatabase =
        cacheInstance ?: WeatherCacheDatabase(context.applicationContext).also { cacheInstance = it }

    fun repository(context: Context) = WeatherRepository(context.applicationContext, cache(context))

    fun placedIds(context: Context): IntArray {
        val manager = AppWidgetManager.getInstance(context) ?: return IntArray(0)
        return providers.flatMap { manager.getAppWidgetIds(ComponentName(context, it)).asList() }.toIntArray()
    }

    suspend fun updateAll(context: Context) = update(context, placedIds(context))

    suspend fun update(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return
        lock.withLock {
            val locations = cache(app).getSavedLocations()
            val useFahrenheit = PreferencesRepository(app).preferences.first().useFahrenheit
            val renderer = WidgetRenderer(app)
            ids.forEach { id ->
                runCatching { draw(app, manager, renderer, id, locations, useFahrenheit) }
                    .onFailure { Log.w(TAG, "Widget $id not drawn", it) }
            }
        }
    }

    /** True when a placed widget's city has nothing cached, or the cache is for a place it has left. */
    suspend fun needsFetch(context: Context): Boolean {
        val locations = cache(context).getSavedLocations()
        val store = WidgetStore(context)
        return placedIds(context).any { id ->
            val location = locations.firstOrNull { it.id == store.locationId(id) } ?: return@any false
            val snapshot = cache(context).getSnapshot(location.id)
            snapshot == null || snapshot.isElsewhere(location)
        }
    }

    fun WeatherSnapshot.isElsewhere(saved: SavedLocation): Boolean =
        abs(location.latitude - saved.latitude) > 0.05 || abs(location.longitude - saved.longitude) > 0.05

    private suspend fun draw(
        context: Context,
        manager: AppWidgetManager,
        renderer: WidgetRenderer,
        id: Int,
        locations: List<SavedLocation>,
        useFahrenheit: Boolean
    ) {
        val cityId = WidgetStore(context).locationId(id)
        val location = locations.firstOrNull { it.id == cityId }
        val content = content(context, cityId, location)
        val click = if (location == null) configureIntent(context, id) else openAppIntent(context, id, location.id)
        val description = describe(content, useFahrenheit)
        val density = context.resources.displayMetrics.density
        val cellPx = density.roundToInt().coerceAtLeast(2)

        val views = sizes(manager.getAppWidgetOptions(id)).associateWith { size ->
            val width = (size.width * density).roundToInt()
            val height = (size.height * density).roundToInt()
            val png = renderer.png(content, width, height, cellPx, useFahrenheit)
            Log.i(TAG, "Widget $id ${width}x$height px, payload ${png.size} bytes")
            RemoteViews(context.packageName, R.layout.widget_frame).apply {
                setImageViewIcon(R.id.widget_image, Icon.createWithData(png, 0, png.size))
                setContentDescription(R.id.widget_image, description)
                setOnClickPendingIntent(R.id.widget_root, click)
            }
        }
        manager.updateAppWidget(id, views.values.singleOrNull() ?: RemoteViews(views))
    }

    /** The sizes the launcher reports in dp: usually one for portrait and one for landscape. */
    private fun sizes(options: Bundle): List<SizeF> {
        val reported = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            .orEmpty()
            .filter { it.width >= 40f && it.height >= 40f }
            .distinct()
        if (reported.isNotEmpty()) return reported.take(4)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return listOf(SizeF(if (width > 0) width.toFloat() else 160f, if (height > 0) height.toFloat() else 160f))
    }

    private suspend fun content(context: Context, cityId: String?, location: SavedLocation?): WidgetContent {
        if (cityId == null) return WidgetContent.Message("PixelWeather", "Tap to choose a city")
        if (location == null) return WidgetContent.Message("City removed", "Tap to choose another")

        val permitted = repository(context).locationProvider.hasLocationPermission()
        // Without permission the seeded entry was never located, so it is not where the user is.
        val neverLocated = location.latitude == DefaultLocations.losAngeles.latitude &&
            location.longitude == DefaultLocations.losAngeles.longitude
        if (location.isCurrentLocation && !permitted && neverLocated) {
            return WidgetContent.Message("Location off", "Allow location in the app, or pick a city")
        }
        val snapshot = cache(context).getSnapshot(location.id)
            ?: return WidgetContent.Message(location.name, "No data yet. It loads when online.")

        val now = System.currentTimeMillis()
        val elevation = SunCalcService().compute(
            snapshot.location.latitude,
            snapshot.location.longitude,
            snapshot.location.timezoneId
        ).solarElevationDeg
        return WidgetContent.Weather(
            city = snapshot.location.name,
            forecast = widgetForecast(snapshot, now, elevation, ZoneId.systemDefault()),
            note = if (location.isCurrentLocation && !permitted) "Location off" else null
        )
    }

    private fun describe(content: WidgetContent, useF: Boolean): String = when (content) {
        is WidgetContent.Message -> "${content.title}. ${content.detail}"
        is WidgetContent.Weather -> buildString {
            val forecast = content.forecast
            fun temp(value: Int?) = value?.let { formatTemp(it, useF) } ?: "unknown"
            append("${content.city}, ${temp(forecast.tempC)}, ${forecast.conditionLabel}. ")
            append("High ${temp(forecast.highC)}, low ${temp(forecast.lowC)}.")
            content.note?.let { append(" $it.") }
            forecast.updatedLabel?.let { append(" $it.") }
            if (forecast.hours.size > 1) {
                append(" Next hours: ")
                append(forecast.hours.drop(1).take(5).joinToString { "${it.label} ${temp(it.tempC)}" })
                append(".")
            }
            if (forecast.days.size > 1) {
                append(" Next days: ")
                append(forecast.days.drop(1).take(5).joinToString { "${it.label} ${temp(it.lowC)} to ${temp(it.highC)}" })
                append(".")
            }
        }
    }

    private fun openAppIntent(context: Context, widgetId: Int, locationId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setData("pixelweather://widget/$widgetId".toUri())
            .putExtra(MainActivity.EXTRA_LOCATION_ID, locationId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun configureIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, WidgetConfigActivity::class.java)
            .setData("pixelweather://widget/$widgetId/city".toUri())
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return PendingIntent.getActivity(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
