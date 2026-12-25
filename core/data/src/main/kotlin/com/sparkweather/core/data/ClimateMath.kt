package com.sparkweather.core.data

import com.sparkweather.core.model.MonthNormal
import java.io.IOException
import java.nio.ByteBuffer
import java.time.LocalDate
import kotlin.math.roundToInt

/** The calendar-day window on each side of today that temperature normals are taken from. */
internal const val NORMAL_WINDOW_DAYS = 7

internal const val RUNNING_DAYS = 30

/** How far past today the average total is carried. */
internal const val DAYS_AHEAD = 10

/** One block of daily history, stored as tenths so that twenty years take about 44 KB. */
internal class DailyChunk(
    val firstEpochDay: Long,
    val high: List<Float?>,
    val low: List<Float?>,
    val precip: List<Float?>
) {
    fun encode(): ByteArray {
        val buffer = ByteBuffer.allocate(HEADER_BYTES + high.size * 6)
        buffer.putLong(firstEpochDay).putInt(high.size)
        for (series in listOf(high, low, precip)) {
            for (i in high.indices) {
                val value = series.getOrNull(i)
                buffer.putShort(if (value == null) MISSING else (value * 10f).roundToInt().toShort())
            }
        }
        return buffer.array()
    }

    companion object {
        private const val HEADER_BYTES = 12
        private const val MISSING = Short.MIN_VALUE

        fun decode(bytes: ByteArray): DailyChunk {
            val buffer = ByteBuffer.wrap(bytes)
            val first = buffer.getLong()
            val size = buffer.getInt()
            fun series() = List(size) {
                val raw = buffer.getShort()
                if (raw == MISSING) null else raw / 10f
            }
            return DailyChunk(first, series(), series(), series())
        }
    }
}

/** Daily history by date; anything not covered is missing. */
internal class DailyHistory(chunks: List<DailyChunk>) {
    private val high = HashMap<Long, Float>()
    private val low = HashMap<Long, Float>()
    private val precip = HashMap<Long, Float>()

    init {
        for (chunk in chunks) {
            for (i in chunk.high.indices) {
                val day = chunk.firstEpochDay + i
                chunk.high[i]?.let { high[day] = it }
                chunk.low.getOrNull(i)?.let { low[day] = it }
                chunk.precip.getOrNull(i)?.let { precip[day] = it }
            }
        }
    }

    fun high(date: LocalDate): Float? = high[date.toEpochDay()]
    fun low(date: LocalDate): Float? = low[date.toEpochDay()]
    fun precip(date: LocalDate): Float? = precip[date.toEpochDay()]

    val years: IntRange
        get() {
            if (high.isEmpty()) throw IOException("No historical data for this place")
            return LocalDate.ofEpochDay(high.keys.min()).year..LocalDate.ofEpochDay(high.keys.max()).year
        }
}

internal data class DayNormals(
    val firstYear: Int,
    val lastYear: Int,
    val avgHighC: Float,
    val avgLowC: Float,
    val normalLowC: Float,
    val normalHighC: Float,
    val average30DaysMm: List<Float>,
    val averageAheadMm: List<Float>,
    val months: List<MonthNormal>
)

/**
 * Normals for the calendar day of [today]:
 * - average high and low: mean daily maximum and minimum within ±7 days of the date, over all years;
 * - normal range: 10th percentile of those minima to 90th percentile of those maxima;
 * - 30-day average: mean over the years of the running total of the 30 days ending on the date;
 * - ahead: how that total goes on over the next days, in the years that have them;
 * - months: mean daily maximum and minimum, and mean total of the complete months.
 */
internal fun dayNormals(history: DailyHistory, today: LocalDate): DayNormals {
    val years = history.years
    val highs = ArrayList<Float>()
    val lows = ArrayList<Float>()
    val totals = DoubleArray(RUNNING_DAYS)
    var totalYears = 0
    val ahead = DoubleArray(DAYS_AHEAD)
    var aheadYears = 0
    for (year in years) {
        val anchor = today.withYear(year)
        for (offset in -NORMAL_WINDOW_DAYS..NORMAL_WINDOW_DAYS) {
            val date = anchor.plusDays(offset.toLong())
            history.high(date)?.let(highs::add)
            history.low(date)?.let(lows::add)
        }
        val window = runningDates(anchor).map(history::precip)
        if (window.all { it != null }) {
            var sum = 0.0
            window.forEachIndexed { i, mm ->
                sum += mm!!
                totals[i] += sum
            }
            totalYears++
        }
        val coming = List(DAYS_AHEAD) { history.precip(anchor.plusDays(it + 1L)) }
        if (coming.all { it != null }) {
            var sum = 0.0
            coming.forEachIndexed { i, mm ->
                sum += mm!!
                ahead[i] += sum
            }
            aheadYears++
        }
    }
    if (highs.isEmpty() || lows.isEmpty() || totalYears == 0) throw IOException("Historical data is incomplete")

    val months = (1..12).map { month ->
        val monthHighs = ArrayList<Float>()
        val monthLows = ArrayList<Float>()
        val monthTotals = ArrayList<Float>()
        for (year in years) {
            val first = LocalDate.of(year, month, 1)
            var total = 0f
            var complete = true
            for (i in 0 until first.lengthOfMonth()) {
                val date = first.plusDays(i.toLong())
                history.high(date)?.let(monthHighs::add)
                history.low(date)?.let(monthLows::add)
                val mm = history.precip(date)
                if (mm == null) complete = false else total += mm
            }
            if (complete) monthTotals += total
        }
        if (monthHighs.isEmpty() || monthLows.isEmpty() || monthTotals.isEmpty()) {
            throw IOException("Historical data is incomplete for month $month")
        }
        MonthNormal(month, monthLows.mean(), monthHighs.mean(), monthTotals.mean())
    }

    return DayNormals(
        firstYear = years.first,
        lastYear = years.last,
        avgHighC = highs.mean(),
        avgLowC = lows.mean(),
        normalLowC = percentile(lows, 10f),
        normalHighC = percentile(highs, 90f),
        average30DaysMm = totals.map { (it / totalYears).toFloat() },
        averageAheadMm = if (aheadYears == 0) {
            emptyList()
        } else {
            ahead.map { (totals.last() / totalYears + it / aheadYears).toFloat() }
        },
        months = months
    )
}

/** The dates of the 30-day window ending on [end], oldest first. */
internal fun runningDates(end: LocalDate): List<LocalDate> =
    List(RUNNING_DAYS) { end.minusDays((RUNNING_DAYS - 1 - it).toLong()) }

/** Running totals over the window ending [today], or empty when any day has no value. */
internal fun runningTotals(today: LocalDate, precip: (LocalDate) -> Float?): List<Float> {
    var sum = 0f
    return runningDates(today).map { date ->
        sum += precip(date) ?: return emptyList()
        sum
    }
}

private fun List<Float>.mean(): Float = (sumOf { it.toDouble() } / size).toFloat()

/** Linear interpolation between the two nearest ranks. [values] must not be empty. */
internal fun percentile(values: List<Float>, percent: Float): Float {
    val sorted = values.toFloatArray().apply { sort() }
    val rank = (sorted.size - 1) * percent / 100f
    val below = rank.toInt()
    val above = minOf(below + 1, sorted.size - 1)
    return sorted[below] + (sorted[above] - sorted[below]) * (rank - below)
}
