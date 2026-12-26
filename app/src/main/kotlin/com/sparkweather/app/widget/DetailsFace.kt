package com.sparkweather.app.widget

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The widget whose lines the user picks. With the usual four it is Apple's "Details". Without any it is a
 * window: the city's sky, its temperature and nothing else.
 */
internal class DetailsFace(
    private val parts: WidgetParts,
    private val content: WidgetSubject.Weather,
    private val tiles: List<TileContent>
) {
    private val canvas = parts.canvas
    private val ink = canvas.ink
    private val forecast = content.reading
    private val warning = content.note ?: forecast.updatedLabel

    val disc: DiscPlace get() = if (tiles.isEmpty()) DiscPlace(if (canvas.widthDp > 250f) 0.74f else 0.70f, 0.24f, 1.7f) else DiscPlace.OUTSIDE

    fun draw() = with(canvas) {
        val pad = px(if (min(widthDp, heightDp) < 150f) 13f else 16f)
        val inner = Area(pad, pad, width - pad, height - pad)
        when {
            tiles.isEmpty() -> window(inner)
            heightDp < LOW_DP -> row(inner)
            else -> list(inner)
        }
    }

    private fun WidgetCanvas.window(inner: Area) {
        val type = WidgetText.temperature(min(54f, heightDp * 0.36f))
        line(parts.temp(forecast.tempC), type).draw(inner.left, inner.bottom, ink.primary)
        val base = inner.bottom - capHeight(type) - px(9f)
        text(content.city, inner.left, base, inner.width, ink.primary, WidgetText.Body, WidgetText.Small)
        warning?.let { textRight(it, inner.right, inner.bottom, inner.width / 2, ink.muted, WidgetText.Small) }
    }

    /** Temperature, and as many values as fit beside it, each over its name. */
    private fun WidgetCanvas.row(inner: Area) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val type = WidgetText.temperature(min(38f, heightDp * 0.42f))
        val temp = line(parts.temp(forecast.tempC), type)
        val gap = px(8f)
        val top = (height - capHeight(small) - gap - capHeight(type)) / 2
        val upper = top + capHeight(small)
        val lower = upper + gap + capHeight(type)
        val headWidth = max(temp.width, min(line(content.city, small).width, px(82f)))
        text(content.city, inner.left, upper, headWidth, ink.primary, small)
        temp.draw(inner.left, lower, ink.primary)
        val from = inner.left + headWidth + px(14f)
        val count = min(tiles.size, max(1, (inner.right - from) / px(62f)))
        val pitch = (inner.right - from) / count
        tiles.take(count).forEachIndexed { i, tile ->
            val left = from + pitch * i
            val dot = iconDot(15f)
            tinyIcon(tile.icon, left, upper - (capHeight(small) + 20 * dot) / 2, dot, ink.muted)
            text(tile.short, left, lower, pitch - px(8f), ink.primary, body, small)
        }
    }

    private fun WidgetCanvas.list(inner: Area) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val dot = iconDot(WidgetParts.ICON_DP)
        val cityBase = inner.top + capHeight(body)
        text(content.city, inner.left, cityBase, inner.width - 20 * dot - px(6f), ink.primary, body, small)
        forecast.icon?.let { weatherIcon(it, inner.right - 19 * dot, inner.top - 2 * dot, dot) }
        val type = WidgetText.temperature(min(34f, heightDp * 0.22f))
        val base = cityBase + px(9f) + capHeight(type)
        val temp = line(parts.temp(forecast.tempC), type)
        temp.draw(inner.left, base, ink.primary)
        parts.rightRows(warning ?: parts.highLow(forecast), inner.right, base, inner.width - temp.width - px(8f), if (warning == null) ink.primary else ink.secondary)

        val isWide = widthDp >= WIDE_DP
        val columns = if (isWide && tiles.size > 2) 2 else 1
        val top = base + px(if (isWide) 14f else 10f)
        val room = inner.bottom - top
        val rows = min(max(1, room / px(ROW_DP)), (tiles.size + columns - 1) / columns)
        val shown = tiles.take(rows * columns)
        // Lines keep together: they do not drift apart in a tall widget with few of them
        val hasHours = isWide && room - rows * px(CLOSE_ROW_DP) >= px(HOURS_DP)
        val pitch = min(room / rows.toFloat(), px(if (hasHours) CLOSE_ROW_DP else MOST_ROW_DP).toFloat())
        val start = inner.bottom - pitch * rows
        val gap = px(22f)
        val columnWidth = (inner.width - gap * (columns - 1)) / columns
        val spare = (start - top).roundToInt()
        if (hasHours) {
            // Room left over goes to the hours, as in Apple's largest widget
            parts.rule(inner.left, top - px(2f), inner.width)
            val high = min(spare - px(22f), px(76f))
            val hoursTop = top + (spare - px(6f) - high) / 2
            parts.hours(forecast.hours, Area(inner.left, hoursTop, inner.right, hoursTop + high))
        }
        if (isWide) parts.rule(inner.left, (start - px(5f)).roundToInt().coerceAtLeast(base + px(7f)), inner.width)
        shown.forEachIndexed { i, tile ->
            val left = inner.left + (columnWidth + gap) * (i / rows)
            val line = (start + pitch * (i % rows + 0.5f)).roundToInt() + capHeight(small) / 2 + px(1f)
            val value = fit(tile.short, columnWidth * 3 / 5, small)
            value.draw(left + columnWidth - value.width, line, ink.primary)
            val icon = if (isWide) iconDot(14.5f) else 0
            if (icon > 0) tinyIcon(tile.icon, left, line - (capHeight(small) + 20 * icon) / 2, icon, ink.muted)
            val from = left + if (icon > 0) 20 * icon + px(6f) else 0
            text(tile.name, from, line, left + columnWidth - value.width - px(6f) - from, ink.secondary, small, WidgetText.Close, WidgetText.Tight)
        }
    }

    companion object {
        const val LOW_DP = 112f
        private const val WIDE_DP = 232f
        private const val ROW_DP = 17f
        private const val MOST_ROW_DP = 28f
        private const val CLOSE_ROW_DP = 21f
        private const val HOURS_DP = 82f

        /** More lines than this fit into no widget. */
        const val MOST_ITEMS = 8
    }
}
