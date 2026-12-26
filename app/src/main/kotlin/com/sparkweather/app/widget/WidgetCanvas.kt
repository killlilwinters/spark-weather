package com.sparkweather.app.widget

import com.sparkweather.app.mixArgb
import com.sparkweather.core.designsystem.PixelWeatherIconPalette
import com.sparkweather.core.designsystem.WaveIconGrid
import com.sparkweather.core.designsystem.WaveIconPalette
import com.sparkweather.core.designsystem.pixelTinyIconGrid
import com.sparkweather.core.designsystem.pixelWeatherIconGrid
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.PixelScale
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The colors of what stands on a widget. */
internal data class WidgetInk(
    val primary: Int = 0xFFF6FAFF.toInt(),
    val secondary: Int = 0xFFDDE7F2.toInt(),
    val muted: Int = 0xC8DDE7F2.toInt(),
    val rule: Int = 0x38FFFFFF,
    /** The dark bed of a bar. */
    val track: Int = 0x66060C14,
    /** Icons and scales in shades of white, as on Apple's clear and tinted widgets. */
    val isMonochrome: Boolean = false,
    /** Only alpha counts: the launcher puts one color in place of all of them. */
    val isTinted: Boolean = false
) {
    /** [argb] as this ink shows it: light stays strong, dark fades. */
    fun shade(argb: Int): Int {
        if (!isMonochrome) return argb
        val light = (0.30f * (argb ushr 16 and 0xFF) + 0.59f * (argb ushr 8 and 0xFF) + 0.11f * (argb and 0xFF)) / 255f
        val alpha = (argb ushr 24) * (0.30f + 0.70f * light).coerceAtMost(1f)
        return (alpha.roundToInt() shl 24) or (primary and 0xFFFFFF)
    }

    companion object {
        /** For Increase Contrast. */
        fun WidgetInk.strong() = copy(secondary = 0xFFF2F7FF.toInt(), muted = 0xFFDCE7F3.toInt(), rule = 0x80FFFFFF.toInt())
    }
}

/** A size and face of text. */
internal data class WidgetType(val face: WidgetFace, val dp: Float)

/**
 * A widget in the making: real screen pixels, on which text, icons and charts stand in whole dots of
 * their own. What is behind them ([ground]) and what is on it ([front]) stay apart: rain passes behind
 * the text and not through it, and a tinted widget hands both to the launcher, which colors them.
 */
internal class WidgetCanvas(
    val width: Int,
    val height: Int,
    val density: Float,
    /** The Pixel Size of this widget. Things too small for it stop growing at [fine]. */
    val cell: Int,
    private val glyphs: WidgetGlyphs,
    val ink: WidgetInk,
    /** Whether small text is set in Inter, see `TypographyMode.HYBRID_PIXEL_SANS`. */
    val isEasyToRead: Boolean = false
) {
    val ground = IntArray(width * height)

    /** What the content throws onto the ground. */
    val shadow = IntArray(width * height)
    val front = IntArray(width * height)

    /** The dots of charts, rings and large figures. */
    val fine: Int = min(cell, floor(FINE_DP * density).toInt()).coerceAtLeast(min(cell, PixelScale.FINEST.toInt()))

    val widthDp: Float get() = width / density
    val heightDp: Float get() = height / density

    fun px(dp: Float): Int = (dp * density).roundToInt()

    /** The nearest whole number of [fine] dots. */
    fun dots(dp: Float): Int = (dp * density / fine).roundToInt().coerceAtLeast(1) * fine

    // Text

    /** A line of text ready to be placed. */
    inner class Line(val text: String, private val mask: TextMask, private val scale: Int) {
        val width: Int get() = mask.width * scale

        fun draw(left: Int, baseline: Int, argb: Int) {
            val top = baseline - mask.baseline * scale
            val drop = max(scale, px(SHADOW_DP)).coerceAtMost(2 * scale)
            for (y in 0 until mask.height) for (x in 0 until mask.width) {
                val coverage = mask.at(x, y)
                if (coverage == 0) continue
                val at = argb ushr 24
                fill(shadow, left + x * scale + drop, top + y * scale + drop, scale, scale, faded(SHADOW, coverage * at / 255))
                fill(front, left + x * scale, top + y * scale, scale, scale, faded(argb, coverage))
            }
        }
    }

    private val lines = HashMap<Pair<String, WidgetType>, Line>()

    fun line(text: String, type: WidgetType): Line = lines.getOrPut(text to type) {
        val face = if (isEasyToRead && type.face == WidgetFace.PIXEL) EASY else type.face
        val wanted = type.dp * density
        when {
            face == WidgetFace.PIXEL -> {
                val dot = dotFor(wanted)
                if (dot == null) Line(text, glyphs.mask(text, face, wanted, isSmooth = true), 1)
                else Line(text, glyphs.mask(text, face, EM_DOTS, isSmooth = false), dot)
            }
            // Large figures are cut into the grid, small letters could not be read there
            wanted >= LARGE_DP * density -> Line(text, glyphs.mask(text, face, wanted / fine, isSmooth = false), fine)
            else -> Line(text, glyphs.mask(text, face, wanted * EASY_SCALE, isSmooth = true), 1)
        }
    }

    /** Screen pixels to a dot of the pixel font, or null where no whole number comes near enough. */
    private fun dotFor(wantedPx: Float): Int? =
        listOf(floor(wantedPx / EM_DOTS).toInt(), floor(wantedPx / EM_DOTS).toInt() + 1)
            .filter { it >= 1 && it * EM_DOTS / wantedPx in CLOSE_ENOUGH }
            .minByOrNull { abs(ln(it * EM_DOTS / wantedPx)) }

    /** How high capitals and figures stand above the baseline. */
    fun capHeight(type: WidgetType): Int = capHeights.getOrPut(type) {
        val face = if (isEasyToRead && type.face == WidgetFace.PIXEL) EASY else type.face
        val wanted = type.dp * density
        val (mask, scale) = when {
            face == WidgetFace.PIXEL -> dotFor(wanted).let {
                glyphs.mask("H", face, if (it == null) wanted else EM_DOTS, isSmooth = it == null) to (it ?: 1)
            }
            wanted >= LARGE_DP * density -> glyphs.mask("H", face, wanted / fine, isSmooth = false) to fine
            else -> glyphs.mask("H", face, wanted * EASY_SCALE, isSmooth = true) to 1
        }
        val top = (0 until mask.height).firstOrNull { y -> (0 until mask.width).any { mask.at(it, y) > 127 } } ?: 0
        (mask.baseline - top) * scale
    }

    private val capHeights = HashMap<WidgetType, Int>()

    /** [text] in the first of [types] that fits into [room], or the last one cut short with an ellipsis. */
    fun fit(text: String, room: Int, vararg types: WidgetType): Line {
        types.forEach { type -> line(text, type).let { if (it.width <= room) return it } }
        val type = types.last()
        var end = text.length
        while (end > 1) {
            end = text.offsetByCodePoints(end, -1)
            line(text.substring(0, end).trimEnd() + "…", type).let { if (it.width <= room) return it }
        }
        return line("", type)
    }

    /** Draws and returns the width taken. */
    fun text(text: String, left: Int, baseline: Int, room: Int, argb: Int, vararg types: WidgetType): Int =
        fit(text, room, *types).also { it.draw(left, baseline, argb) }.width

    fun textRight(text: String, right: Int, baseline: Int, room: Int, argb: Int, vararg types: WidgetType): Int =
        fit(text, room, *types).also { it.draw(right - it.width, baseline, argb) }.width

    fun textCentred(text: String, centre: Int, baseline: Int, room: Int, argb: Int, vararg types: WidgetType): Int =
        fit(text, room, *types).also { it.draw(centre - it.width / 2, baseline, argb) }.width

    // Icons

    /** Whole screen pixels to a dot of an icon that should be [dp] wide. */
    fun iconDot(dp: Float, columns: Int = ICON_COLUMNS): Int = (dp * density / columns).roundToInt().coerceAtLeast(1)

    fun weatherIcon(kind: HourlyIconKind, left: Int, top: Int, dot: Int) =
        grid(pixelWeatherIconGrid(kind), left, top, dot) { PixelWeatherIconPalette[it]?.toArgb()?.let(ink::shade) }

    /** An interface icon in the color [argb]. */
    fun tinyIcon(type: String, left: Int, top: Int, dot: Int, argb: Int) =
        grid(pixelTinyIconGrid(type), left, top, dot) {
            when (it) {
                'W', 'Y' -> argb
                'C' -> faded(argb, 184)
                'B' -> faded(argb, 140)
                else -> null
            }
        }

    fun waveIcon(left: Int, top: Int, dot: Int) =
        grid(WaveIconGrid, left, top, dot) { WaveIconPalette[it]?.toArgb()?.let(ink::shade) }

    private inline fun grid(rows: List<String>, left: Int, top: Int, dot: Int, color: (Char) -> Int?) {
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, cell ->
                color(cell)?.let {
                    fill(shadow, left + x * dot + dot, top + y * dot + dot, dot, dot, SOFT_SHADOW)
                    fill(front, left + x * dot, top + y * dot, dot, dot, it)
                }
            }
        }
    }

    // Shapes

    fun rect(left: Int, top: Int, w: Int, h: Int, argb: Int) = fill(front, left, top, w, h, argb)

    /** A shape made of [fine] dots within a box; [color] is asked for the middle of each, in pixels from the box's corner. */
    inline fun shape(left: Int, top: Int, w: Int, h: Int, dot: Int = fine, color: (x: Float, y: Float, column: Int, row: Int) -> Int) {
        for (row in 0 until (h + dot - 1) / dot) for (column in 0 until (w + dot - 1) / dot) {
            val argb = color((column + 0.5f) * dot, (row + 0.5f) * dot, column, row)
            if (argb ushr 24 != 0) rect(left + column * dot, top + row * dot, min(dot, w - column * dot), min(dot, h - row * dot), argb)
        }
    }

    /** Takes everything off a part of it, down to the ground. */
    fun clear(left: Int, top: Int, w: Int, h: Int) {
        for (y in max(0, top) until min(height, top + h)) for (x in max(0, left) until min(width, left + w)) front[y * width + x] = 0
    }

    /** Lays [argb] over a part of [layer]. */
    fun fill(layer: IntArray, left: Int, top: Int, w: Int, h: Int, argb: Int) {
        val alpha = argb ushr 24
        if (alpha == 0) return
        for (y in max(0, top) until min(height, top + h)) for (x in max(0, left) until min(width, left + w)) {
            val i = y * width + x
            layer[i] = if (alpha == 255) argb else over(layer[i], argb)
        }
    }

    /** Both layers in one picture. */
    fun flattened(): IntArray = IntArray(width * height) { over(ground[it], front[it]) }

    companion object {
        /** As `FinePixels` on the main screen. */
        const val FINE_DP = 1.1f

        /** From here on Inter is set in dots, like the header of the main screen. */
        const val LARGE_DP = 24f
        const val EM_DOTS = 16f
        const val ICON_COLUMNS = 20
        val EASY = WidgetFace.REGULAR

        /** Inter looks larger than the pixel font at the same size. */
        const val EASY_SCALE = 0.94f

        /** How far a whole dot may miss the wanted size of the text. */
        val CLOSE_ENOUGH = 0.81f..1.2f
        const val SHADOW_DP = 0.7f
        val SHADOW = 0x8C0A1118.toInt()
        const val SOFT_SHADOW = 0x380A1118

        fun faded(argb: Int, share: Int): Int = ((argb ushr 24) * share / 255 shl 24) or (argb and 0xFFFFFF)

        /** [top] over [below], both with alpha. */
        fun over(below: Int, top: Int): Int {
            val alpha = top ushr 24
            if (alpha == 255 || below == 0) return top
            if (alpha == 0) return below
            val under = (below ushr 24) * (255 - alpha) / 255
            val total = alpha + under
            fun channel(shift: Int) = ((top ushr shift and 0xFF) * alpha + (below ushr shift and 0xFF) * under) / total
            return (total shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }

        fun mix(from: Int, to: Int, t: Float): Int = mixArgb(from, to, t.coerceIn(0f, 1f))
    }
}
