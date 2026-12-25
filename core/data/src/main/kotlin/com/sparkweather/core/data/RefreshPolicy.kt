package com.sparkweather.core.data

import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSnapshot
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max

/** Open-Meteo's current values change every 15 minutes: asking sooner brings nothing new. */
const val REFRESH_AGE_MS = 15 * 60_000L

/** The wait after a first failure. It doubles with each further one, up to [REFRESH_AGE_MS]. */
private const val FIRST_RETRY_MS = 60_000L

/** A refusal that names its hourly or daily limit is not over in a minute. */
private const val NAMED_LIMIT_RETRY_MS = 60 * 60_000L

/** No server is believed for longer. */
private const val DAY_MS = 86_400_000L

/** About 5 km: nearer than that it is the same forecast. */
private const val SAME_PLACE_DEG = 0.05

/** Whether these two are far enough apart for the weather of one not to be the other's. */
fun SavedLocation.isAwayFrom(other: SavedLocation): Boolean =
    abs(latitude - other.latitude) > SAME_PLACE_DEG || abs(longitude - other.longitude) > SAME_PLACE_DEG

/**
 * How long until [place]'s forecast should be asked for although nobody asked; 0 is now.
 * [stored] is the one the phone has, as fetched, and nothing is asked before [heldUntilMs].
 */
internal fun millisUntilRefresh(place: SavedLocation, stored: WeatherSnapshot?, heldUntilMs: Long, nowMs: Long): Long {
    val dueIn = when {
        stored == null || stored.fetchedAtEpochMs <= 0L -> 0L
        stored.location.isAwayFrom(place) -> 0L
        // Saved by a version that kept a single day of hours, without the figures of each
        stored.hourly.firstOrNull()?.wmoCode == null -> 0L
        else -> {
            val age = nowMs - stored.fetchedAtEpochMs
            // A negative age means the clock was set back, and then nobody knows how old it is
            if (age in 0 until REFRESH_AGE_MS) REFRESH_AGE_MS - age else 0L
        }
    }
    return max(dueIn, heldUntilMs - nowMs)
}

/**
 * Which forecasts may be asked for without the user: it remembers what is being asked for and what
 * failed. A refresh the user asks for does not consult it. Call from the main thread.
 */
class RefreshGate {
    private class Hold(val strikes: Int, val untilMs: Long)

    private val asking = HashMap<String, Int>()
    private val ofCity = HashMap<String, Hold>()

    /** After a refusal or without a connection no city can be answered, so all of them wait. */
    private var ofAll: Hold? = null

    fun started(id: String) {
        asking.merge(id, 1, Int::plus)
    }

    fun ended(id: String) {
        asking.computeIfPresent(id) { _, count -> (count - 1).takeIf { it > 0 } }
    }

    fun isAsking(id: String): Boolean = id in asking

    fun succeeded(id: String) {
        ofCity.remove(id)
        ofAll = null
    }

    fun failed(id: String, error: Throwable, nowMs: Long) {
        ofCity[id] = next(ofCity[id], error, nowMs)
        val isForAll = when (error) {
            is OpenMeteoHttpException -> error.code == 429 || error.code >= 500
            else -> error is IOException
        }
        // Requests that were out side by side and fail together count once
        val running = ofAll?.takeIf { nowMs < it.untilMs }
        if (isForAll && running == null) ofAll = next(ofAll, error, nowMs)
    }

    /** The city is somewhere else now: what failed for the old place says nothing about this one. */
    fun moved(id: String) {
        ofCity.remove(id)
    }

    /** As the plain [millisUntilRefresh]; a request already out counts as just made. */
    fun millisUntilRefresh(place: SavedLocation, stored: WeatherSnapshot?, nowMs: Long): Long {
        if (isAsking(place.id)) return REFRESH_AGE_MS
        val held = max(ofCity[place.id]?.untilMs ?: 0L, ofAll?.untilMs ?: 0L)
        return millisUntilRefresh(place, stored, held, nowMs)
    }

    private fun next(old: Hold?, error: Throwable, nowMs: Long): Hold {
        val strikes = (old?.strikes ?: 0) + 1
        return Hold(strikes, nowMs + retryDelayMs(strikes, error))
    }

    companion object {
        /** Outlives the screen, so a recreated one does not ask again straight away. */
        val ofThisRun = RefreshGate()
    }
}

/** The server's Retry-After where it sends one, else growing from a minute. */
internal fun retryDelayMs(strikes: Int, error: Throwable): Long {
    val http = error as? OpenMeteoHttpException
    http?.retryAfterMs?.let { return it.coerceIn(FIRST_RETRY_MS, DAY_MS) }
    val reason = http?.takeIf { it.code == 429 }?.message.orEmpty()
    if (reason.contains("hourly", ignoreCase = true) || reason.contains("daily", ignoreCase = true)) {
        return NAMED_LIMIT_RETRY_MS
    }
    return (FIRST_RETRY_MS shl (strikes - 1).coerceIn(0, 4)).coerceAtMost(REFRESH_AGE_MS)
}

/** A Retry-After header, in seconds or as a date, as a wait from [nowMs]. */
internal fun retryAfterMs(header: String?, nowMs: Long): Long? {
    val text = header?.trim()?.ifEmpty { null } ?: return null
    text.toLongOrNull()?.let { return it.coerceIn(0L, DAY_MS / 1000) * 1000 }
    return runCatching {
        ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - nowMs
    }.getOrNull()?.coerceAtLeast(0L)
}
