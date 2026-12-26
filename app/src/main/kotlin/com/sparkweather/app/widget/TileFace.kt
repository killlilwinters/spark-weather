package com.sparkweather.app.widget

import com.sparkweather.app.ForecastChartMath
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The shape of a tile, by its size in dp. */
internal enum class TileLayout {
    /** One cell: a round bead with an instrument along its edge, like Apple's round gauges. */
    BEAD,

    /** One row: the bead, and the words beside it. */
    PILL,

    /** The square card of a city's page. */
    CARD,

    /** The card, and the coming hours beside it. */
    WIDE;

    companion object {
        fun of(widthDp: Float, heightDp: Float): TileLayout = when {
            widthDp < 118f -> BEAD
            heightDp < 112f -> PILL
            widthDp < 250f -> CARD
            else -> WIDE
        }
    }
}

/** One card of the app as a widget. */
internal class TileFace(private val parts: WidgetParts, private val tile: TileContent) {
    private val canvas = parts.canvas
    private val ink = canvas.ink

    /** Whether the coming hours have something to show beside the card. */
    private val hasAhead = tile.ahead.isNotEmpty() || tile.gauge is TileGauge.Fall || tile.pollutants.isNotEmpty() || tile.months.isNotEmpty()

    /** Where the horizon of the sun's way was drawn. */
    private var horizon: Int? = null

    /** What stands before the sky: the view for the visibility, and the earth below the sun. After [draw]. */
    fun land(layout: TileLayout, visibilityKm: Float?, isDay: Boolean, seed: Int): WidgetLand? = when {
        horizon != null -> BelowHorizon(checkNotNull(horizon), canvas.cell)
        hasView(layout) && visibilityKm != null -> HillsInHaze(visibilityKm, canvas.density / canvas.cell, seed, isDay)
        else -> null
    }

    private fun hasView(layout: TileLayout) = tile.metric == TileMetric.VISIBILITY && when (layout) {
        TileLayout.BEAD -> false
        TileLayout.PILL -> canvas.widthDp >= 250f
        TileLayout.CARD, TileLayout.WIDE -> true
    }

    fun draw(layout: TileLayout) = with(canvas) {
        when (layout) {
            TileLayout.BEAD -> bead(width / 2, height / 2, min(width, height))
            TileLayout.PILL -> pill()
            TileLayout.CARD -> card(Area(0, 0, width, height))
            TileLayout.WIDE -> if (hasAhead) {
                val half = min(width / 2, height)
                card(Area(0, 0, half, height))
                ahead(Area(half + px(4f), 0, width, height))
            } else {
                card(Area(0, 0, width, height))
            }
        }
    }

    // One cell

    /** The instrument alone, [size] pixels across. */
    private fun WidgetCanvas.bead(x: Int, y: Int, size: Int) {
        val inset = px(max(6f, size / density * 0.085f))
        val radius = size / 2 - inset
        val thick = dots(size / density * 0.066f)
        when (val gauge = tile.gauge) {
            is TileGauge.Compass -> {
                // So that the ring of ticks ends where the other rings do
                compass(x, y, radius / DIAL_REACH, gauge.fromDeg)
                figure(x, y, radius, hasFoot = false)
            }
            is TileGauge.Barometer -> {
                barometer(x, y, radius / DIAL_REACH_BAROMETER, gauge.needleDeg)
                figure(x, y, (radius * 0.94f).roundToInt(), hasFoot = false)
            }
            is TileGauge.Scale -> {
                ring(x, y, radius, thick, gauge.fraction) { share, column, row -> ink.shade(WidgetParts.alongScale(gauge.colors, share, column, row)) }
                figure(x, y, radius, hasFoot = true)
            }
            is TileGauge.Fill -> {
                ring(x, y, radius, thick, gauge.fraction) { share, _, _ -> gauge.fraction?.takeIf { share <= it }?.let { ink.shade(gauge.color) } }
                figure(x, y, radius, hasFoot = true)
            }
            is TileGauge.Range -> {
                ring(x, y, radius, thick, gauge.fraction) { share, column, row -> ink.shade(WidgetParts.alongScale(WARMTH, share, column, row)) }
                figure(x, y, radius, hasFoot = true)
            }
            is TileGauge.Sun -> {
                val half = (radius * 0.98f).roundToInt()
                sunPath(Area(x - half, y - (radius * 0.62f).roundToInt(), x + half, y + (radius * 0.18f).roundToInt()), gauge.card)
                val time = tile.value
                textCentred(time, x, y + (radius * 0.66f).roundToInt(), (radius * 1.5f).roundToInt(), ink.primary, WidgetText.Body, WidgetText.Small)
            }
            is TileGauge.Fall -> {
                val dot = iconDot(20f)
                val top = y - (radius * 0.86f).roundToInt()
                tinyIcon(tile.icon, x - 10 * dot, top, dot, ink.shade(RAIN))
                val base = y + (radius * 0.26f).roundToInt()
                textCentred(tile.value, x, base, (radius * 1.7f).roundToInt(), ink.primary, WidgetText.Body, WidgetText.Small)
                littleBars(gauge.hours, x, base + px(6f), (radius * 1.15f).roundToInt(), y + (radius * 0.74f).roundToInt())
            }
            TileGauge.None, is TileGauge.Usual -> {
                val dot = iconDot(18f)
                tinyIcon(tile.icon, x - 10 * dot, y - (radius * 0.82f).roundToInt(), dot, ink.muted)
                textCentred(tile.value, x, y + (radius * 0.42f).roundToInt(), (radius * 1.7f).roundToInt(), ink.primary, WidgetText.Large, WidgetText.Body)
            }
        }
    }

    /** The value in the middle of a ring, with its unit or the icon in the ring's opening. */
    private fun WidgetCanvas.figure(x: Int, y: Int, radius: Int, hasFoot: Boolean) {
        val room = (radius * if (hasFoot) 1.42f else 1.12f).roundToInt()
        val value = tile.value
        val bare = value.removeSuffix("°")
        val types = if (hasFoot) arrayOf(WidgetText.Large, WidgetText.Body, WidgetText.Small) else arrayOf(WidgetText.Body, WidgetText.Small)
        val type = types.firstOrNull { line(value, it).width <= room } ?: types.last()
        val hasUnit = tile.unit != null && !hasFoot
        val base = y + capHeight(type) / 2 - if (hasUnit) px(4f) else 0
        val shown = fit(value, room, type)
        shown.draw(x - (if (bare != value) line(bare, type).width + (shown.width - line(bare, type).width) / 2 else shown.width) / 2, base, ink.primary)
        if (hasUnit) {
            textCentred(tile.unit, x, base + capHeight(WidgetText.Small) + px(4f), (radius * 1.1f).roundToInt(), ink.muted, WidgetText.Small)
        }
        if (hasFoot) {
            val dot = iconDot(13f)
            tinyIcon(tile.icon, x - 10 * dot, y + (radius * 0.94f).roundToInt() - 17 * dot, dot, ink.secondary)
        }
    }

    private fun WidgetCanvas.littleBars(hours: List<HourReading>, x: Int, top: Int, width: Int, foot: Int) {
        val shown = hours.take(LITTLE_BARS)
        val pitch = width / LITTLE_BARS / fine * fine
        val bar = max(fine, pitch - fine)
        val left = x - pitch * shown.size / 2
        shown.forEachIndexed { i, hour ->
            val share = ForecastChartMath.intensity(hour.precipMm)
            val high = max(fine, ((foot - top) * share / fine).roundToInt() * fine)
            rect(left + pitch * i, foot - high, bar, high, if (hour.precipMm > 0f) ink.shade(RAIN) else ink.track)
        }
    }

    // One row

    private fun WidgetCanvas.pill() {
        val isWide = widthDp >= 250f
        if (isWide && tile.gauge is TileGauge.Sun) return sunRow(tile.gauge)
        val size = min(height - px(4f), px(if (isWide) 96f else 75f))
        bead(size / 2 + px(3f), height / 2, size)
        val left = size + px(if (isWide) 10f else 5f)
        val chart = if (isWide && hasAhead) min(px(116f), width / 3) else 0
        val room = width - left - px(if (isWide) 18f else 9f) - chart
        // What the bead already says is not said again
        val others = if (isWide) listOfNotNull(tile.second, tile.note) else listOfNotNull(tile.second ?: tile.note)
        parts.words(tile.name, others, left, room)
        if (chart > 0) {
            val area = Area(width - chart - px(12f), px(24f), width - px(26f), height - px(24f))
            when {
                tile.gauge is TileGauge.Fall -> bars(area, tile.gauge.hours)
                tile.pollutants.isNotEmpty() -> pollutants(area.copy(top = px(14f), bottom = height - px(14f)), hasAmounts = false)
                tile.months.isNotEmpty() -> months(area, hasNames = false)
                else -> hourly(area, HOURS_SHOWN / 2)
            }
        }
    }

    /** The sun has the row to itself: its time at the left, and close to it its way through the day. */
    private fun WidgetCanvas.sunRow(gauge: TileGauge.Sun) {
        val small = WidgetText.Small
        val left = px(26f)
        val most = (width * 0.42f).roundToInt()
        val number = listOf(WidgetText.Number, WidgetText.Large, WidgetText.Body).firstOrNull { line(tile.value, it).width <= most } ?: small
        val gap = px(10f)
        var base = (height - capHeight(small) * 2 - capHeight(number) - 2 * gap) / 2 + capHeight(small)
        val lines = ArrayList<Area>(3)
        fun say(text: String, type: WidgetType, color: Int) {
            lines += Area(left, base - capHeight(type), left + text(text, left, base, most, color, type), base)
        }
        say(tile.title, small, ink.muted)
        base += gap + capHeight(number)
        say(tile.value, number, ink.primary)
        base += gap + capHeight(small)
        say(tile.note.orEmpty(), small, ink.secondary)

        // As far from the longest line as the charts and rings of the other rows are from theirs
        val way = Area(lines.maxOf { it.right } + px(ROW_GAP_DP), px(14f), width - px(22f), height - px(14f))
        val horizon = sunPath(way, gauge.card, fade = px(16f), hasHorizon = false)
        this@TileFace.horizon = horizon
        // It runs through the whole row, behind the words and the sun
        val room = px(5f)
        val hidden = lines.filter { horizon in it.top - room..it.bottom + room }.map { it.left - room..it.right + room } + listOf(sunSpan(way, gauge.card, horizon))
        for (x in 0 until width step fine) if (hidden.none { x in it }) rect(x, horizon, fine, fine, WidgetCanvas.faded(ink.primary, 140))
    }

    // The card

    private fun WidgetCanvas.card(area: Area) {
        val pad = px(if (min(area.width, area.height) / density < 150f) 13f else 16f)
        val inner = Area(area.left + pad, area.top + pad, area.right - pad, area.bottom - pad)
        val small = WidgetText.Small
        val body = WidgetText.Body
        val dot = iconDot(15f)
        val titleBase = inner.top + capHeight(small)
        tinyIcon(tile.icon, inner.left, titleBase - (capHeight(small) + 20 * dot) / 2, dot, ink.muted)
        text(tile.title, inner.left + 20 * dot + px(5f), titleBase, inner.width - 20 * dot - px(5f), ink.muted, small)
        val top = titleBase + px(6f)

        when (val gauge = tile.gauge) {
            is TileGauge.Compass, is TileGauge.Barometer -> return dial(Area(inner.left, top, inner.right, inner.bottom), gauge)
            else -> Unit
        }

        val number = listOf(WidgetText.Number, WidgetText.Large, body).firstOrNull { valueWidth(it) <= inner.width } ?: body
        val valueBase = top + px(5f) + capHeight(number)
        val taken = text(tile.value, inner.left, valueBase, inner.width, ink.primary, number)
        tile.unit?.let { text(it, inner.left + taken + px(5f), valueBase, inner.width - taken - px(5f), ink.secondary, body, small) }
        var foot = valueBase
        // What stands over the chart beside it is not said twice
        val hasSecond = tile.second != null && (area.width == width || tile.second != tile.peak) && inner.bottom - foot > px(58f)
        if (hasSecond) {
            foot += px(8f) + capHeight(body)
            text(tile.second, inner.left, foot, inner.width, if (tile.metric == TileMetric.FEELS_LIKE) ink.muted else ink.primary, body, small)
        }

        val room = inner.bottom - foot
        val noteStep = px(small.dp * 1.35f)
        // Beside the full chart of the hours there is no need for a small one
        val isTold = tile.gauge is TileGauge.Fall && area.width < width
        val gaugeHigh = if (tile.gauge == TileGauge.None || isTold || tile.metric == TileMetric.VISIBILITY) 0 else px(24f)
        val lines = tile.note?.let { note -> min(parts.wrap(note, inner.width, small).size, ((room - gaugeHigh - px(4f)) / noteStep).coerceIn(0, 3)) } ?: 0
        if (lines > 0) parts.paragraph(tile.note.orEmpty(), Area(inner.left, 0, inner.right, inner.bottom), lines, ink.secondary, small, isAtBottom = true)
        val noteTop = if (lines > 0) inner.bottom - noteStep * (lines - 1) - capHeight(small) else inner.bottom
        // Scales stand at one height in all tiles that stand in a row, whatever their notes
        val isLine = tile.gauge is TileGauge.Scale || tile.gauge is TileGauge.Fill || tile.gauge is TileGauge.Range
        val lineTop = inner.bottom - noteStep - capHeight(small)
        val between = Area(inner.left, foot + px(8f), inner.right, (if (isLine && lines < 3) min(lineTop, noteTop) else noteTop) - px(8f))
        if (between.height < px(7f) || isTold) return
        when (val gauge = tile.gauge) {
            is TileGauge.Scale -> parts.scale(inner.left, between.bottom - px(5f), inner.width, gauge.fraction, gauge.colors)
            // The view behind it says it better than a bar
            is TileGauge.Fill -> if (tile.metric != TileMetric.VISIBILITY) fillBar(between, gauge)
            is TileGauge.Range -> parts.scale(inner.left, between.bottom - px(5f), inner.width, gauge.fraction, WARMTH)
            is TileGauge.Sun -> horizon = sunPath(Area(area.left, between.top - px(2f), area.right, between.bottom + px(2f)), gauge.card)
            is TileGauge.Usual -> usual(between, gauge)
            is TileGauge.Fall -> if (gauge.hours.take(FALL_HOURS).any { it.precipMm > 0f }) bars(between, gauge.hours)
            else -> Unit
        }
    }

    private fun WidgetCanvas.valueWidth(type: WidgetType): Int =
        line(tile.value, type).width + (tile.unit?.let { px(5f) + line(it, WidgetText.Small).width } ?: 0)

    private fun WidgetCanvas.fillBar(area: Area, gauge: TileGauge.Fill) {
        val high = dots(WidgetParts.SCALE_DP)
        val w = area.width / fine * fine
        val top = area.bottom - px(5f) - high / 2
        pill(area.left, top, w, high) { _, _, _ -> ink.track }
        val fraction = gauge.fraction ?: return
        val end = ((w - high) * fraction / fine).roundToInt() * fine + high
        pill(area.left, top, end, high) { _, _, _ -> ink.shade(gauge.color) }
    }

    private fun WidgetCanvas.bars(area: Area, hours: List<HourReading>) {
        val shown = hours.take(FALL_HOURS)
        val pitch = area.width / shown.size.toFloat()
        val bar = dots(pitch / density * 0.55f)
        shown.forEachIndexed { i, hour ->
            val high = max(fine, (ForecastChartMath.intensity(hour.precipMm) * area.height / fine).roundToInt() * fine)
            rect(area.left + (pitch * i).roundToInt(), area.bottom - high, bar, high, if (hour.precipMm > 0f) ink.shade(if (hour.isSnow) SNOW else RAIN) else ink.track)
        }
    }

    /** The compass and the barometer fill the card, with the reading in the middle. */
    private fun WidgetCanvas.dial(area: Area, gauge: TileGauge) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val hasNote = tile.note != null && area.height > px(92f)
        val foot = if (hasNote) area.bottom - capHeight(small) - px(7f) else area.bottom
        val radius = min(area.width, foot - area.top) / 2
        val x = area.centreX
        val y = area.top + (foot - area.top) / 2
        val type = listOf(WidgetText.Large, body).firstOrNull { line(tile.value, it).width <= radius * 1.1f } ?: small
        var base = y + capHeight(type) / 2 - px(5f)
        if (gauge is TileGauge.Compass) {
            compass(x, y, radius / DIAL_REACH, gauge.fromDeg)
        } else if (gauge is TileGauge.Barometer) {
            barometer(x, y, radius / DIAL_REACH_BAROMETER, gauge.needleDeg)
            if (radius > px(44f)) {
                trendSign(x, y - (radius * 0.40f).roundToInt(), 5f, gauge.trend)
                base += px(5f)
            }
        }
        textCentred(tile.value, x, base, (radius * 1.2f).roundToInt(), ink.primary, type)
        tile.unit?.let { textCentred(it, x, base + px(5f) + capHeight(small), radius, ink.secondary, small) }
        if (hasNote) textCentred(tile.note, x, area.bottom, area.width, ink.secondary, small)
    }

    // The hours beside the card

    private fun WidgetCanvas.ahead(area: Area) {
        val pad = px(16f)
        val small = WidgetText.Small
        val inner = Area(area.left, area.top + pad, area.right - pad, area.bottom - pad)
        if (tile.pollutants.isNotEmpty()) return pollutants(inner, hasAmounts = true)
        if (tile.months.isNotEmpty()) return months(inner, hasNames = true)
        val hours = parts.hoursAhead ?: return
        if (tile.gauge is TileGauge.Fall) return parts.fall(hours, inner)
        val foot = inner.bottom - capHeight(small) - px(7f)
        hourly(Area(inner.left, inner.top + capHeight(small) + px(8f), inner.right, foot), HOURS_SHOWN)
        rect(inner.left, foot, inner.width, fine, ink.rule)
        tile.peak?.let { text(it, inner.left, inner.top + capHeight(small), inner.width, ink.secondary, small) }
        for (i in 0 until HOURS_SHOWN step LABEL_EVERY) {
            val label = hours.getOrNull(i)?.label ?: break
            text(label, inner.left + inner.width * i / HOURS_SHOWN, inner.bottom, inner.width * LABEL_EVERY / HOURS_SHOWN - px(4f), ink.secondary, small)
        }
    }

    /** What the air holds: each on the scale of the index, whose worst is the figure on the card. */
    private fun WidgetCanvas.pollutants(area: Area, hasAmounts: Boolean) {
        val small = WidgetText.Small
        val colors = (tile.gauge as? TileGauge.Scale)?.colors ?: return
        val pitch = area.height / tile.pollutants.size.toFloat()
        val names = tile.pollutants.maxOf { line(it.name, small).width }
        val amounts = if (hasAmounts) tile.pollutants.maxOf { line("${it.amount.roundToInt()}", small).width } + px(8f) else 0
        val left = area.left + names + px(9f)
        val high = dots(WidgetParts.SCALE_DP)
        val w = (area.right - amounts - left) / fine * fine
        tile.pollutants.forEachIndexed { i, one ->
            val middle = area.top + (pitch * (i + 0.5f)).roundToInt()
            val base = middle + capHeight(small) / 2
            text(one.name, area.left, base, names, ink.secondary, small)
            pill(left, middle - high / 2, w, high) { _, _, _ -> ink.track }
            val end = max(high, (w * one.share / fine).roundToInt() * fine)
            pill(left, middle - high / 2, end, high) { x, column, row -> ink.shade(WidgetParts.alongScale(colors, x / w, column, row)) }
            if (hasAmounts) textRight("${one.amount.roundToInt()}", area.right, base, amounts, ink.primary, small)
        }
    }

    /** From the usual low to the usual high of every month, and the present one brighter. */
    private fun WidgetCanvas.months(area: Area, hasNames: Boolean) {
        val small = WidgetText.Small
        val foot = if (hasNames) area.bottom - capHeight(small) - px(7f) else area.bottom
        val lowest = tile.months.minOf { it.start }
        val span = (tile.months.maxOf { it.endInclusive } - lowest).coerceAtLeast(1f)
        val pitch = area.width / 12f
        val bar = dots(pitch / density * 0.5f)
        fun level(celsius: Float) = foot - ((celsius - lowest) / span * (foot - area.top - bar)).roundToInt()
        tile.months.forEachIndexed { i, month ->
            val left = area.left + (pitch * (i + 0.5f)).roundToInt() - bar / 2
            val top = level(month.endInclusive) - bar
            val high = ((level(month.start) - top) / fine).coerceAtLeast(1) * fine
            for (row in 0 until high / fine) {
                val inset = if (row == 0 || row == high / fine - 1) min(fine, bar / 3) else 0
                val warmth = 1f - (top + row * fine - area.top) / (foot - area.top).toFloat()
                for (column in 0 until bar / fine) {
                    val x = column * fine
                    if (x < inset || x >= bar - inset) continue
                    rect(left + x, top + row * fine, fine, fine, WidgetCanvas.faded(ink.shade(WidgetParts.alongScale(WARMTH, warmth, column, row)), if (i == tile.month) 255 else 120))
                }
            }
            if (hasNames) textCentred(parts.monthLetter(i + 1), left + bar / 2, area.bottom, pitch.toInt() + px(2f), if (i == tile.month) ink.primary else ink.muted, small)
        }
    }

    /** Today above what is usual for the day, on one scale. */
    private fun WidgetCanvas.usual(area: Area, gauge: TileGauge.Usual) {
        val small = WidgetText.Small
        val lowest = min(gauge.today.start, gauge.usual.start) - 1f
        val span = max(gauge.today.endInclusive, gauge.usual.endInclusive) + 1f - lowest
        val high = dots(WidgetParts.SCALE_DP)
        val w = area.width / fine * fine
        val step = min(area.height / 2, px(29f))
        listOf(Triple(gauge.today, gauge.names.first, gauge.highs.first), Triple(gauge.usual, gauge.names.second, gauge.highs.second)).forEachIndexed { i, (range, name, value) ->
            val foot = area.bottom - step * (1 - i)
            val isToday = i == 0
            // Where it gets low the bars alone still say which is warmer
            if (step >= px(23f)) {
                val said = textRight(value, area.right, foot - high - px(5f), area.width / 2, if (isToday) ink.primary else ink.secondary, small)
                text(name, area.left, foot - high - px(5f), area.width - said - px(6f), ink.secondary, small)
            }
            pill(area.left, foot - high, w, high) { _, _, _ -> ink.track }
            val from = ((range.start - lowest) / span * w / fine).roundToInt() * fine
            val to = max(from + high, ((range.endInclusive - lowest) / span * w / fine).roundToInt() * fine)
            pill(area.left + from, foot - high, to - from, high) { x, column, row ->
                if (isToday) ink.shade(WidgetParts.alongScale(WARMTH, (from + x) / w, column, row)) else ink.muted
            }
        }
    }

    /** A bar for each hour. The scale does not follow the values alone: a calm day has to look calm. */
    private fun WidgetCanvas.hourly(area: Area, atMost: Int) {
        val values = tile.ahead.take(atMost)
        val (from, to) = tile.span
        val pitch = area.width / atMost.toFloat()
        val bar = max(fine, ((pitch * 0.62f) / fine).roundToInt() * fine)
        values.forEachIndexed { i, value ->
            val share = ((value - from) / (to - from)).coerceIn(0f, 1f)
            val high = max(fine, (share * area.height / fine).roundToInt() * fine)
            shape(area.left + (pitch * i).roundToInt(), area.bottom - high, bar, high) { _, y, column, row ->
                val up = (high - y) / area.height
                val color = when (tile.gauge) {
                    is TileGauge.Scale -> WidgetParts.alongScale(tile.gauge.colors, (from + up * (to - from)) / UV_TOP, column, row)
                    is TileGauge.Range -> WidgetParts.alongScale(WARMTH, up, column, row)
                    else -> BAR
                }
                WidgetCanvas.faded(ink.shade(color), if (i == 0) 255 else 190)
            }
        }
    }

    companion object {
        /** The outer edge of the compass and of the barometer, as shares of their card. */
        private const val DIAL_REACH = 0.2665f
        private const val DIAL_REACH_BAROMETER = 0.366f
        private const val LITTLE_BARS = 8
        private const val ROW_GAP_DP = 14f
        private const val HOURS_SHOWN = 24
        private const val LABEL_EVERY = 6
        private const val UV_TOP = 11f
        private const val RAIN = 0xFF2FB4E6.toInt()
        private const val SNOW = 0xFFF6FAFF.toInt()
        private const val BAR = 0xFF7CD4FF.toInt()

        /** From the coldest of the day to the warmest. */
        val WARMTH = intArrayOf(0xFF5DC4FF.toInt(), 0xFF9DE6FF.toInt(), 0xFFFFE055.toInt(), 0xFFFF9640.toInt())
    }
}
