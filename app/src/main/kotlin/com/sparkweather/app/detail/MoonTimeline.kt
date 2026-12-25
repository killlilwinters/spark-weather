package com.sparkweather.app.detail

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.sparkweather.core.data.MoonAstronomy
import com.sparkweather.core.data.MoonDayCache
import com.sparkweather.core.data.MoonPhaseTable
import com.sparkweather.core.model.MOON_TICKS_PER_DAY
import com.sparkweather.core.model.MoonDay
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.MoonPose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sign

/** Months the calendar and the dial reach on either side of the current one. */
private const val MONTHS_EACH_WAY = 12

/** Fling friction per second, and the constant drag (ticks per second) that ends it on a tick. */
private const val FLING_FRICTION = 2.6f
private const val FLING_DRAG = 3f
private const val MAX_FLING_TICKS_PER_SEC = 260f

/**
 * The moment shown by the Moon sheet, as a position on the dial: one unit per tick, 0 at midnight
 * starting the day the sheet was opened. Positions count local wall-clock time.
 *
 * [position] changes every frame while the dial moves and is meant to be read while drawing.
 * Text should read [selectedPosition], which steps from tick to tick.
 */
@Stable
internal class MoonTimeline(val astronomy: MoonAstronomy, private val haptics: MoonDialHaptics) {
    /** Reduce Motion: jumps to another day without spinning the dial through the ones between. */
    var reduceMotion = false

    val zone: ZoneId = astronomy.zone
    val originDay: Long = LocalDate.now(zone).toEpochDay()
    val firstMonth: YearMonth = YearMonth.now(zone).minusMonths(MONTHS_EACH_WAY.toLong())
    val monthCount = 2 * MONTHS_EACH_WAY + 1

    private val epochDays: LongRange = firstMonth.atDay(1).toEpochDay()..
        firstMonth.plusMonths(monthCount - 1L).atEndOfMonth().toEpochDay()

    val positionRange: ClosedFloatingPointRange<Float> =
        (epochDays.first - originDay).toFloat() * MOON_TICKS_PER_DAY..
            (epochDays.last - originDay + 1).toFloat() * MOON_TICKS_PER_DAY - 1f

    private val days = MoonDayCache(astronomy, epochDays)
    private var daysRevision by mutableIntStateOf(0)
    private val motion = MutatorMutex()

    var phases by mutableStateOf<MoonPhaseTable?>(null)
        private set
    var nowPosition by mutableFloatStateOf(wallClockPosition())
        private set
    var position by mutableFloatStateOf(nowPosition)
        private set

    /**
     * Lean of the sky over this place, always at the present: as on the iPhone, the dial turns only
     * the lunar axis. The lean of the shown hour would swing the Moon to and fro once a day.
     */
    private var skyLeanRad by mutableFloatStateOf(currentSkyLean())

    /** True while the sheet shows the present and moves along with the clock. */
    var isAtNow by mutableStateOf(true)
        private set

    /** True during a fling or a glide, when a touch should catch the dial at once. */
    var isCoasting by mutableStateOf(false)
        private set

    val selectedPosition: Float by derivedStateOf {
        if (isAtNow) nowPosition else position.roundToInt().toFloat()
    }
    val selectedDay: Long by derivedStateOf { epochDayAt(selectedPosition) }

    /** Null only until the background pass has reached that day. */
    fun day(epochDay: Long): MoonDay? {
        days[epochDay]?.let { return it }
        // Reading the revision subscribes the caller, which then runs again once the day is ready
        @Suppress("UNUSED_EXPRESSION")
        daysRevision
        return days[epochDay]
    }

    fun epochDayAt(position: Float): Long =
        originDay + floor(position / MOON_TICKS_PER_DAY).toLong()

    fun tickOfDay(position: Float): Float =
        position - floor(position / MOON_TICKS_PER_DAY) * MOON_TICKS_PER_DAY

    fun monthIndexAt(epochDay: Long): Int {
        val date = LocalDate.ofEpochDay(epochDay)
        val months = (date.year - firstMonth.year) * 12 + date.monthValue - firstMonth.monthValue
        return months.coerceIn(0, monthCount - 1)
    }

    fun isSelectable(epochDay: Long): Boolean = epochDay in epochDays

    /** Fills [pose] for the exact dial position, blending the two samples around it. */
    fun readPose(pose: MoonPose): Boolean {
        val at = position
        val day = day(epochDayAt(at)) ?: return false
        val tick = tickOfDay(at)
        val i = tick.toInt().coerceIn(0, MOON_TICKS_PER_DAY - 1)
        val f = tick - i
        val a = day.geometry[i]
        val b = day.geometry[i + 1]
        pose.lightX = a.lightX + f * (b.lightX - a.lightX)
        pose.lightY = a.lightY + f * (b.lightY - a.lightY)
        pose.lightZ = a.lightZ + f * (b.lightZ - a.lightZ)
        pose.rollRad = a.axisAngleRad + f * (b.axisAngleRad - a.axisAngleRad) - skyLeanRad
        // No libration and a constant size, like the iPhone
        pose.librationLon = 0f
        pose.librationLat = 0f
        pose.scale = 1f
        return true
    }

    /** Computes the phase dates, then every day of the range, nearest to the dial first. */
    suspend fun load() {
        phases = withContext(Dispatchers.Default) {
            val from = LocalDate.ofEpochDay(epochDays.first).minusDays(10)
            val to = LocalDate.ofEpochDay(epochDays.last).plusDays(40)
            MoonPhaseTable(
                astronomy.phaseEvents(
                    from.atStartOfDay(zone).toEpochSecond(),
                    to.atStartOfDay(zone).toEpochSecond()
                ),
                zone
            )
        }
        days.fill(centre = { epochDayAt(position) }, onDayReady = { daysRevision++ })
    }

    suspend fun followClock() {
        while (true) {
            nowPosition = wallClockPosition()
            skyLeanRad = currentSkyLean()
            if (isAtNow) position = nowPosition
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    /** Stops any motion under the finger. Call before the first [dragBy] of a gesture. */
    suspend fun grab() = motion.mutate(MutatePriority.UserInput) { }

    fun dragBy(ticks: Float) {
        isAtNow = false
        moveTo(position + ticks, withHaptics = true)
    }

    /**
     * Coasts with friction and lands exactly on a tick, or on the present when that is closest.
     * Position follows x(t) = target - (d + c/k) e^(-kt) + c/k, whose start speed is k d + c, so
     * nudging the distance d to the nearest stop changes the finger's speed imperceptibly.
     */
    suspend fun settle(ticksPerSec: Float) = coast {
        val speed = ticksPerSec.coerceIn(-MAX_FLING_TICKS_PER_SEC, MAX_FLING_TICKS_PER_SEC)
        val travel = sign(speed) * (abs(speed) - FLING_DRAG).coerceAtLeast(0f) / FLING_FRICTION
        val target = nearestStop(position + travel)
        val start = position
        val distance = abs(target - start)
        val direction = sign(target - start)
        val drag = FLING_DRAG / FLING_FRICTION
        val durationSec = ln((distance + drag) / drag) / FLING_FRICTION
        val startNanos = withFrameNanos { it }
        var elapsed = 0f
        while (elapsed < durationSec) {
            val remaining = (distance + drag) * exp(-FLING_FRICTION * elapsed) - drag
            moveTo(target - direction * remaining, withHaptics = true)
            elapsed = withFrameNanos { it - startNanos } / 1e9f
        }
        moveTo(target, withHaptics = true)
        isAtNow = target == nowPosition
    }

    suspend fun returnToNow() = glideTo(nowPosition)

    /** Opens [epochDay] at the hour already on the dial; the present day goes back to now. */
    suspend fun showDay(epochDay: Long) {
        val target = if (epochDay == epochDayAt(nowPosition)) {
            nowPosition
        } else {
            (epochDay - originDay).toFloat() * MOON_TICKS_PER_DAY +
                tickOfDay(selectedPosition).roundToInt().coerceAtMost(MOON_TICKS_PER_DAY - 1)
        }
        glideTo(target)
    }

    /** Steps by whole ticks for accessibility services. */
    suspend fun stepTo(position: Float) = glideTo(nearestStop(position))

    private suspend fun glideTo(target: Float) = coast {
        haptics.confirm()
        val start = position
        val end = target.coerceIn(positionRange)
        isAtNow = false
        val durationSec = 0.38f + 0.42f * (abs(end - start) / (30f * MOON_TICKS_PER_DAY)).coerceAtMost(1f)
        val startNanos = withFrameNanos { it }
        var t = if (reduceMotion) 1f else 0f
        while (t < 1f) {
            val eased = if (t < 0.5f) 4f * t * t * t else 1f - 4f * (1f - t) * (1f - t) * (1f - t)
            moveTo(start + (end - start) * eased, withHaptics = false)
            t = withFrameNanos { it - startNanos } / 1e9f / durationSec
        }
        moveTo(end, withHaptics = false)
        isAtNow = end == nowPosition
    }

    private suspend fun coast(block: suspend () -> Unit) = motion.mutate {
        isCoasting = true
        try {
            block()
        } finally {
            isCoasting = false
        }
    }

    private fun nearestStop(position: Float): Float {
        val tick = position.coerceIn(positionRange).roundToInt().toFloat()
        return if (abs(position - nowPosition) < abs(position - tick)) nowPosition else tick
    }

    private fun moveTo(target: Float, withHaptics: Boolean) {
        val before = position.roundToInt()
        position = target.coerceIn(positionRange)
        val after = position.roundToInt()
        if (withHaptics && after != before) haptics.step(before, after, System.nanoTime() / 1_000_000L)
    }

    private fun currentSkyLean(): Float =
        astronomy.parallacticAngleRad(Instant.now().epochSecond).toFloat()

    private fun wallClockPosition(): Float {
        val now = ZonedDateTime.now(zone)
        val dayTicks = (now.toLocalDate().toEpochDay() - originDay).toFloat() * MOON_TICKS_PER_DAY
        val secondsPerTick = 86_400f / MOON_TICKS_PER_DAY
        return dayTicks + now.toLocalTime().withSecond(0).toSecondOfDay() / secondsPerTick
    }
}

@Composable
internal fun rememberMoonTimeline(location: SavedLocation, haptics: MoonDialHaptics): MoonTimeline {
    val timeline = remember(location.latitude, location.longitude, location.timezoneId, haptics) {
        val zone = runCatching { ZoneId.of(location.timezoneId) }.getOrElse { ZoneId.systemDefault() }
        MoonTimeline(MoonAstronomy(location.latitude, location.longitude, zone), haptics)
    }
    timeline.reduceMotion = LocalAccessibilityStyle.current.reduceMotion
    LaunchedEffect(timeline) { timeline.load() }
    LaunchedEffect(timeline) { timeline.followClock() }
    return timeline
}
