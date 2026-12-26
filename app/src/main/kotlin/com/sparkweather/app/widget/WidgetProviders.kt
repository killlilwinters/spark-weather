package com.sparkweather.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android knows a placed widget by the name of its provider: renaming or removing one takes the widgets
 * off people's home screens. The first three differ only in their default size, and every widget lays
 * itself out by the size it is given. The half-hourly system update redraws from the cache even when offline.
 */
abstract class PixelWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (Widgets.idsWithForecast(context).isNotEmpty()) WidgetWork.ensurePeriodic(context)
        inBackground {
            Widgets.update(context, appWidgetIds)
            if (Widgets.needsFetch(context)) WidgetWork.refreshNow(context)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        Widgets.onWatched()
        inBackground { Widgets.update(context, intArrayOf(appWidgetId)) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetStore(context).remove(appWidgetIds)
        Widgets.forget(appWidgetIds)
        if (Widgets.idsWithForecast(context).isEmpty()) WidgetWork.cancel(context)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        WidgetStore(context).move(oldWidgetIds, newWidgetIds)
    }

    private fun inBackground(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }
}

class SmallWidgetProvider : PixelWidgetProvider()

class MediumWidgetProvider : PixelWidgetProvider()

class LargeWidgetProvider : PixelWidgetProvider()

class DailyWidgetProvider : PixelWidgetProvider()

class DetailsWidgetProvider : PixelWidgetProvider()

class TileWidgetProvider : PixelWidgetProvider()

class MoonWidgetProvider : PixelWidgetProvider()

class WavesWidgetProvider : PixelWidgetProvider()
