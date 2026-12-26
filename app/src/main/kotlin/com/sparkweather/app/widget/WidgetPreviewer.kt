package com.sparkweather.app.widget

import android.content.Context
import android.util.SizeF
import android.widget.RemoteViews
import com.sparkweather.app.ContextStrings
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation

/** Makes the very views a launcher would get, for a widget that is still being set up. Off the main thread. */
internal class WidgetPreviewer(private val widgetId: Int, private val context: Context, prefs: AppPreferences, private val kind: WidgetKind, private val size: SizeF) {
    private val units = prefs.unitFormat(ContextStrings(context))
    private val classic by lazy { WidgetRenderer(context, units) }
    private val studio by lazy { WidgetStudio(context, prefs, units) }

    suspend fun still(location: SavedLocation, settings: WidgetSettings): RemoteViews {
        val look = settings.look(kind) ?: return Widgets.classicPreview(context, classic, location, size, units)
        val items = settings.items(kind)
        return studio.views(kind, subject(location, items), look, items, size, click = null)
    }

    /** The same with its film, or null for a widget that stands still or once [isWanted] says no. */
    suspend fun moving(location: SavedLocation, settings: WidgetSettings, isWanted: () -> Boolean): RemoteViews? {
        val look = settings.look(kind) ?: return null
        val items = settings.items(kind)
        val subject = subject(location, items)
        if (!studio.isMoving(kind, subject, settings)) return null
        val making = studio.making(kind, subject, look, items, size) ?: return null
        // Here in front the phone's fast cores work on it, so the widget takes it over as far as it has come
        Widgets.offer = FilmOffer(widgetId, studio.filmContent(kind, subject, items, settings), size, making)
        return if (making.goOn(isUrgent = { true }, isWanted)) making.views(click = null) else null
    }

    private suspend fun subject(location: SavedLocation, items: List<TileMetric>): WidgetSubject =
        Widgets.problem(context, location.id, location, units.strings)?.let { WidgetSubject.Message(it.title, it.detail) }
            ?: studio.subject(kind, items, location)
}
