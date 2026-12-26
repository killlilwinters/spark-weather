package com.sparkweather.app.widget

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What a forecast widget shows in a given size, in dp. The three sizes of the picker can all be resized into any of these. */
internal enum class ForecastLayout {
    /** One cell: the icon and the temperature. */
    TINY,

    /** One row: the temperature, and with more width the coming hours. */
    STRIP,

    /** The iPhone's small widget. */
    SMALL,

    /** Small above, days below: two cells wide and three or more high. */
    TALL,

    /** The iPhone's medium widget: the header and the hours, or the coming rain. */
    MEDIUM,

    /** The iPhone's large and, with more height, its largest: header, hours and days. */
    LARGE;

    companion object {
        const val WIDE_DP = 232f
        const val LOW_DP = 112f
        const val HIGH_DP = 250f
        private const val NARROW_DP = 118f

        fun of(widthDp: Float, heightDp: Float): ForecastLayout = when {
            heightDp < LOW_DP -> if (widthDp < NARROW_DP) TINY else STRIP
            widthDp < NARROW_DP -> if (heightDp < HIGH_DP) TINY else TALL
            widthDp < WIDE_DP -> if (heightDp < HIGH_DP) SMALL else TALL
            else -> if (heightDp < HIGH_DP) MEDIUM else LARGE
        }

        /** The sun or moon stands where this layout has no text, or not at all. */
        fun discIn(layout: ForecastLayout): DiscPlace = when (layout) {
            TINY, STRIP -> DiscPlace.OUTSIDE
            // Beside the temperature, under the city's name, which may be long
            SMALL, TALL -> DiscPlace(0.81f, 0.262f)
            MEDIUM, LARGE -> DiscPlace(0.455f, 0.19f, 1.15f)
        }
    }
}

/** The Weather widget, in every size a launcher may give it. */
internal class ForecastFace(private val parts: WidgetParts, private val content: WidgetSubject.Weather) {
    private val canvas = parts.canvas
    private val ink = canvas.ink
    private val forecast = content.reading

    /** What must be read before the weather: that the place or the forecast is not what it seems. */
    private val warning = content.note ?: forecast.updatedLabel

    fun draw(layout: ForecastLayout) = with(canvas) {
        val pad = px(if (min(widthDp, heightDp) < 150f) 14f else 16f)
        val inner = Area(pad, pad, width - pad, height - pad)
        when (layout) {
            ForecastLayout.TINY -> tiny()
            ForecastLayout.STRIP -> strip()
            ForecastLayout.SMALL -> small(inner)
            ForecastLayout.TALL -> tall(inner)
            ForecastLayout.MEDIUM -> medium(inner)
            ForecastLayout.LARGE -> large(inner)
        }
    }

    private fun WidgetCanvas.tiny() {
        val pad = px(8f)
        val type = temperatureType(width - 2 * pad, min(heightDp * 0.40f, 34f))
        val temp = parts.temp(forecast.tempC)
        val dot = iconDot(min(30f, widthDp * 0.36f))
        val iconH = WidgetParts.ICON_ROWS * dot
        val gap = px(5f)
        val top = (height - iconH - gap - capHeight(type)) / 2
        forecast.icon?.let { weatherIcon(it, (width - 20 * dot) / 2, top, dot) }
        centredFigure(temp, width / 2, top + iconH + gap + capHeight(type), type)
    }

    /** Two cells: the city over the temperature, the icon over high and low. */
    private fun WidgetCanvas.shortStrip() {
        val pad = px(14f)
        val small = WidgetText.Small
        val dot = iconDot(WidgetParts.ICON_DP)
        val iconH = WidgetParts.ICON_ROWS * dot
        val type = temperatureType(px(84f), min(heightDp * 0.42f, 40f))
        val gap = px(9f)
        val top = (height - capHeight(small) - gap - capHeight(type)) / 2
        val cityBase = top + capHeight(small)
        val base = cityBase + gap + capHeight(type)
        val room = width - 2 * pad
        text(content.city, pad, cityBase, room - 20 * dot - px(6f), ink.primary, small)
        forecast.icon?.let { weatherIcon(it, width - pad - 19 * dot, cityBase - (capHeight(small) + iconH) / 2, dot) }
        val temp = line(parts.temp(forecast.tempC), type)
        temp.draw(pad, base, ink.primary)
        val left = room - temp.width - px(8f)
        val range = parts.highLow(forecast)
        if (warning == null && line(range, small).width > left) return
        textRight(warning ?: range, width - pad, base, left, ink.secondary, small)
    }

    /** Four cells: all of the small widget in one row, and the coming hours beside it. */
    private fun WidgetCanvas.strip() {
        if (widthDp < SHORT_STRIP_DP) return shortStrip()
        val pad = px(16f)
        val type = temperatureType(px(84f), min(heightDp * 0.5f, 44f))
        val temp = line(parts.temp(forecast.tempC), type)
        temp.draw(pad, (height + capHeight(type)) / 2, ink.primary)
        val small = WidgetText.Small
        val from = pad + temp.width + px(11f)
        val hoursFrom = from + px(STRIP_TEXT_DP) + px(12f)
        val hasHours = width - pad - hoursFrom >= px(2 * STRIP_HOUR_DP)
        val room = (if (hasHours) hoursFrom - px(12f) else width - pad) - from
        val dot = iconDot(WidgetParts.ICON_DP * 0.72f)
        val iconW = 20 * dot + px(4f)
        val lines = if (heightDp >= 64f) 3 else 2
        val step = px(17f)
        var base = (height + capHeight(small) - step * (lines - 1)) / 2
        if (lines == 3) {
            text(content.city, from, base, room, ink.primary, small)
            base += step
        }
        forecast.icon?.let { weatherIcon(it, from, base - (capHeight(small) + WidgetParts.ICON_ROWS * dot) / 2, dot) }
        text(warning ?: forecast.conditionLabel, from + iconW, base, room - iconW, ink.secondary, small)
        text(parts.highLow(forecast), from, base + step, room, ink.muted, small)
        if (hasHours) {
            val high = min(height - px(20f), px(58f))
            val area = Area(hoursFrom, (height - high) / 2, width - pad, (height + high) / 2)
            parts.hours(forecast.plainHours.drop(1), area, STRIP_HOUR_DP)
        }
    }

    private fun WidgetCanvas.small(inner: Area) {
        val headFoot = head(inner, inner.width)
        val small = WidgetText.Small
        val base = inner.bottom
        val step = px(18f)
        lastLine(inner, base)
        val second = base - step
        val hasThird = second - capHeight(small) - headFoot > px(26f)
        if (second - capHeight(small) > headFoot + px(2f)) {
            text(warning ?: forecast.fall ?: forecast.conditionLabel, inner.left, second, inner.width, if (warning != null) ink.muted else ink.primary, small)
        }
        val dot = iconDot(24f)
        val iconH = WidgetParts.ICON_ROWS * dot
        if (hasThird) forecast.icon?.let { weatherIcon(it, inner.left, second - capHeight(small) - px(7f) - iconH, dot) }
    }

    /** High and low, with the waves at the end of the line if there is room for all of them. */
    private fun WidgetCanvas.lastLine(inner: Area, baseline: Int) {
        val small = WidgetText.Small
        val taken = text(parts.highLow(forecast), inner.left, baseline, inner.width, ink.primary, small)
        val waves = forecast.waveHeightM?.let(parts.units::waveHeight) ?: return
        val badge = badgeWidth(waves)
        if (badgeFits(taken, badge, inner.width)) waveBadge(waves, inner.right - badge, baseline)
    }

    private fun WidgetCanvas.badgeWidth(waves: String): Int = 20 * iconDot(BADGE_ICON_DP) + px(3f) + line(waves, WidgetText.Small).width

    private fun WidgetCanvas.badgeFits(taken: Int, badge: Int, room: Int): Boolean = taken + badge + px(8f) <= room

    private fun WidgetCanvas.waveBadge(waves: String, left: Int, baseline: Int) {
        val dot = iconDot(BADGE_ICON_DP)
        waveIcon(left, baseline - (capHeight(WidgetText.Small) + 20 * dot) / 2, dot)
        text(waves, left + 20 * dot + px(3f), baseline, width, ink.primary, WidgetText.Small)
    }

    /** City and temperature. Returns the row below them. */
    private fun WidgetCanvas.head(inner: Area, room: Int, sizeDp: Float = min(50f, heightDp * 0.31f)): Int {
        val body = WidgetText.Body
        val cityBase = inner.top + capHeight(body)
        val arrow = if (content.isCurrentLocation) iconDot(12f) else 0
        val arrowRoom = if (arrow > 0) 20 * arrow + px(3f) else 0
        val city = text(content.city, inner.left, cityBase, room - arrowRoom, ink.primary, body, WidgetText.Small)
        if (arrow > 0) tinyIcon("nav", inner.left + city + px(4f), cityBase - (capHeight(body) + 20 * arrow) / 2, arrow, ink.primary)
        val type = temperatureType(room, sizeDp)
        val tempBase = cityBase + px(9f) + capHeight(type)
        line(parts.temp(forecast.tempC), type).draw(inner.left, tempBase, ink.primary)
        return tempBase
    }

    /** The largest temperature that fits, also with three figures and a minus. */
    private fun WidgetCanvas.temperatureType(room: Int, wantedDp: Float): WidgetType {
        var dp = wantedDp
        while (dp > 20f && line(parts.temp(forecast.tempC), WidgetText.temperature(dp)).width > room) dp -= 2f
        return WidgetText.temperature(dp)
    }

    private fun WidgetCanvas.centredFigure(text: String, centre: Int, baseline: Int, type: WidgetType) {
        val whole = line(text, type)
        val degree = whole.width - line(text.removeSuffix("°"), type).width
        // The degree sign hangs over by half, or the figures would look pushed to the left
        whole.draw(centre - (whole.width - degree / 2) / 2, baseline, ink.primary)
    }

    /** Icon, condition, high and low at the right edge. Returns the lowest baseline. */
    private fun WidgetCanvas.conditions(inner: Area, room: Int): Int {
        val small = WidgetText.Small
        val dot = iconDot(WidgetParts.ICON_DP)
        val iconH = WidgetParts.ICON_ROWS * dot
        val top = inner.top - dot * 2
        forecast.icon?.let { weatherIcon(it, inner.right - 19 * dot, top, dot) }
        forecast.waveHeightM?.let(parts.units::waveHeight)?.let { waves ->
            val badge = badgeWidth(waves)
            if (badgeFits(20 * dot, badge, room)) waveBadge(waves, inner.right - 20 * dot - px(8f) - badge, top + (iconH + capHeight(small)) / 2)
        }
        val first = top + iconH + px(6f) + capHeight(small)
        val line = warning ?: forecast.fall ?: forecast.conditionLabel
        textRight(line, inner.right, first, room, if (warning != null) ink.muted else ink.primary, small)
        textRight(parts.highLow(forecast), inner.right, first + px(17f), room, ink.primary, small)
        return first + px(17f)
    }

    private fun WidgetCanvas.header(inner: Area): Int {
        val left = inner.width * 9 / 20
        val right = inner.width - left - px(10f)
        return max(head(inner, left, 46f), conditions(inner, right))
    }

    private fun WidgetCanvas.medium(inner: Area) {
        val foot = header(inner)
        val high = min(inner.bottom - foot - px(12f), px(HOURS_DP))
        val area = Area(inner.left, inner.bottom - high, inner.right, inner.bottom)
        if (high < px(40f)) return
        if (forecast.isWet) parts.fall(forecast.plainHours, area) else parts.hours(forecast.hours, area)
    }

    private fun WidgetCanvas.large(inner: Area) {
        val gap = px(13f)
        val firstRule = header(inner) + gap
        parts.rule(inner.left, firstRule, inner.width)
        val hasFall = forecast.isWet
        var top = firstRule + gap
        val rowsLeft = { from: Int -> parts.daysIn(inner.bottom - from) }
        if (hasFall && rowsLeft(top + px(FALL_DP + HOURS_DP) + 3 * gap) >= 3) {
            parts.fall(forecast.plainHours, Area(inner.left, top, inner.right, top + px(FALL_DP)))
            top += px(FALL_DP) + gap
            parts.rule(inner.left, top, inner.width)
            top += gap
        }
        val hours = Area(inner.left, top, inner.right, top + px(HOURS_DP))
        if (hasFall && top == firstRule + gap) parts.fall(forecast.plainHours, hours) else parts.hours(forecast.hours, hours)
        val secondRule = hours.bottom + gap
        val daysTop = secondRule + px(7f)
        if (parts.daysIn(inner.bottom - daysTop) < 1 || forecast.days.isEmpty()) return
        parts.rule(inner.left, secondRule, inner.width)
        parts.days(forecast.days, forecast.tempC, Area(inner.left, daysTop, inner.right, inner.bottom + px(4f)), DAYS_AT_MOST)
    }

    private fun WidgetCanvas.tall(inner: Area) {
        val small = WidgetText.Small
        val foot = head(inner, inner.width, min(46f, widthDp * 0.3f))
        val first = foot + px(12f) + capHeight(small)
        text(warning ?: forecast.fall ?: forecast.conditionLabel, inner.left, first, inner.width, if (warning != null) ink.muted else ink.primary, small)
        val second = first + px(17f)
        lastLine(inner, second)
        val rule = second + px(12f)
        parts.rule(inner.left, rule, inner.width)
        val top = rule + px(6f)
        if (parts.daysIn(inner.bottom - top) >= 1) parts.days(forecast.days, forecast.tempC, Area(inner.left, top, inner.right, inner.bottom + px(4f)))
    }

    private companion object {
        const val HOURS_DP = 62f
        const val SHORT_STRIP_DP = 220f
        const val STRIP_TEXT_DP = 98f
        const val STRIP_HOUR_DP = 40f
        const val FALL_DP = 58f
        const val BADGE_ICON_DP = 14.5f

        /** As many as the iPhone's largest widget shows. */
        const val DAYS_AT_MOST = 10
    }
}

/** The iPhone's "Daily Forecast": today's weather and a row for each of the coming days, and nothing else. */
internal class DailyFace(private val parts: WidgetParts, private val content: WidgetSubject.Weather) {
    fun draw() = with(parts.canvas) {
        val forecast = content.reading
        val pad = px(if (min(widthDp, heightDp) < 150f) 14f else 16f)
        val inner = Area(pad, pad, width - pad, height - pad)
        val foot = header(inner, forecast)
        // Today is in the header
        val days = forecast.days.drop(1)
        val top = foot + px(8f)
        val room = Area(inner.left, top, inner.right, inner.bottom + px(4f))
        val rows = min(parts.daysIn(room.height), days.size)
        if (rows > 0) parts.days(days, null, room, rows)
    }

    /** City above the temperature at the left, the icon over high and low at the right. */
    private fun WidgetCanvas.header(inner: Area, forecast: WidgetReading): Int {
        val body = WidgetText.Body
        val small = WidgetText.Small
        val dot = iconDot(WidgetParts.ICON_DP)
        val cityBase = inner.top + capHeight(body)
        text(content.city, inner.left, cityBase, inner.width - 20 * dot - px(6f), ink.primary, body, small)
        forecast.icon?.let { weatherIcon(it, inner.right - 19 * dot, inner.top - 2 * dot, dot) }
        val type = WidgetText.temperature(min(34f, heightDp * 0.22f))
        val base = cityBase + px(9f) + capHeight(type)
        val temp = line(parts.temp(forecast.tempC), type)
        temp.draw(inner.left, base, ink.primary)
        val note = content.note ?: forecast.updatedLabel
        val room = inner.width - temp.width - px(8f)
        parts.rightRows(note ?: parts.highLow(forecast), inner.right, base, room, if (note == null) ink.primary else ink.secondary)
        return base
    }
}
