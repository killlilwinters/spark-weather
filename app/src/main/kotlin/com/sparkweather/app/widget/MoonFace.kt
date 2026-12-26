package com.sparkweather.app.widget

import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.shortDate
import com.sparkweather.app.clockLabel
import com.sparkweather.app.displayMoonPhase
import com.sparkweather.app.percent
import com.sparkweather.core.data.MoonAstronomy
import com.sparkweather.core.data.MoonPhaseTable
import com.sparkweather.core.model.MoonGeometry
import com.sparkweather.core.model.MoonPhaseKind
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.StillMoon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

/** One night of the calendar. [phase] is the Moon's at noon, as in the app's calendar. */
internal class MoonNight(val dayOfMonth: Int, val phase: Float)

/** The Moon over one place at one moment. Worked out on the phone, so it needs no forecast and is never out of date. */
internal class MoonReading(
    /** 0 is new and 0.5 full. */
    val phase: Float,
    /** Counter-clockwise lean of its north, as it hangs in the sky of the place. */
    val leanRad: Float,
    val name: String,
    val illumination: String,
    /** The next one of the two, with its time. */
    val nextEvent: String?,
    val moonrise: String?,
    val moonset: String?,
    val nextFull: String?,
    val nights: List<MoonNight>
) {
    companion object {
        const val NIGHTS = 28

        fun at(place: SavedLocation, zone: ZoneId, nowMs: Long, is24Hour: Boolean, strings: AppStrings): MoonReading {
            val nowSec = nowMs / 1000
            val moon = MoonAstronomy(place.latitude, place.longitude, zone)
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val table = MoonPhaseTable(moon.phaseEvents(nowSec - 40 * DAY_S, nowSec + 40 * DAY_S), zone)
            val days = (0L..2L).map { moon.day(today.plusDays(it)) }
            val rise = days.firstNotNullOfOrNull { day -> day.riseEpochSec?.takeIf { it > nowSec } }
            val set = days.firstNotNullOfOrNull { day -> day.setEpochSec?.takeIf { it > nowSec } }
            fun clock(sec: Long) = clockLabel(sec, zone, is24Hour)
            return MoonReading(
                phase = phaseOf(moon.geometry(nowSec)),
                leanRad = moon.skyTiltRad(nowSec).toFloat(),
                name = table.nameAt(nowSec)?.let(strings::displayMoonPhase).orEmpty(),
                illumination = strings.percent((moon.illumination(nowSec) * 100).roundToInt()),
                nextEvent = when {
                    rise != null && (set == null || rise < set) -> strings.get(R.string.card_moon_rise_note, clock(rise))
                    set != null -> strings.get(R.string.card_moon_set_note, clock(set))
                    else -> null
                },
                moonrise = rise?.let(::clock),
                moonset = set?.let(::clock),
                nextFull = table.next(MoonPhaseKind.FULL, nowSec)?.let {
                    strings.shortDate(Instant.ofEpochSecond(it.epochSec).atZone(zone).toLocalDate())
                },
                nights = List(NIGHTS) { night(moon, zone, today.plusDays(it.toLong())) }
            )
        }

        private fun night(moon: MoonAstronomy, zone: ZoneId, date: LocalDate) =
            MoonNight(date.dayOfMonth, phaseOf(moon.geometry(date.atTime(12, 0).atZone(zone).toEpochSecond())))

        /** The phase whose light falls from the same side. */
        fun phaseOf(geometry: MoonGeometry): Float {
            val turn = atan2(geometry.lightX, -geometry.lightZ) / (2f * PI.toFloat())
            return if (turn < 0f) turn + 1f else turn
        }

        private const val DAY_S = 86_400L
    }
}

/** The Moon widget: a night of its own at any hour, or on one cell the Moon alone on the wallpaper. */
internal class MoonFace(private val parts: WidgetParts, private val moon: MoonReading) {
    private val canvas = parts.canvas
    private val ink = canvas.ink
    private val strings = parts.units.strings

    fun draw(layout: TileLayout) = with(canvas) {
        when (layout) {
            TileLayout.BEAD -> moonAt(width / 2, height / 2, min(width, height), hasHalo = false, isAlone = true)
            TileLayout.PILL -> pill()
            TileLayout.CARD -> if (heightDp >= TALL_DP) tall() else card()
            TileLayout.WIDE -> if (heightDp >= TALL_DP) tall() else wide(Area(0, 0, width, height))
        }
    }

    /** [size] is the disc's width in pixels; the halo reaches beyond it. */
    private fun WidgetCanvas.moonAt(x: Int, y: Int, size: Int, hasHalo: Boolean = true, phase: Float = moon.phase, lean: Float = moon.leanRad, grain: Int = cell, isAlone: Boolean = false) {
        // An even number of cells, so that both halves are alike
        val side = (size / (if (hasHalo) 2f * StillMoon.RADIUS_WITH_HALO else 1f) / grain / 2f).toInt() * 2
        if (side < 2) return
        val cells = StillMoon.paint(side, phase, lean, hasHalo, isAlone)
        val left = (x / grain.toFloat()).roundToInt() * grain - side / 2 * grain
        val top = (y / grain.toFloat()).roundToInt() * grain - side / 2 * grain
        // Alone on the wallpaper it has to stay within the widget
        val fitLeft = if (hasHalo) left else left.coerceIn(0, (width - side * grain).coerceAtLeast(0))
        val fitTop = if (hasHalo) top else top.coerceIn(0, (height - side * grain).coerceAtLeast(0))
        for (i in cells.indices) if (cells[i] ushr 24 != 0) {
            val x = fitLeft + i % side * grain
            val y = fitTop + i / side * grain
            // It has no color of its own to take away, but its dark side has to stay dark under a tint
            if (ink.isTinted) fill(shadow, x, y, grain, grain, DARK_SIDE and (cells[i] and (0xFF shl 24) or 0xFFFFFF))
            rect(x, y, grain, grain, if (ink.isTinted) lightOf(cells[i]) else cells[i])
        }
    }

    private fun lightOf(argb: Int): Int =
        ((argb ushr 24) * WidgetGround.luminance(argb)).roundToInt() shl 24 or 0xFFFFFF

    private fun WidgetCanvas.pill() {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val size = height - px(18f)
        moonAt(px(10f) + size / 2, height / 2, size)
        val isWide = widthDp >= 250f
        val left = size + px(if (isWide) 24f else 18f)
        val full = moon.nextFull.takeIf { isWide }
        val right = width - px(if (isWide) 28f else 10f)
        parts.words(moon.name, listOfNotNull(moon.illumination, moon.nextEvent), left, if (full == null) right - left else (right - left) * 3 / 5)
        if (full != null) {
            val room = (right - left) * 2 / 5 - px(8f)
            textRight(strings.get(R.string.moon_row_next_full), right, height / 2 - px(5f), room, ink.secondary, small)
            textRight(full, right, height / 2 + px(5f) + capHeight(body), room, ink.primary, body, small)
        }
    }

    private fun WidgetCanvas.card() {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val pad = px(if (widthDp < 150f) 13f else 16f)
        val foot = height - pad
        val nameBase = foot - capHeight(small) - px(8f)
        moon.nextEvent?.let { text(it, pad, foot, width - 2 * pad, ink.secondary, small) }
        text(moon.name, pad, nameBase, width - 2 * pad, ink.primary, body, small)
        val room = nameBase - capHeight(body)
        moonAt(width / 2, room / 2 + px(3f), min(room - px(22f), width - 2 * pad))
        textRight(moon.illumination, width - pad, pad + capHeight(small), width / 3, ink.muted, small)
    }

    private fun WidgetCanvas.wide(area: Area) {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val pad = px(16f)
        val size = area.height - 2 * pad
        moonAt(area.left + pad + size / 2, area.centreY, min(size, area.width * 2 / 5))
        val left = area.left + pad + min(size, area.width * 2 / 5) + px(20f)
        val right = area.right - pad
        val rows = listOf(
            R.string.moon_row_illumination to moon.illumination,
            R.string.moon_row_moonrise to moon.moonrise,
            R.string.moon_row_moonset to moon.moonset,
            R.string.moon_row_next_full to moon.nextFull
        ).mapNotNull { (name, value) -> value?.let { strings.get(name) to it } }
        val nameBase = area.top + pad + capHeight(body)
        text(moon.name, left, nameBase, right - left, ink.primary, body, small)
        val top = nameBase + px(9f)
        parts.rule(left, top, right - left)
        val pitch = (area.bottom - pad + px(4f) - top) / rows.size.toFloat()
        rows.forEachIndexed { i, (name, value) ->
            val base = (top + pitch * (i + 0.5f)).roundToInt() + capHeight(small) / 2 + px(1f)
            val taken = textRight(value, right, base, (right - left) / 2, ink.primary, small)
            text(name, left, base, right - left - taken - px(8f), ink.muted, small)
        }
    }

    /** The four weeks from tonight on, below the Moon of now. */
    private fun WidgetCanvas.tall() {
        val small = WidgetText.Small
        val pad = px(16f)
        val split = (height * if (widthDp < 250f) 0.52f else 0.46f).roundToInt()
        if (widthDp >= 250f) wide(Area(0, 0, width, split)) else WidgetText.Body.let { body ->
            val nameBase = split - px(22f)
            text(moon.name, pad, nameBase, width - 2 * pad, ink.primary, body, small)
            moon.nextEvent?.let { text(it, pad, split - px(5f), width - 2 * pad, ink.secondary, small) }
            val room = nameBase - capHeight(body)
            moonAt(width / 2, room / 2 + px(3f), min(room - px(20f), width - 2 * pad))
        }
        parts.rule(pad, split + px(4f), width - 2 * pad)
        val top = split + px(10f)
        val pitch = (width - 2 * pad) / WEEK.toFloat()
        val hasDates = pitch >= px(34f)
        val rows = ((height - pad + px(4f) - top) / px(if (hasDates) 40f else 24f)).coerceIn(1, moon.nights.size / WEEK)
        val rise = (height - pad + px(4f) - top) / rows.toFloat()
        // Small moons in fine cells: in the coarsest ones the phases would look alike
        val grain = min(cell, px(MOST_LITTLE_CELL_DP)).coerceAtLeast(fine)
        val size = min(min(pitch - px(5f), rise - if (hasDates) px(18f) else px(5f)), px(30f).toFloat()).toInt()
        moon.nights.take(rows * WEEK).forEachIndexed { i, night ->
            val x = (pad + pitch * (i % WEEK + 0.5f)).roundToInt()
            val y = (top + rise * (i / WEEK + 0.5f)).roundToInt()
            // Lunar north is up in every calendar of the app
            moonAt(x, if (hasDates) y - px(6f) else y, size, hasHalo = false, phase = night.phase, lean = 0f, grain = grain)
            if (hasDates) {
                textCentred(night.dayOfMonth.toString(), x, y - px(6f) + size / 2 + px(5f) + capHeight(small), pitch.toInt(), if (i == 0) ink.primary else ink.muted, small)
            }
        }
    }

    companion object {
        const val TALL_DP = 250f
        private const val DARK_SIDE = 0xD0060C14.toInt()
        private const val WEEK = 7
        private const val MOST_LITTLE_CELL_DP = 1.1f

        /** A clear night, whatever the hour and the weather: the Moon's own sky. */
        val Night = WeatherSceneState(
            condition = WeatherCondition.CLEAR_NIGHT, solarElevationDeg = -40f, cloudCover = 0f, precipIntensity = 0f, windSpeed = 0f
        )
    }
}
