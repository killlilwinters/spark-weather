package com.sparkweather.app.widget

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.roundToInt

/** The faces a widget sets text in. */
internal enum class WidgetFace {
    /** DotGothic16, drawn on a grid of 16 dots to the em. */
    PIXEL,

    /** Inter as on the main screen: the light one for the temperature, the others for easier-to-read text. */
    LIGHT,
    REGULAR,
    SEMIBOLD
}

/**
 * One line of text as coverage, 0 to 255 for each pixel. [baseline] is the row under the letters'
 * feet; the picture reaches from the left edge of the first letter's ink to the right edge of the last.
 */
internal class TextMask(val width: Int, val height: Int, val baseline: Int, val coverage: ByteArray) {
    fun at(x: Int, y: Int): Int = coverage[y * width + x].toInt() and 0xFF

    companion object {
        val Empty = TextMask(0, 0, 0, ByteArray(0))

        /** Cuts the empty columns off both ends of a drawn line, so that ink lines up with ink. */
        fun trimmed(width: Int, height: Int, baseline: Int, alpha: (x: Int, y: Int) -> Int): TextMask {
            fun hasInk(x: Int) = (0 until height).any { alpha(x, it) > INK }
            val left = (0 until width).firstOrNull(::hasInk) ?: return Empty
            val right = (width - 1 downTo left).first(::hasInk)
            val w = right - left + 1
            return TextMask(w, height, baseline, ByteArray(w * height) { alpha(left + it % w, it / w).toByte() })
        }

        private const val INK = 24
    }
}

/**
 * The outlines of letters, filled with smooth edges. The widgets' own pixel canvas needs nothing else
 * of Android, so their pictures can be made, looked at and tested on a computer too.
 */
internal interface WidgetOutlines {
    /** How far [text] reaches, with the space around its letters. */
    fun advance(text: String, face: WidgetFace, px: Float): Float

    /** [text] at [px] to the em, starting at [x]. Not trimmed: column 0 is the start of the line. */
    fun fill(text: String, face: WidgetFace, px: Float, x: Float): TextMask
}

/** Turns outlines into masks: smooth ones, or whole dots. */
internal class WidgetGlyphs(private val outlines: WidgetOutlines) {
    private val dotted = HashMap<String, TextMask>()

    /** [text] at [px] to the em. Without [isSmooth] every pixel is either full or empty. */
    fun mask(text: String, face: WidgetFace, px: Float, isSmooth: Boolean): TextMask = when {
        text.isEmpty() -> TextMask.Empty
        isSmooth -> outlines.fill(text, face, px, 1f).let { TextMask.trimmed(it.width, it.height, it.baseline, it::at) }
        face == WidgetFace.PIXEL && px == DOTS -> dots(text)
        else -> outlines.fill(text, face, px, 1f).let { m -> TextMask.trimmed(m.width, m.height, m.baseline) { x, y -> hard(m.at(x, y)) } }
    }

    /**
     * The pixel font at one pixel to a dot. A few of its letters, such as "4" and "t", stand half a
     * dot beside the grid and would come out twice as thick, so each letter is moved to where it is sharpest.
     */
    private fun dots(text: String): TextMask {
        // The thin space between thousands is not in the font, and as wide as a letter elsewhere
        val narrow = text.split(THIN_SPACE)
        if (narrow.size > 1) return joined(narrow.map(::dots))
        if (text.isEmpty()) return TextMask.Empty
        val letters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
        val placed = ArrayList<Pair<Int, TextMask>>()
        var from = letters.first()
        var to = letters.next()
        while (to != BreakIterator.DONE) {
            val letter = text.substring(from, to)
            val left = outlines.advance(text.substring(0, from), WidgetFace.PIXEL, DOTS).roundToInt()
            placed += left to dotted.getOrPut(letter) { sharpest(letter) }
            from = to
            to = letters.next()
        }
        val first = placed.first().second
        val width = placed.maxOf { (left, mask) -> left + mask.width }
        val all = ByteArray(width * first.height)
        placed.forEach { (left, mask) ->
            for (y in 0 until mask.height) for (x in 0 until mask.width) if (mask.at(x, y) > 0) all[y * width + left + x] = -1
        }
        return TextMask.trimmed(width, first.height, first.baseline) { x, y -> all[y * width + x].toInt() and 0xFF }
    }

    private fun joined(parts: List<TextMask>): TextMask {
        val height = parts.maxOf { it.height }
        val baseline = parts.maxOf { it.baseline }
        val starts = parts.runningFold(0) { at, part -> at + part.width + THIN_DOTS }
        return TextMask(starts.last() - THIN_DOTS, height, baseline, ByteArray((starts.last() - THIN_DOTS) * height).also { all ->
            parts.forEachIndexed { i, part ->
                for (y in 0 until part.height) for (x in 0 until part.width) all[y * (starts.last() - THIN_DOTS) + starts[i] + x] = part.at(x, y).toByte()
            }
        })
    }

    private fun sharpest(letter: String): TextMask {
        val best = SHIFTS.map { outlines.fill(letter, WidgetFace.PIXEL, DOTS, 1f + it) }.minBy { mask ->
            mask.coverage.sumOf { byte -> (byte.toInt() and 0xFF).let { minOf(it, 255 - it) } }
        }
        return TextMask(best.width, best.height, best.baseline, ByteArray(best.coverage.size) { hard(best.coverage[it].toInt() and 0xFF).toByte() })
    }

    private fun hard(coverage: Int): Int = if (coverage > 127) 255 else 0

    private companion object {
        const val DOTS = 16f
        const val THIN_SPACE = '\u2009'
        const val THIN_DOTS = 4

        /** In this order, so that a letter on the grid stays there. */
        val SHIFTS = listOf(0f, 0.5f, -0.5f)
    }
}

/** The dots of DotGothic16 sit 28 units (of 1000) off its grid both ways, which this takes back. */
internal const val PIXEL_FONT_OFFSET = 0.028f
