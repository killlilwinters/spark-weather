package com.sparkweather.app.widget

import android.app.ActivityManager
import android.app.PendingIntent
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.drawable.Icon
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import com.sparkweather.app.R
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.displayLocationName
import com.sparkweather.app.zoneOf
import com.sparkweather.core.data.DetailRepository
import com.sparkweather.core.data.DeviceLocationProvider
import com.sparkweather.core.data.MoonAstronomy
import com.sparkweather.core.data.SunCalcService
import com.sparkweather.core.data.WeatherCacheDatabase
import com.sparkweather.core.data.withWavesOf
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.TypographyMode
import com.sparkweather.core.shaders.SeaLight
import java.time.ZoneId
import kotlin.math.roundToInt

/** Makes widgets in the new looks out of what is stored on the phone. Nothing here touches the network. */
internal class WidgetStudio(private val context: Context, prefs: AppPreferences, val units: UnitFormat) {
    private val density = context.resources.displayMetrics.density
    private val strings = units.strings
    private val is24Hour = DateFormat.is24HourFormat(context)
    val painter = WidgetPainter(
        WidgetGlyphs(AndroidWidgetOutlines(context)),
        units,
        WidgetSurroundings(
            density = density,
            pixelSizePx = prefs.pixelSizePx,
            isEasyToRead = prefs.typographyMode == TypographyMode.HYBRID_PIXEL_SANS,
            increaseContrast = prefs.increaseContrast,
            reduceTransparency = prefs.reduceTransparency,
            isWallpaperBright = isWallpaperBright(context),
            // As round as the other widgets on this phone
            cornerDp = (context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) / density).coerceIn(LEAST_CORNER_DP, MOST_CORNER_DP)
        )
    )

    /** Whether there is no sea near [location], which is something else than not knowing yet. */
    suspend fun isInland(location: SavedLocation): Boolean =
        WeatherCacheDatabase.get(context).getSnapshot(location.id)?.withWavesOf(location)?.waves?.isCoastal == false

    /** What [location] has to show in a widget of this [kind] right now. */
    suspend fun subject(kind: WidgetKind, items: List<TileMetric>, location: SavedLocation, nowMs: Long = System.currentTimeMillis()): WidgetSubject {
        if (kind == WidgetKind.MOON) return WidgetSubject.Moon(location, zoneOf(location.timezoneId), nowMs, is24Hour)
        val city = strings.displayLocationName(location)
        val snapshot = WeatherCacheDatabase.get(context).getSnapshot(location.id)?.withWavesOf(location)
            ?: return WidgetSubject.Message(city, strings.get(R.string.widget_no_data_detail))
        if (kind == WidgetKind.WAVES && snapshot.waves?.isCoastal == false) {
            return WidgetSubject.Message(strings.get(R.string.widget_no_sea, city), strings.get(R.string.widget_choose_another))
        }
        val place = snapshot.location
        val sun = SunCalcService()
        val astronomy = sun.compute(place.latitude, place.longitude, place.timezoneId)
        val reading = widgetReading(
            snapshot, nowMs, astronomy, sun.sunEvents(place.latitude, place.longitude, place.timezoneId),
            ZoneId.systemDefault(), strings, is24Hour
        )
        val nowSec = nowMs / 1000
        val moon = MoonAstronomy(place.latitude, place.longitude, zoneOf(place.timezoneId))
        val isUnlocated = location.isCurrentLocation && !DeviceLocationProvider(context).hasLocationPermission()
        return WidgetSubject.Weather(
            city = strings.displayLocationName(place),
            reading = reading,
            note = if (isUnlocated) strings.get(R.string.widget_location_off) else null,
            nowMs = nowMs,
            is24Hour = is24Hour,
            isCurrentLocation = location.isCurrentLocation,
            normals = if (TileMetric.AVERAGES in items) DetailRepository.onlyStored(context).loadClimate(location).getOrNull() else null,
            seaLight = if (kind == WidgetKind.WAVES) SeaLight.of(reading.scene, moon.altitudeDeg(nowSec).toFloat(), moon.illumination(nowSec).toFloat()) else null
        )
    }

    fun picture(kind: WidgetKind, subject: WidgetSubject, look: WidgetLook, items: List<TileMetric>, size: SizeF): WidgetPicture =
        painter.draw(kind, subject, look, items, (size.width * density).roundToInt(), (size.height * density).roundToInt())

    /** Whether widgets may move at all right now. Android tells no widget when this changes: the next update asks again. */
    private val mayMove = !prefs.reduceMotion && !context.getSystemService(PowerManager::class.java).isPowerSaveMode &&
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    /** What all widgets have in common and their films depend on. */
    val style: Any = listOf(prefs.pixelSizePx, prefs.typographyMode, prefs.increaseContrast, prefs.reduceTransparency, prefs.distanceUnit, is24Hour, strings.locale)

    /** Whether this widget has a film, which takes seconds to make. */
    fun isMoving(kind: WidgetKind, subject: WidgetSubject, settings: WidgetSettings): Boolean =
        mayMove && kind == WidgetKind.WAVES && !settings.isStill && subject is WidgetSubject.Weather && subject.reading.waveHeightM != null

    /** Everything a film depends on but its place, see [FilmStamp.content]. */
    fun filmContent(kind: WidgetKind, subject: WidgetSubject, items: List<TileMetric>, settings: WidgetSettings): Int {
        val weather = subject as? WidgetSubject.Weather
        return listOf(
            settings.encode(), style, describeWidget(kind, subject, items, units), weather?.reading?.shown?.waves?.checkedAtMs,
            weather?.seaLight?.let(FilmStamp::lightStep)
        ).hashCode()
    }

    fun views(
        kind: WidgetKind,
        subject: WidgetSubject,
        look: WidgetLook,
        items: List<TileMetric>,
        size: SizeF,
        click: PendingIntent?
    ): RemoteViews {
        val picture = picture(kind, subject, look, items, size)
        val content = picture.content
        // The colors of a tinted widget are in its layout, so they follow the wallpaper without waking the app
        return RemoteViews(context.packageName, if (content == null) R.layout.widget_frame else R.layout.widget_tinted).apply {
            show(R.id.widget_image, content ?: picture.ground, picture)
            if (content != null) show(R.id.widget_ground, picture.ground, picture)
            setContentDescription(R.id.widget_image, describeWidget(kind, subject, items, units))
            if (click != null) setOnClickPendingIntent(R.id.widget_root, click)
        }
    }

    /** Begins a film, or null if there is nothing that moves. Quick: the work is in [Making.goOn]. */
    fun making(kind: WidgetKind, subject: WidgetSubject, look: WidgetLook, items: List<TileMetric>, size: SizeF): Making? {
        val picture = painter.draw(kind, subject, look, items, (size.width * density).roundToInt(), (size.height * density).roundToInt(), isMoving = true)
        return picture.film?.let { Making(picture, it, look.material == WidgetMaterial.TINTED, describeWidget(kind, subject, items, units)) }
    }

    /**
     * A film on its way. Android stops work in the background whenever it likes, on a warm phone after
     * seconds, so it can be left at any picture and gone on with later.
     */
    inner class Making(private val picture: WidgetPicture, private val film: WidgetFilm, private val isTinted: Boolean, private val description: String) {
        private val frames = ArrayList<ByteArray>()
        private var painters = 1
        private val coming = film.frames { painters }.iterator()
        private var spentNs = 0L

        @Synchronized
        fun isReady() = frames.size == SeaWindow.FRAMES

        /** Works until the film is ready, and true then, or until it is not wanted ([isWanted]) any more. [isUrgent]: somebody waits for it. */
        @Synchronized
        fun goOn(isUrgent: () -> Boolean, isWanted: () -> Boolean): Boolean {
            if (isReady()) return true
            val started = System.nanoTime()
            // Asked anew for each picture: the setup screen, or the app, may have gone meanwhile
            while (frames.size < SeaWindow.FRAMES && isWanted()) paced(isUrgent()) { threads ->
                painters = threads
                frames += coming.next()
            }
            spentNs += System.nanoTime() - started
            Log.i(TAG, "${film.width}x${film.height} px film, ${frames.size} of ${SeaWindow.FRAMES}, ${frames.sumOf { it.size } / 1024} KB, made in ${spentNs / 1_000_000} ms by $painters")
            return isReady()
        }

        /** What the launcher gets, once it is ready. */
        fun views(click: PendingIntent?): RemoteViews {
            // See PalettePng.padded: a few small pictures may go as they are
            val least = if (frames.sumOf { it.size } > MOST_INLINE_BYTES) SHARED_FROM_BYTES else 0
            val all = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            frames.forEachIndexed { i, frame ->
                val png = PalettePng.padded(frame, least)
                all.addItem(i.toLong(), RemoteViews(context.packageName, if (isTinted) R.layout.widget_film_frame_tinted else R.layout.widget_film_frame).apply {
                    setImageViewIcon(R.id.widget_image, Icon.createWithData(png, 0, png.size))
                })
            }
            return RemoteViews(context.packageName, if (isTinted) R.layout.widget_film_tinted else R.layout.widget_film).apply {
                show(R.id.widget_ground, picture.ground, picture)
                show(R.id.widget_image, checkNotNull(picture.content), picture)
                setRemoteAdapter(R.id.widget_film, all.build())
                fun margin(side: Int, px: Int) = setViewLayoutMargin(R.id.widget_film, side, px.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                margin(RemoteViews.MARGIN_LEFT, film.left)
                margin(RemoteViews.MARGIN_TOP, film.top)
                margin(RemoteViews.MARGIN_RIGHT, picture.width - film.left - film.width)
                margin(RemoteViews.MARGIN_BOTTOM, picture.height - film.top - film.height)
                setContentDescription(R.id.widget_image, description)
                if (click != null) setOnClickPendingIntent(R.id.widget_root, click)
            }
        }
    }

    /** While the app itself is on the screen, a film for the home screen must not cost it a frame. */
    private fun <T> paced(isUrgent: Boolean, make: (painters: Int) -> T): T {
        if (isUrgent || !isInFront()) return make((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
        val thread = Process.myTid()
        val usual = Process.getThreadPriority(thread)
        // Any lower, and Android would put it on a tenth of one core
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE)
        return try {
            make(1)
        } finally {
            Process.setThreadPriority(usual)
        }
    }

    private fun isInFront(): Boolean = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        .importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    private fun RemoteViews.show(view: Int, pixels: IntArray, picture: WidgetPicture) {
        val image = encode(pixels, picture.width, picture.height)
        Log.i(TAG, "${picture.width}x${picture.height} px, payload ${image.size} bytes")
        setImageViewIcon(view, Icon.createWithData(image, 0, image.size))
    }

    companion object {
        private const val TAG = "PixelWidgets"
        /** A message between apps holds a megabyte for all that is under way, and only half of one to a launcher. */
        private const val MOST_INLINE_BYTES = 150 * 1024

        /** Android shares the memory of anything larger than 16 KB instead. */
        private const val SHARED_FROM_BYTES = 16 * 1024 + 64
        private const val LEAST_CORNER_DP = 16f
        private const val MOST_CORNER_DP = 28f

        /** Android tells this without showing the wallpaper itself. Where it does not, the glass is made for a dark one. */
        fun isWallpaperBright(context: Context): Boolean = runCatching {
            val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        }.getOrDefault(false)
    }
}
