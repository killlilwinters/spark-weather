package com.sparkweather.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.net.toUri
import com.sparkweather.app.AppStrings
import com.sparkweather.app.ContextStrings
import com.sparkweather.app.MainActivity
import com.sparkweather.app.R
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.app.displayLocationName
import com.sparkweather.core.data.DeviceLocationProvider
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.SunCalcService
import com.sparkweather.core.data.WeatherCacheDatabase
import com.sparkweather.core.data.isAwayFrom
import com.sparkweather.core.data.withWavesOf
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.formatTemp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Draws the placed widgets from the app's own cache. Nothing here touches the network. */
internal object Widgets {
    private const val TAG = "PixelWidgets"
    private const val TABLET_DP = 600
    private const val WATCHED_MS = 60_000L
    private val lock = Mutex()

    /**
     * The film each widget should have and does not have yet. One that was begun for something else is no
     * longer wanted, and one that Android has interrupted is gone on with from here.
     */
    private val wantedFilms = ConcurrentHashMap<Int, Film>()

    /** What the setup screen has made for its preview. */
    @Volatile
    var offer: FilmOffer? = null

    /** Until when somebody is likely to look at a widget and wait for it to move. */
    @Volatile
    private var watchedUntilMs = 0L
    private val isWatched get() = SystemClock.elapsedRealtime() < watchedUntilMs

    /** To be called when the user has placed, changed or resized a widget. The forecast may come only after that. */
    fun onWatched() {
        watchedUntilMs = SystemClock.elapsedRealtime() + WATCHED_MS
    }

    /** Whatever else changes, the names of these classes and that they are here must not. */
    val providers = listOf(
        SmallWidgetProvider::class.java to WidgetKind.FORECAST,
        MediumWidgetProvider::class.java to WidgetKind.FORECAST,
        LargeWidgetProvider::class.java to WidgetKind.FORECAST,
        DailyWidgetProvider::class.java to WidgetKind.DAILY,
        DetailsWidgetProvider::class.java to WidgetKind.DETAILS,
        TileWidgetProvider::class.java to WidgetKind.TILE,
        MoonWidgetProvider::class.java to WidgetKind.MOON,
        WavesWidgetProvider::class.java to WidgetKind.WAVES
    )

    fun placedIds(context: Context): IntArray = placed(context) { true }

    /** The Moon is worked out on the phone, so its widgets need nothing from any server. */
    fun idsWithForecast(context: Context): IntArray = placed(context) { it != WidgetKind.MOON }

    fun idsThatMove(context: Context): IntArray = placed(context) { it == WidgetKind.WAVES }

    private fun placed(context: Context, isWanted: (WidgetKind) -> Boolean): IntArray {
        val manager = AppWidgetManager.getInstance(context) ?: return IntArray(0)
        return providers.filter { isWanted(it.second) }
            .flatMap { manager.getAppWidgetIds(ComponentName(context, it.first)).asList() }.toIntArray()
    }

    fun kindOf(context: Context, id: Int): WidgetKind {
        val name = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(id)?.provider?.className
        return providers.firstOrNull { it.first.name == name }?.second ?: WidgetKind.FORECAST
    }

    /** Stops whatever is being made for widgets that are gone. */
    fun forget(ids: IntArray) = ids.forEach(wantedFilms::remove)

    suspend fun updateAll(context: Context) = update(context, placedIds(context))

    /**
     * Draws the widgets with these [ids]. A film takes seconds, which is more than Android gives to whoever
     * calls for an update, so only [WidgetFilmWorker] asks for them [withFilms]. Otherwise it is sent for,
     * and meanwhile a widget goes on with the film it has, or shows a still picture.
     */
    suspend fun update(context: Context, ids: IntArray, withFilms: Boolean = false) = withContext(Dispatchers.Default) {
        if (ids.isEmpty()) return@withContext
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app) ?: return@withContext
        val films = ArrayList<Film>()
        lock.withLock {
            val locations = WeatherCacheDatabase.get(app).getSavedLocations()
            val prefs = PreferencesRepository(app).preferences.first()
            val units = prefs.unitFormat(ContextStrings(app))
            val renderer = WidgetRenderer(app, units)
            val studio by lazy { WidgetStudio(app, prefs, units) }
            val store = WidgetStore(app)
            ids.forEach { id ->
                runCatching {
                    val kind = kindOf(app, id)
                    val settings = store.settings(id)
                    val look = settings.look(kind)
                    if (look == null) draw(app, manager, renderer, id, locations, units)
                    else draw(app, manager, studio, id, kind, look, settings, locations)?.let { films += it }
                }
                    .onFailure { Log.w(TAG, "Widget $id not drawn", it) }
            }
        }
        if (films.isEmpty()) return@withContext
        if (!withFilms) return@withContext WidgetWork.film(app, isWatched)
        // Without the lock, or whoever has a few pictures to draw would wait for seconds
        val job = currentCoroutineContext().job
        films.forEach { film ->
            runCatching {
                fun isWanted() = wantedFilms[film.id] === film
                val views = film.make { job.isActive && isWanted() } ?: return@runCatching
                lock.withLock {
                    if (!isWanted()) return@withLock
                    film.show(views)
                    wantedFilms.remove(film.id)
                }
            }.onFailure { Log.w(TAG, "No film", it) }
            job.ensureActive()
        }
    }

    /** True when a placed widget's city has nothing cached, or the cache is for a place it has left. */
    suspend fun needsFetch(context: Context): Boolean {
        val locations = WeatherCacheDatabase.get(context).getSavedLocations()
        val store = WidgetStore(context)
        return idsWithForecast(context).any { id ->
            val location = locations.firstOrNull { it.id == store.locationId(id) } ?: return@any false
            val snapshot = WeatherCacheDatabase.get(context).getSnapshot(location.id)
            snapshot == null || snapshot.location.isAwayFrom(location)
        }
    }

    private suspend fun draw(
        context: Context,
        manager: AppWidgetManager,
        renderer: WidgetRenderer,
        id: Int,
        locations: List<SavedLocation>,
        units: UnitFormat
    ) {
        val strings = units.strings
        val cityId = WidgetStore(context).locationId(id)
        val location = locations.firstOrNull { it.id == cityId }
        val content = content(context, cityId, location, strings)
        val click = if (location == null) configureIntent(context, id) else openAppIntent(context, id, location.id)
        val description = describeWidget(content, units)
        val density = context.resources.displayMetrics.density
        val cellPx = density.roundToInt().coerceAtLeast(2)

        val views = sizes(manager.getAppWidgetOptions(id)).associateWith { size ->
            val width = (size.width * density).roundToInt()
            val height = (size.height * density).roundToInt()
            val image = renderer.encode(content, width, height, cellPx, units.useFahrenheit)
            Log.i(TAG, "Widget $id ${width}x$height px, payload ${image.size} bytes")
            RemoteViews(context.packageName, R.layout.widget_frame).apply {
                setImageViewIcon(R.id.widget_image, Icon.createWithData(image, 0, image.size))
                setContentDescription(R.id.widget_image, description)
                setOnClickPendingIntent(R.id.widget_root, click)
            }
        }
        manager.updateAppWidget(id, views.values.singleOrNull() ?: RemoteViews(views))
    }

    /** The drawing of version 1.2 for the preview of the setup screen, where nothing is to be tapped. */
    suspend fun classicPreview(context: Context, renderer: WidgetRenderer, location: SavedLocation, size: SizeF, units: UnitFormat): RemoteViews {
        val density = context.resources.displayMetrics.density
        val content = content(context, location.id, location, units.strings)
        val image = renderer.encode(
            content, (size.width * density).roundToInt(), (size.height * density).roundToInt(),
            density.roundToInt().coerceAtLeast(2), units.useFahrenheit
        )
        return RemoteViews(context.packageName, R.layout.widget_frame).apply {
            setImageViewIcon(R.id.widget_image, Icon.createWithData(image, 0, image.size))
        }
    }

    /** The size a placed widget has on an upright phone, in dp. */
    fun uprightSize(context: Context, id: Int): SizeF {
        val options = AppWidgetManager.getInstance(context)?.getAppWidgetOptions(id) ?: Bundle()
        val sizes = sizes(options)
        return upright(options, sizes) ?: sizes.first()
    }

    /** The same in one of the looks that came after version 1.2. Returns what is left to do for a widget that moves. */
    private suspend fun draw(
        context: Context,
        manager: AppWidgetManager,
        studio: WidgetStudio,
        id: Int,
        kind: WidgetKind,
        look: WidgetLook,
        settings: WidgetSettings,
        locations: List<SavedLocation>
    ): Film? {
        val items = settings.items(kind)
        val cityId = WidgetStore(context).locationId(id)
        val location = locations.firstOrNull { it.id == cityId }
        val strings = studio.units.strings
        val problem = problem(context, cityId, location, strings)
        val subject = problem?.let { WidgetSubject.Message(it.title, it.detail) } ?: studio.subject(kind, items, checkNotNull(location))
        // A widget of the sea in a city without one is set up anew, not opened
        val isMisplaced = location == null || subject is WidgetSubject.Message && kind == WidgetKind.WAVES && problem == null && studio.isInland(location)
        val click = if (isMisplaced) configureIntent(context, id) else openAppIntent(context, id, checkNotNull(location).id)
        val options = manager.getAppWidgetOptions(id)
        val sizes = sizes(options)
        fun views(moving: Map<SizeF, WidgetStudio.Making> = emptyMap()): RemoteViews {
            val views = sizes.associateWith { moving[it]?.views(click) ?: studio.views(kind, subject, look, items, it, click) }
            return views.values.singleOrNull() ?: RemoteViews(views)
        }
        if (!studio.isMoving(kind, subject, settings)) {
            wantedFilms.remove(id)
            WidgetStore(context).setFilmStamp(id, null)
            manager.updateAppWidget(id, views())
            return null
        }
        // Android forgets what widgets show when the phone starts and when the app is updated
        val store = WidgetStore(context)
        val stamp = FilmStamp(
            place = listOf(
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime,
                sizes
            ).hashCode(),
            content = studio.filmContent(kind, subject, items, settings)
        )
        val shown = FilmStamp.decode(store.filmStamp(id))
        if (stamp == shown) {
            wantedFilms.remove(id)
            return null
        }
        wantedFilms[id]?.takeIf { it.stamp == stamp }?.let { return it }
        val offered = offer?.takeIf { it.widgetId == id && it.content == stamp.content }
        val filmed = moving(context, options, sizes)
        if (offered != null && offered.making.isReady() && filmed == setOf(offered.size)) {
            wantedFilms.remove(id)
            manager.updateAppWidget(id, views(mapOf(offered.size to offered.making)))
            store.setFilmStamp(id, stamp.encode())
            return null
        }
        // A widget that already moves goes on until its new film is ready
        if (shown?.place != stamp.place) {
            manager.updateAppWidget(id, views())
            store.setFilmStamp(id, null)
        }
        val makings by lazy {
            filmed.mapNotNull { size ->
                (offered?.takeIf { it.size == size }?.making ?: studio.making(kind, subject, look, items, size))?.let { size to it }
            }.toMap()
        }
        return Film(
            id = id,
            stamp = stamp,
            make = { isWanted -> if (makings.values.all { it.goOn(::isWatched, isWanted) }) views(makings) else null },
            show = {
                manager.updateAppWidget(id, it)
                store.setFilmStamp(id, stamp.encode())
            }
        ).also { wantedFilms[id] = it }
    }

    /** A widget that is to move, once somebody has the time to [make] its film. That is null if it was told to stop. */
    private class Film(val id: Int, val stamp: FilmStamp, val make: (isWanted: () -> Boolean) -> RemoteViews?, val show: (RemoteViews) -> Unit)

    /**
     * The sizes worth a film. Launchers report one for upright and one for sideways, and a phone's home
     * screen hardly ever turns; the picture for the other way stands still.
     */
    private fun moving(context: Context, options: Bundle, sizes: List<SizeF>): Set<SizeF> =
        if (context.resources.configuration.smallestScreenWidthDp >= TABLET_DP) sizes.take(2).toSet()
        else setOfNotNull(upright(options, sizes))

    private fun upright(options: Bundle, sizes: List<SizeF>): SizeF? {
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        return sizes.minByOrNull { hypot(it.width - width, it.height - height) }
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

    private suspend fun content(
        context: Context,
        cityId: String?,
        location: SavedLocation?,
        strings: AppStrings
    ): WidgetContent {
        problem(context, cityId, location, strings)?.let { return it }
        checkNotNull(location)
        val permitted = DeviceLocationProvider(context).hasLocationPermission()
        val snapshot = WeatherCacheDatabase.get(context).getSnapshot(location.id)?.withWavesOf(location)
            ?: return WidgetContent.Message(strings.displayLocationName(location), strings.get(R.string.widget_no_data_detail))

        val now = System.currentTimeMillis()
        val sun = SunCalcService().compute(
            snapshot.location.latitude,
            snapshot.location.longitude,
            snapshot.location.timezoneId
        )
        return WidgetContent.Weather(
            city = strings.displayLocationName(snapshot.location),
            forecast = widgetForecast(
                snapshot,
                now,
                sun.solarElevationDeg,
                ZoneId.systemDefault(),
                strings,
                sun.solarAzimuthDeg,
                is24Hour = DateFormat.is24HourFormat(context)
            ),
            note = if (location.isCurrentLocation && !permitted) strings.get(R.string.widget_location_off) else null
        )
    }

    /** The first city that a widget of this [kind] has something to show for: one that is known, and for the waves one with a sea. */
    suspend fun cityFor(context: Context, kind: WidgetKind, locations: List<SavedLocation>, strings: AppStrings): SavedLocation? {
        val cache = WeatherCacheDatabase.get(context)
        return locations.filter { problem(context, it.id, it, strings) == null }
            .firstOrNull { kind != WidgetKind.WAVES || cache.getSnapshot(it.id)?.withWavesOf(it)?.waves?.isCoastal == true }
    }

    /** Why there is no weather to show at all, or null. */
    fun problem(context: Context, cityId: String?, location: SavedLocation?, strings: AppStrings): WidgetContent.Message? {
        if (cityId == null) {
            return WidgetContent.Message(strings.get(R.string.widget_app_name), strings.get(R.string.widget_choose_city))
        }
        if (location == null) {
            return WidgetContent.Message(strings.get(R.string.widget_city_removed), strings.get(R.string.widget_choose_another))
        }
        // Without permission the seeded entry was never located, so it is not where the user is.
        val neverLocated = location.latitude == DefaultLocations.losAngeles.latitude &&
            location.longitude == DefaultLocations.losAngeles.longitude
        if (location.isCurrentLocation && neverLocated && !DeviceLocationProvider(context).hasLocationPermission()) {
            return WidgetContent.Message(
                strings.get(R.string.widget_location_off),
                strings.get(R.string.widget_location_off_detail)
            )
        }
        return null
    }

    private fun openAppIntent(context: Context, widgetId: Int, locationId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setData("sparkweather://widget/$widgetId".toUri())
            .putExtra(MainActivity.EXTRA_LOCATION_ID, locationId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun configureIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, WidgetConfigActivity::class.java)
            .setData("sparkweather://widget/$widgetId/city".toUri())
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return PendingIntent.getActivity(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** What a screen reader says for a widget. */
internal fun describeWidget(content: WidgetContent, units: UnitFormat): String = when (content) {
    is WidgetContent.Message -> "${content.title}. ${content.detail}"
    is WidgetContent.Weather -> buildString {
        val strings = units.strings
        val forecast = content.forecast
        val unknown = strings.get(R.string.unknown)
        fun temp(value: Int?) = value?.let { formatTemp(it, units.useFahrenheit) } ?: unknown
        val summary = strings.get(
            R.string.widget_cd_summary,
            content.city,
            temp(forecast.tempC),
            forecast.conditionLabel,
            temp(forecast.highC),
            temp(forecast.lowC)
        )
        val waves = forecast.waveHeightM?.let { strings.get(R.string.widget_cd_waves, units.waveHeight(it)) }
        append(if (waves == null) summary else strings.get(R.string.sentence_after_sentence, summary, waves))
        content.note?.let { append(" $it.") }
        forecast.updatedLabel?.let { append(" $it.") }
        if (forecast.hours.size > 1) {
            val hoursList = forecast.hours.drop(1).take(5).joinToString { "${it.label} ${temp(it.tempC)}" }
            append(" ")
            append(strings.get(R.string.widget_cd_next_hours, hoursList))
        }
        if (forecast.days.size > 1) {
            val daysList = forecast.days.drop(1).take(5).joinToString {
                strings.get(R.string.widget_cd_day_range, it.label, temp(it.lowC), temp(it.highC))
            }
            append(" ")
            append(strings.get(R.string.widget_cd_next_days, daysList))
        }
    }
}

/** A film that the setup screen has begun, and what it is of. */
internal class FilmOffer(val widgetId: Int, val content: Int, val size: SizeF, val making: WidgetStudio.Making)
