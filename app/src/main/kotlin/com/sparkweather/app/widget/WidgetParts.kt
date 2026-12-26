package com.sparkweather.app.widget

import com.sparkweather.app.R
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.mixArgb
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.formatTemp
import androidx.compose.ui.graphics.toArgb
import java.text.BreakIterator
import java.time.Month
import java.time.format.TextStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.sparkweather.app.ForecastChartMath
import com.sparkweather.app.ForecastChartStyle
import com.sparkweather.core.shaders.bayer8

/** Sizes of text, in dp. The iPhone's widgets have the same steps: about 13, 16 and 46 points. */
internal object WidgetText {
    val Small = WidgetType(WidgetFace.PIXEL, 12.5f)
    val Body = WidgetType(WidgetFace.PIXEL, 16f)
    /** Where a name is a letter or two too long. */
    val Close = WidgetType(WidgetFace.PIXEL, 11f)
    /** Where a single word is wider than its place. Too small for whole dots, so its edges are smooth. */
    val Tight = WidgetType(WidgetFace.PIXEL, 9.6f)
    val Large = WidgetType(WidgetFace.PIXEL, 23f)
    val Number = WidgetType(WidgetFace.PIXEL, 30f)
    fun temperature(dp: Float) = WidgetType(WidgetFace.LIGHT, dp)
}

/** A rectangle in pixels to lay things out in. */
internal data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centreX: Int get() = (left + right) / 2
    val centreY: Int get() = (top + bottom) / 2
}

/** What several widgets draw: the same thing always looks the same. */
internal class WidgetParts(
    val canvas: WidgetCanvas,
    val units: UnitFormat,
    /** The coming hours, for charts that need their names. */
    val hoursAhead: List<HourReading>? = null
) {
    private val strings = units.strings
    private val ink = canvas.ink

    fun temp(celsius: Int?): String = celsius?.let { formatTemp(it, units.useFahrenheit) } ?: "$NO_VALUE°"

    /** The first letter of a month's name, for the foot of a chart. */
    fun monthLetter(month: Int): String = Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, strings.locale)

    fun highLow(forecast: WidgetReading): String =
        strings.get(R.string.widget_high_low, temp(forecast.highC), temp(forecast.lowC))

    /**
     * The hours from edge to edge of [area], as on the iPhone: the first column starts at the left edge
     * and the last one ends at the right. Returns nothing if there is none to show.
     */
    fun hours(slots: List<HourReading>, area: Area, pitchDp: Float = HOUR_PITCH_DP) = with(canvas) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        if (slots.isEmpty()) {
            textCentred(strings.get(R.string.widget_no_hourly), area.centreX, area.centreY, area.width, ink.muted, small)
            return
        }
        val shown = slots.take((area.width / px(pitchDp)).coerceIn(1, HOURS_AT_MOST))
        val dot = iconDot(ICON_DP)
        val iconW = 20 * dot
        val room = area.width / shown.size
        val firstHalf = max(iconW, line(shown.first().label, small).width) / 2
        val lastHalf = max(iconW, line(shown.last().label, small).width) / 2
        val pitch = if (shown.size > 1) (area.width - firstHalf - lastHalf) / (shown.size - 1f) else 0f

        val labelBase = area.top + capHeight(small)
        val tempBase = area.bottom
        val iconTop = (labelBase + tempBase - capHeight(body) - ICON_ROWS * dot) / 2
        shown.forEachIndexed { i, slot ->
            val centre = if (shown.size == 1) area.centreX else (area.left + firstHalf + pitch * i).roundToInt()
            textCentred(slot.label, centre, labelBase, room, ink.muted, small)
            if (slot.sun != null) {
                tinyIcon(if (slot.sun.isSunrise) "sunrise" else "sunset", centre - iconW / 2, iconTop - dot, dot, ink.shade(SUN_COLOR))
                val name = line(strings.get(if (slot.sun.isSunrise) R.string.hourly_strip_sunrise else R.string.hourly_strip_sunset), small)
                if (name.width < room) name.draw(centre - name.width / 2, tempBase, ink.primary)
            } else {
                weatherIcon(slot.icon, centre - iconW / 2, iconTop, dot)
                figure(temp(slot.tempC), centre, tempBase, body)
            }
        }
    }

    /** A temperature whose figures are centred and whose degree sign hangs over, as Apple sets them. */
    private fun WidgetCanvas.figure(text: String, centre: Int, baseline: Int, type: WidgetType) {
        val bare = line(text.removeSuffix("°"), type).width
        val whole = line(text, type)
        whole.draw(centre - bare / 2 - (whole.width - bare) / 4, baseline, ink.primary)
    }

    /** How many days fit into [height] pixels. */
    fun daysIn(height: Int): Int = height / canvas.px(DAY_PITCH_DP)

    /** A row for each day: name, icon, low, the bar of its range and high. */
    fun days(days: List<DaySlot>, nowC: Int?, area: Area, atMost: Int = Int.MAX_VALUE) = with(canvas) {
        val shown = days.take(min(daysIn(area.height), atMost).coerceAtLeast(1))
        if (shown.isEmpty()) return
        val body = WidgetText.Body
        val small = WidgetText.Small
        val pitch = area.height / shown.size.toFloat()
        val dot = iconDot(ICON_DP)
        val gap = px(8f)
        val names = shown.maxOf { fit(it.label, area.width / 3, body, small).width }
        val iconLeft = area.left + names + gap
        fun widest(type: WidgetType) = shown.maxOf { max(line(temp(it.lowC), type).width, line(temp(it.highC), type).width) }
        val figures = if (iconLeft + 20 * dot + px(4f) + 2 * widest(body) + gap <= area.right) body else small
        val temps = widest(figures)
        val lowRight = iconLeft + 20 * dot + gap + temps
        val barLeft = lowRight + gap
        val barWidth = area.right - temps - gap - barLeft
        val hasBar = barWidth >= px(24f)
        val lowest = shown.minOf { it.lowC }
        val span = (shown.maxOf { it.highC } - lowest).coerceAtLeast(1).toFloat()
        shown.forEachIndexed { i, day ->
            val middle = area.top + (pitch * (i + 0.5f)).roundToInt()
            val baseline = middle + capHeight(body) / 2
            text(day.label, area.left, baseline, area.width / 3, ink.primary, body, small)
            weatherIcon(day.icon, iconLeft, middle - ICON_ROWS * dot / 2, dot)
            // Without a bar between them the low stands right beside the high
            textRight(temp(day.lowC), if (hasBar) lowRight else area.right - temps - gap, baseline, temps, ink.muted, figures)
            textRight(temp(day.highC), area.right, baseline, temps, ink.primary, figures)
            if (hasBar) {
                val from = (day.lowC - lowest) / span
                val to = (day.highC - lowest) / span
                val mark = nowC?.takeIf { i == 0 }?.let { ((it - lowest) / span).coerceIn(from, to) }
                rangeBar(barLeft, middle, barWidth, from, to, mark)
            }
        }
    }

    /** The part of the week's range a day covers, on a dark bed. [mark] is the present temperature. */
    private fun WidgetCanvas.rangeBar(left: Int, middle: Int, width: Int, from: Float, to: Float, mark: Float?) {
        val high = dots(BAR_DP)
        val top = middle - high / 2
        val columns = width / fine
        val start = (from * columns).toInt()
        val end = (to * columns).roundToInt().coerceAtLeast(start + high / fine).coerceAtMost(columns)
        pill(left, top, columns * fine, high) { _, _, _ -> ink.track }
        val shift = min(start, columns - high / fine)
        pill(left + shift * fine, top, (end - shift) * fine, high) { x, column, row ->
            val share = shift / columns.toFloat() + x / (columns * fine)
            ink.shade(dithered(PixelWeatherPalette.TempBarStart.toArgb(), PixelWeatherPalette.TempBarEnd.toArgb(), share, column, row))
        }
        if (mark != null) {
            val x = left + ((columns - high / fine) * mark).roundToInt() * fine
            dotMark(x + high / 2, middle, high)
        }
    }

    /** A white dot in a gap of the bar it stands on. */
    fun WidgetCanvas.dotMark(centreX: Int, centreY: Int, high: Int) {
        val gap = fine
        clear(centreX - high / 2 - gap, centreY - high / 2, high + 2 * gap, high)
        pill(centreX - high / 2, centreY - high / 2, high, high) { _, _, _ -> ink.primary }
    }

    /** A scale of [colors] from left to right with a dot at [fraction], and none where that is unknown. */
    fun scale(left: Int, middle: Int, width: Int, fraction: Float?, colors: IntArray, dp: Float = SCALE_DP) = with(canvas) {
        val high = dots(dp)
        val w = width / fine * fine
        pill(left, middle - high / 2, w, high) { x, column, row -> ink.shade(alongScale(colors, x / w, column, row)) }
        if (fraction != null) {
            val travel = (w - high) / fine
            dotMark(left + (travel * fraction.coerceIn(0f, 1f)).roundToInt() * fine + high / 2, middle, high)
        }
    }

    /**
     * Rain or snow of the coming hours: a bar for each, on three dashed lines for light, moderate and
     * heavy, with the time below. The iPhone has a bar for each minute; ours has what the forecast knows.
     */
    fun fall(hours: List<HourReading>, area: Area) = with(canvas) {
        val small = WidgetText.Small
        val shown = hours.take(FALL_HOURS)
        if (shown.isEmpty()) return
        val foot = area.bottom - capHeight(small) - px(7f)
        val pitch = area.width / shown.size.toFloat()
        val barW = dots(pitch / density * 0.56f)
        val high = foot - area.top
        for (third in 1..3) {
            val y = foot - high * third / 3
            for (x in area.left until area.right step 4 * fine) rect(x, y, 2 * fine, fine, ink.rule)
        }
        rect(area.left, foot, area.width, fine, ink.rule)
        shown.forEachIndexed { i, hour ->
            val centre = (area.left + pitch * (i + 0.5f)).roundToInt()
            if (hour.precipMm > 0f) {
                val h = (ForecastChartMath.intensity(hour.precipMm) * high / fine).roundToInt().coerceAtLeast(1) * fine
                val color = ink.shade(if (hour.isSnow) ForecastChartStyle.SNOW else ForecastChartStyle.RAIN)
                val inset = if (h > 2 * fine) fine else 0
                rect(centre - barW / 2 + inset, foot - h, barW - 2 * inset, fine, color)
                rect(centre - barW / 2, foot - h + fine, barW, h - fine, color)
                if (h == fine) rect(centre - barW / 2, foot - h, barW, fine, color)
            }
            if (i % LABEL_EVERY == 0) {
                val label = fit(hour.label, (pitch * LABEL_EVERY).toInt(), small)
                label.draw(max(area.left, centre - label.width / 2).coerceAtMost(area.right - label.width), area.bottom, ink.muted)
            }
        }
    }

    fun rule(left: Int, y: Int, width: Int) = canvas.rect(left, y, width, canvas.fine.coerceAtMost(canvas.px(1f).coerceAtLeast(1)), ink.rule)

    /** [value] in as many lines as [width] asks for, broken where the language allows it. */
    fun wrap(value: String, width: Int, type: WidgetType): List<String> {
        // Not at spaces alone: Chinese and Japanese have none
        val breaks = BreakIterator.getLineInstance(strings.locale).apply { setText(value) }
        val lines = mutableListOf<String>()
        var from = breaks.first()
        var to = breaks.next()
        while (to != BreakIterator.DONE) {
            // Not all rules for breaking know that a time of day is one word
            while (to < value.length && value[to - 1] == ':' && value[to].isDigit()) to = breaks.next()
            val word = value.substring(from, to)
            val joined = lines.lastOrNull()?.plus(word)
            if (joined != null && canvas.line(joined.trimEnd(), type).width <= width) lines[lines.lastIndex] = joined else lines += word
            from = to
            to = breaks.next()
        }
        return lines.map { it.trimEnd() }
    }

    /** In two rows, broken at a space: Korean and Chinese may break anywhere, and then "high" is torn apart. */
    private fun atSpace(value: String, room: Int, type: WidgetType): List<String>? =
        value.indices.reversed().filter { value[it] == ' ' }.map { listOf(value.substring(0, it), value.substring(it + 1)) }
            .firstOrNull { rows -> rows.all { canvas.line(it, type).width <= room } }

    /** A name and lines about it, one under another and centred in the height, with as many rows as there is room for. */
    fun words(name: String, others: List<String>, left: Int, room: Int) = with(canvas) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val step = px(17f)
        val rows = ((height - px(14f)) / step).coerceAtLeast(1)
        // In two rows rather than cut short, and then all of it small
        val names = if (line(name, body).width <= room) listOf(name) else wrap(name, room, small).take(max(1, rows - 1))
        val type = when {
            names.size == 1 && line(names[0], body).width <= room -> body
            names.all { line(it, small).width <= room } -> small
            // One long word, as other languages have them
            else -> WidgetText.Tight
        }
        // Whole texts only: half a sentence says nothing
        val texts = ArrayList<Pair<String, WidgetType>>()
        others.forEach { other ->
            // Set tighter where one word alone is too long
            val fitting = listOf(small, WidgetText.Close, WidgetText.Tight).firstOrNull { t -> wrap(other, room, t).all { line(it, t).width <= room } } ?: WidgetText.Tight
            val wrapped = wrap(other, room, fitting)
            if (names.size + texts.size + wrapped.size <= rows) wrapped.mapTo(texts) { it to fitting }
        }
        var base = (height - step * (names.size + texts.size - 1) + capHeight(type)) / 2
        (names.map { it to type } + texts).forEachIndexed { i, (text, type) ->
            text(text, left, base, room, if (i < names.size) ink.primary else ink.secondary, type)
            base += step
        }
    }

    /** [value] against the right edge, above [baseline] in a second row where one is too short for it. */
    fun rightRows(value: String, right: Int, baseline: Int, room: Int, argb: Int) = with(canvas) {
        val small = WidgetText.Small
        val rows = if (line(value, small).width <= room) listOf(value) else atSpace(value, room, small) ?: wrap(value, room, small)
        val shown = if (rows.size <= 2) rows else listOf(rows[0], rows.drop(1).joinToString(" "))
        shown.asReversed().forEachIndexed { i, text -> textRight(text, right, baseline - px(16f) * i, room, argb, small) }
    }

    /** Lines of [value] from [top] down, or up from the baseline [bottom]. At most [lines] of them; returns their number. */
    fun paragraph(value: String, area: Area, lines: Int, argb: Int, type: WidgetType = WidgetText.Small, isAtBottom: Boolean = false): Int {
        val all = wrap(value, area.width, type)
        val shown = if (all.size <= lines) all else all.take(lines - 1) + all.drop(lines - 1).joinToString(" ")
        val step = canvas.px(type.dp * LINE_HEIGHT)
        val first = if (isAtBottom) area.bottom - step * (shown.size - 1) else area.top + canvas.capHeight(type)
        shown.forEachIndexed { i, text -> canvas.text(text, area.left, first + step * i, area.width, argb, type) }
        return shown.size
    }

    companion object {
        const val ICON_DP = 21.8f

        /** Weather icons are 20 x 18 dots. */
        const val ICON_ROWS = 18
        const val HOUR_PITCH_DP = 46f
        private const val HOURS_AT_MOST = 8

        /** The iPhone's rows are 38 points apart in its largest widget and 26 in the large one. */
        const val DAY_PITCH_DP = 25f
        private const val BAR_DP = 5f
        const val SCALE_DP = 6f
        private const val LABEL_EVERY = 3
        private const val LINE_HEIGHT = 1.35f
        const val SUN_COLOR = 0xFFFFD54F.toInt()

        fun dithered(from: Int, to: Int, t: Float, column: Int, row: Int): Int {
            val level = t.coerceIn(0f, 1f) * TONES
            val step = level.toInt() + if (level - level.toInt() > bayer8(column, row)) 1 else 0
            return mixArgb(from, to, step / TONES)
        }

        private const val TONES = 5f

        /** The color at [t] of a scale, in pixel steps. */
        fun alongScale(colors: IntArray, t: Float, column: Int, row: Int): Int {
            val at = t.coerceIn(0f, 1f) * (colors.size - 1)
            val i = at.toInt().coerceAtMost(colors.size - 2)
            return dithered(colors[i], colors[i + 1], at - i, column, row)
        }
    }
}

/** A bar with round ends in whole dots. [color] gets the place along it and the dot's column and row. */
internal inline fun WidgetCanvas.pill(left: Int, top: Int, w: Int, h: Int, color: (x: Float, column: Int, row: Int) -> Int) {
    val rows = h / fine
    val columns = w / fine
    for (row in 0 until rows) {
        val inset = roundInset(row, rows)
        for (column in inset until columns - inset) {
            rect(left + column * fine, top + row * fine, fine, fine, color((column + 0.5f) * fine, column, row))
        }
    }
}

/** How many dots the end of a bar of [rows] dots steps back in its row [row]. */
internal fun roundInset(row: Int, rows: Int): Int {
    val r = rows / 2f
    val dy = row + 0.5f - r
    return (r - kotlin.math.sqrt((r * r - dy * dy).coerceAtLeast(0f))).roundToInt()
}
