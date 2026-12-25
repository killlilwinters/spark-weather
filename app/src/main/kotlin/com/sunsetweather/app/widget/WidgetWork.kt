package com.sunsetweather.app.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sunsetweather.app.widget.Widgets.isElsewhere
import com.sunsetweather.core.data.WeatherCacheDatabase
import com.sunsetweather.core.data.WeatherRepository
import java.util.concurrent.TimeUnit

private const val PeriodicName = "widget-refresh"
private const val NowName = "widget-refresh-now"

/** The app and the worker share the cache, so anything younger than this is not fetched again. */
private const val FreshForMs = 25 * 60_000L

/** Fetches the cities that placed widgets show, then redraws them. */
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val ids = Widgets.placedIds(context)
        if (ids.isEmpty()) {
            WidgetWork.cancel(context)
            return Result.success()
        }
        val cache = WeatherCacheDatabase.get(context)
        val repository = WeatherRepository(context)
        val store = WidgetStore(context)
        val cityIds = ids.map(store::locationId).toSet()
        var failed = false
        // The current location uses the coordinates the app last saved: no background location.
        cache.getSavedLocations().filter { it.id in cityIds }.forEach { location ->
            val snapshot = cache.getSnapshot(location.id)
            val fresh = snapshot != null && !snapshot.isElsewhere(location) &&
                System.currentTimeMillis() - snapshot.fetchedAtEpochMs < FreshForMs
            if (!fresh && repository.refresh(location).isFailure) failed = true
        }
        Widgets.update(context, ids)
        // A periodic run just waits for its next turn; a one-off has no other.
        return if (failed && NowName in tags && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

/** Scheduled only while a widget is placed. WorkManager restores it after a reboot. */
internal object WidgetWork {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(online)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PeriodicName, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun refreshNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(online)
            .addTag(NowName)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NowName, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PeriodicName)
        WorkManager.getInstance(context).cancelUniqueWork(NowName)
    }
}
