package com.sparkweather.app

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sparkweather.core.data.millisUntilReadingChanges
import com.sparkweather.core.data.readAt
import com.sparkweather.core.data.withNewestWaves
import com.sparkweather.core.data.withWavesOf
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How long the sun and moon are left where they were: not worth working out again on every return. */
private const val SKY_HOLDS_SEC = 5 * 60L

/**
 * The cities' forecasts as they read now. The fetched ones are kept beside them, as every later
 * reading starts from those. Call from the main thread.
 */
@Stable
internal class PresentSnapshots(
    fetched: Map<String, WeatherSnapshot>,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val stored = HashMap(fetched)
    private val present = mutableStateMapOf<String, WeatherSnapshot>().apply {
        fetched.forEach { (id, snapshot) -> put(id, snapshot.readAt(now())) }
    }

    /** What the screens show. */
    val shown: Map<String, WeatherSnapshot> get() = present

    /** As it was fetched: what its age and its place are judged by. */
    fun fetched(id: String): WeatherSnapshot? = stored[id]

    /** A new forecast, or the empty sky of a city that has none yet, its sun and moon those of now. */
    operator fun set(id: String, snapshot: WeatherSnapshot) {
        // Its waves may have arrived while the weather was on its way
        val whole = snapshot.withNewestWaves(stored[id]?.waves)
        stored[id] = whole
        present[id] = whole.readAt(now())
    }

    /** Waves come after the weather, from a server of their own. Nothing for a city that is gone. */
    fun addWaves(id: String, waves: WaveForecast) = change(id) { it.withNewestWaves(waves) }

    /** A city is at [place] now: the waves of a coast it has left are not shown until new ones arrive. */
    fun moveTo(place: SavedLocation) = change(place.id) { it.withWavesOf(place) }

    private fun change(id: String, change: (WeatherSnapshot) -> WeatherSnapshot) {
        val old = stored[id] ?: return
        val new = change(old)
        if (new === old) return
        stored[id] = new
        present[id]?.let { present[id] = it.copy(waves = new.waves) }
    }

    fun remove(id: String) {
        stored.remove(id)
        present.remove(id)
    }

    /**
     * Reads every forecast again. [withSky] works out the sun and moon, away from the main thread, and
     * nothing is changed before [awaitRest] returns, so that no page changes while it moves.
     */
    suspend fun moveOn(withSky: (WeatherSnapshot) -> WeatherSnapshot, awaitRest: suspend () -> Unit) {
        val asked = HashMap(stored)
        val before = HashMap(present)
        val nowMs = now()
        val changed = withContext(Dispatchers.Default) {
            asked.mapNotNull { (id, snapshot) ->
                val old = before[id] ?: return@mapNotNull null
                val isSkyRecent = nowMs / 1000 - old.astronomy.nowEpochSec in 0 until SKY_HOLDS_SEC
                if (isSkyRecent && snapshot.readAt(nowMs, old.astronomy, old.sunEvents) == old) null
                else id to withSky(snapshot).let { it.readAt(nowMs, it.astronomy, it.sunEvents) }
            }
        }
        if (changed.isEmpty()) return
        awaitRest()
        changed.forEach { (id, reading) ->
            val old = asked[id] ?: return@forEach
            val latest = stored[id] ?: return@forEach
            // A download or a removal in the meantime is newer than what was worked out. Waves that came
            // alone are not: they go with the reading.
            if (latest === old || latest.copy(waves = old.waves) == old) present[id] = reading.copy(waves = latest.waves)
        }
    }

    /** How long until one of them reads differently. */
    fun millisUntilChange(): Long {
        val nowMs = now()
        return stored.values.minOfOrNull { it.millisUntilReadingChanges(nowMs) } ?: (60 * 60_000L)
    }
}

/** Moves [snapshots] on at every return to the app, and on the hour while it is open. */
@Composable
internal fun ReadForecastsForNow(
    snapshots: PresentSnapshots,
    pager: PagerState,
    withSky: (WeatherSnapshot) -> WeatherSnapshot
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, snapshots) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                snapshots.moveOn(withSky) { pager.awaitRest() }
                // Past the boundary for certain, and never a busy loop
                delay(snapshots.millisUntilChange().coerceAtLeast(1_000L) + 50L)
            }
        }
    }
}

/** When the forecast on a page was saved, for a page that no longer shows measured conditions. */
internal fun savedNote(
    fetchedAtMs: Long,
    nowMs: Long,
    zone: ZoneId,
    is24Hour: Boolean,
    strings: AppStrings
): String {
    val fetched = Instant.ofEpochMilli(fetchedAtMs).atZone(zone)
    val clock = clockLabel(fetched.toEpochSecond(), zone, is24Hour)
    val isToday = fetched.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val saved = if (isToday) clock else "${strings.shortDate(fetched.toLocalDate())}, $clock"
    return strings.get(R.string.status_saved_forecast, saved)
}
