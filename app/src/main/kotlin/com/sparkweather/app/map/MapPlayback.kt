package com.sparkweather.app.map

import androidx.annotation.StringRes
import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * What the timeline covers. Both spans keep Now a quarter of the way in, and play in the same time.
 * [ONE_HOUR] exists only where the forecast is computed every 15 minutes.
 */
internal enum class MapSpan(
    @get:StringRes val titleRes: Int,
    @get:StringRes val spokenRes: Int,
    val pastHours: Float,
    val aheadHours: Float,
    val hoursPerSecond: Float
) {
    ONE_HOUR(R.string.map_span_1h, R.string.map_span_1h_cd, 1f / 3f, 1f, 1f / 6f),
    TWELVE_HOURS(R.string.map_span_12h, R.string.map_span_12h_cd, 4f, 12f, 2f);

    val length: Float get() = pastHours + aheadHours

    /** Where [hourOffset] is along the bar, 0..1. */
    fun fraction(hourOffset: Float): Float = ((hourOffset + pastHours) / length).coerceIn(0f, 1f)

    fun hourAt(fraction: Float): Float = (fraction.coerceIn(0f, 1f) * length - pastHours)
}

/** Endless playback: Now for a moment, then steadily to the end of the span, then Now again. */
internal class MapPlayback {
    var hourOffset = 0f
        private set
    private var hold = HOLD_SECONDS

    fun restart() = seek(0f)

    fun seek(hour: Float) {
        hourOffset = hour
        hold = if (hour == 0f) HOLD_SECONDS else 0f
    }

    fun advance(seconds: Float, span: MapSpan) {
        var left = seconds
        if (hold > 0f) {
            val held = minOf(hold, left)
            hold -= held
            left -= held
        }
        hourOffset += left * span.hoursPerSecond
        if (hourOffset >= span.aheadHours) restart()
    }

    companion object {
        const val HOLD_SECONDS = 0.45f
    }
}

/** The label in the corner of the card. A name holds until its next whole hour. */
internal fun cardTimeLabel(hourOffset: Float, strings: AppStrings): String =
    when (val hours = floor(hourOffset + 1e-4f).toInt()) {
        0 -> strings.get(R.string.time_now)
        else -> strings.plural(R.plurals.map_card_in_hours, hours, hours)
    }

/** A mark on the timeline, [offset] hours from now. */
internal data class TimelineTick(val offset: Float, val label: String?)

/**
 * Marks at every whole hour, or every quarter in the short span. Every second hour carries its
 * name, counted from the hour nearest to now, whose place "Now" takes.
 */
internal fun timelineTicks(nowSec: Double, zone: ZoneId, span: MapSpan, is24Hour: Boolean = false): List<TimelineTick> {
    val now = localTime(nowSec, zone)
    val stepMinutes = if (span == MapSpan.ONE_HOUR) 15 else 60
    val intoStep = (now.minute % stepMinutes + now.second / 60f) / stepMinutes
    val stepHours = stepMinutes / 60f
    val nearest = intoStep.roundToInt()
    val every = if (span == MapSpan.ONE_HOUR) 1 else 2
    val steps = (span.length / stepHours).roundToInt() + 1
    return (-steps..steps).mapNotNull { k ->
        val offset = (k - intoStep) * stepHours
        if (offset < -span.pastHours || offset > span.aheadHours) return@mapNotNull null
        val isNamed = k != nearest && abs(k - nearest) % every == 0
        // A second past the mark, or rounding could name the hour before it
        val time = localTime(nowSec + offset * 3600.0 + 1.0, zone)
        val label = if (!isNamed) {
            null
        } else if (span == MapSpan.ONE_HOUR) {
            quarterLabel(time, is24Hour)
        } else {
            hourLabel(time, is24Hour)
        }
        TimelineTick(offset, label)
    }
}
