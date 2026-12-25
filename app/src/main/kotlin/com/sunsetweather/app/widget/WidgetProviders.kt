package com.sunsetweather.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The three picker entries differ only in their default size; all lay out by the size they are
 * given. The half-hourly system update redraws from the cache even when offline.
 */
abstract class PixelWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetWork.ensurePeriodic(context)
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
    ) = inBackground { Widgets.update(context, intArrayOf(appWidgetId)) }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetStore(context).remove(appWidgetIds)
        if (Widgets.placedIds(context).isEmpty()) WidgetWork.cancel(context)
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
