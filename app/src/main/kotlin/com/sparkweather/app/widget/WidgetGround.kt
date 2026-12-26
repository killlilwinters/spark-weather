package com.sparkweather.app.widget

import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.FALL_UNIT_PX
import com.sparkweather.core.shaders.StillSky
import com.sparkweather.core.shaders.StillSkyView
import com.sparkweather.core.shaders.bayer8
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What a widget is made of. */
internal enum class WidgetMaterial {
    /** A window onto the city's own sky. */
    SKY,

    /** Smoked glass over the wallpaper, with the city's weather faintly in it and everything on it white. */
    GLASS,

    /** The same glass in the colors Android takes from the wallpaper. */
    TINTED
}

/** Where the sun or moon stands in a widget, clear of its text. Shares of the width and of the sky's height. */
internal class DiscPlace(val x: Float, val y: Float, val scale: Float = 1f, val isSeen: Boolean = true) {
    companion object {
        /** Behind the upper edge: only its light reaches the widget. */
        val OUTSIDE = DiscPlace(0.72f, -0.06f, isSeen = false)
    }
}

/**
 * The body of a widget. A widget is a picture shown by another app: it cannot see the wallpaper, so
 * its glass does not bend anything. What it can honestly do is let the wallpaper through, dim it as
 * smoked glass does, and carry its own light: a rim, a soft sheen and what falls or shines in the sky.
 */
internal class WidgetGround(
    private val material: WidgetMaterial,
    /** 0 for the clearest glass that text can still be read on, 1 for nearly closed. */
    private val opacity: Float,
    /** Android says that the wallpaper is so bright that dark text would suit it. */
    private val isWallpaperBright: Boolean,
    private val cornerDp: Float
) {
    /**
     * Paints the ground behind everything drawn so far, so call it last. No [scene] is no sky: a plain dark
     * pane. With a [sea] that is [isMoving], the ground and what stands on it stay two pictures, and the
     * film returned goes in between.
     */
    fun WidgetCanvas.paint(
        scene: WeatherSceneState?,
        disc: DiscPlace,
        seed: Int,
        ceiling: Float = CEILING,
        sea: SeaWindow? = null,
        isMoving: Boolean = false,
        land: WidgetLand? = null
    ): WidgetFilm? {
        val columns = (width + cell - 1) / cell
        val rows = (height + cell - 1) / cell
        val skyRows = max(rows, (SKY_DP * density / cell).roundToInt())
        val calm = IntArray(columns * rows) { PLAIN }
        val sky = scene?.let {
            StillSky.paint(
                it,
                StillSkyView(
                    columns = columns,
                    rows = rows,
                    skyRows = skyRows,
                    // As much smaller as a widget is than the screen
                    unit = cell / FALL_UNIT_PX * FALL_SCALE * SCREEN_DENSITY / density,
                    discX = disc.x,
                    discY = disc.y * SKY_DP * density / cell / skyRows,
                    discScale = disc.scale * SKY_DP * density / cell / skyRows,
                    hasDisc = disc.isSeen,
                    seed = seed,
                    ceiling = ceiling
                ),
                calm
            )
        } ?: calm
        // Rain and snow would hang still in the air over moving water
        val open = if (sea != null && scene != null && scene.precipIntensity > 0f) calm.copyOf() else sky.copyOf()
        val plain = calm.copyOf()
        val water = sea?.still(plain)
        val solid = water ?: land?.paint(plain, columns, rows)
        if (solid != null) for (i in sky.indices) {
            sky[i] = if (solid[i] != 0) solid[i] else open[i]
            if (solid[i] != 0) calm[i] = solid[i]
        }
        val isCalm = aroundText(sky, calm, columns, rows)
        val shade = if (material == WidgetMaterial.SKY || opacity <= 0f) NO_SHADE else behindText(columns, rows)
        val isInside = corners()
        sea?.fall?.draw(sky, 0f, isCalm)
        val film = if (sea != null && isMoving) film(sea, open, plain, isCalm, shade, isInside) else null
        soften(calm, columns, rows, isCalm)
        for (row in 0 until rows) for (column in 0 until columns) {
            val i = row * columns + column
            val color = if (isCalm[i]) calm[i] else sky[i]
            // Glass over glass would be darker, so under a film there is only its first picture, if that is opaque
            val isBare = film != null && row >= film.top / cell && material != WidgetMaterial.SKY
            val argb = when {
                material == WidgetMaterial.SKY -> color
                isBare && material == WidgetMaterial.GLASS -> 0
                else -> glass(color, column, row, rows, shade.getOrElse(i) { 0f })
            }
            // The launcher gives all of the ground one dark color, so what shines belongs to the front
            val light = if (material == WidgetMaterial.TINTED && !isBare) shineOf(color, solid != null && solid[i] != 0) else 0
            for (y in row * cell until min(height, (row + 1) * cell)) for (x in column * cell until min(width, (column + 1) * cell)) {
                val at = y * width + x
                if (film == null) ground[at] = WidgetCanvas.over(argb, shadow[at]) else ground[at] = argb
                if (film != null) front[at] = WidgetCanvas.over(shadow[at], front[at])
                if (light != 0) front[at] = WidgetCanvas.over(light or WHITE_RGB, front[at])
            }
        }
        finish(isInside, onTop = film != null || material == WidgetMaterial.TINTED)
        return film
    }

    /** The moving part of the picture: all below the reach of the highest wave. */
    private fun WidgetCanvas.film(sea: SeaWindow, open: IntArray, plain: IntArray, isCalm: BooleanArray, shade: FloatArray, isInside: (Int, Int) -> Boolean): WidgetFilm {
        val columns = sea.columns
        val rows = sea.rows
        val first = sea.top
        return WidgetFilm(0, first * cell, width, height - first * cell, cell, columns, { x, y -> isInside(x, y + first * cell) }) {
            val water = sea.open(plain)
            val picture = IntArray(columns * rows)
            var frame = 0
            val next: (Int) -> IntArray = { painters ->
                val now = water.next(painters)
                for (i in picture.indices) picture[i] = if (now[i] != 0) now[i] else if (isCalm[i]) plain[i] else open[i]
                soften(picture, columns, rows, isCalm)
                sea.fall.draw(picture, frame++ % SeaWindow.FRAMES / SeaWindow.FRAMES.toFloat(), isCalm)
                IntArray(columns * (rows - first)) { k ->
                    val i = k + first * columns
                    when (material) {
                        WidgetMaterial.SKY -> picture[i]
                        WidgetMaterial.GLASS -> glass(picture[i], i % columns, i / columns, rows, shade.getOrElse(i) { 0f })
                        WidgetMaterial.TINTED -> shineOf(picture[i], now[i] != 0) or WHITE_RGB
                    }
                }
            }
            next
        }
    }

    /** No body at all: what is drawn stands on the wallpaper itself. Only its shadow is behind it. */
    fun WidgetCanvas.leaveOut() {
        shadow.copyInto(ground)
    }

    /**
     * The cells where the sky keeps still: those that hold text or an icon, those right beside them, and
     * the whole of any star, flake or drop that reaches in there. Half a flake would look like dirt.
     */
    private fun WidgetCanvas.aroundText(sky: IntArray, calm: IntArray, columns: Int, rows: Int): BooleanArray {
        val has = BooleanArray(columns * rows)
        for (y in 0 until height) for (x in 0 until width) if (front[y * width + x] ushr 24 > FAINT || shadow[y * width + x] ushr 24 > SOLID) has[y / cell * columns + x / cell] = true
        val still = BooleanArray(columns * rows)
        val open = ArrayDeque<Int>()
        fun visit(column: Int, row: Int, reach: Int, onlyBusy: Boolean) {
            for (r in max(0, row - reach)..min(rows - 1, row + reach)) for (c in max(0, column - reach)..min(columns - 1, column + reach)) {
                val i = r * columns + c
                if (still[i] || onlyBusy && sky[i] == calm[i]) continue
                still[i] = true
                if (sky[i] != calm[i]) open += i
            }
        }
        // At least a dp of room around letters, however fine the cells are
        val reach = max(1, px(1.2f) / cell)
        for (i in has.indices) if (has[i]) visit(i % columns, i / columns, reach, onlyBusy = false)
        while (open.isNotEmpty()) open.removeFirst().let { visit(it % columns, it / columns, 1, onlyBusy = true) }
        return still
    }

    /**
     * How much darker the glass is behind text, from 0 to 1: a soft patch with dithered edges that follows
     * the words. A widget cannot blur its wallpaper, and small letters are lost on a busy one. Whoever moves
     * the slider below its usual place wants the glass clearer, so there the shade goes too.
     */
    private fun WidgetCanvas.behindText(columns: Int, rows: Int): FloatArray {
        var level = FloatArray(columns * rows)
        for (y in 0 until height) for (x in 0 until width) if (front[y * width + x] ushr 24 > FAINT) level[y / cell * columns + x / cell] = 1f
        val reach = max(1, (px(SHADE_DP) / cell.toFloat()).roundToInt())
        // Full a little way around the letters, and soft beyond
        level = averaged(level, columns, rows, reach)
        for (i in level.indices) level[i] = if (level[i] > 0f) 1f else 0f
        repeat(2) { level = averaged(level, columns, rows, reach) }
        for (i in level.indices) level[i] = min(1f, level[i] * SHADE_GAIN) * min(1f, opacity / WidgetSettings.DEFAULT_OPACITY)
        return level
    }

    /** The mean of the square around each cell, [reach] cells to every side. */
    private fun averaged(level: FloatArray, columns: Int, rows: Int, reach: Int): FloatArray {
        // In whole numbers, or adding and taking away again would leave a trace of what was there
        val sums = IntArray((columns + 1) * (rows + 1))
        for (y in 0 until rows) for (x in 0 until columns) {
            sums[(y + 1) * (columns + 1) + x + 1] = (level[y * columns + x] * 255f).roundToInt() +
                sums[y * (columns + 1) + x + 1] + sums[(y + 1) * (columns + 1) + x] - sums[y * (columns + 1) + x]
        }
        return FloatArray(columns * rows) { i ->
            val left = max(0, i % columns - reach)
            val right = min(columns, i % columns + reach + 1)
            val top = max(0, i / columns - reach)
            val bottom = min(rows, i / columns + reach + 1)
            val sum = sums[bottom * (columns + 1) + right] - sums[top * (columns + 1) + right] - sums[bottom * (columns + 1) + left] + sums[top * (columns + 1) + left]
            sum / 255f / ((right - left) * (bottom - top))
        }
    }

    /**
     * Holds back the dither right behind text. Its dots are as large as the strokes of small letters, which
     * would be lost among them. The tone stays the same, so that no patch shows around the words.
     */
    private fun soften(calm: IntArray, columns: Int, rows: Int, isCalm: BooleanArray) {
        val sharp = calm.copyOf()
        for (row in 0 until rows) for (column in 0 until columns) {
            val i = row * columns + column
            if (!isCalm[i]) continue
            var r = 0
            var g = 0
            var b = 0
            var n = 0
            for (y in max(0, row - 2)..min(rows - 1, row + 2)) for (x in max(0, column - 2)..min(columns - 1, column + 2)) {
                val c = sharp[y * columns + x]
                r += c ushr 16 and 0xFF
                g += c ushr 8 and 0xFF
                b += c and 0xFF
                n++
            }
            val mean = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or b / n
            calm[i] = WidgetCanvas.mix(sharp[i], mean, CALMING)
        }
    }

    /** The sky turned into tinted glass: its colors darkened, and alpha from how much light it holds. */
    private fun glass(sky: Int, column: Int, row: Int, rows: Int, shade: Float): Int {
        val clearest = (if (isWallpaperBright) CLEAREST_ON_BRIGHT else CLEAREST) + if (material == WidgetMaterial.TINTED) DENSER_TINT else 0f
        // Light from above, as if the pane were lit along its upper edge
        val sheen = 0.10f * (1f - row / rows.toFloat())
        val open = clearest + (FROSTED - clearest) * opacity
        val body = open + (SHADED - open).coerceAtLeast(0f) * shade
        val inIt = lightIn(sky)
        // Alpha in few steps, dithered like everything else, so that the pane has a grain
        val alpha = step((body - sheen + if (material == WidgetMaterial.TINTED) 0f else inIt).coerceIn(0f, 1f), column, row)
        val color = if (material == WidgetMaterial.TINTED) {
            TINT_BED
        } else {
            val lit = WidgetCanvas.mix(WidgetCanvas.mix(GLASS_BED, sky, 0.35f), sky, (inIt * 2f + opacity * 0.35f).coerceAtMost(1f))
            WidgetCanvas.mix(lit, GLASS_BED, shade * SHADED_COLOR)
        }
        return ((alpha * 255f).roundToInt() shl 24) or (color and 0xFFFFFF)
    }

    /** Alpha of the light a cell adds to a tinted widget. Water is dark, and still has to show its waves. */
    private fun shineOf(color: Int, isWater: Boolean): Int {
        val light = if (isWater) (luminance(color) * 0.95f).coerceAtMost(0.8f) else lightIn(color) * TINTED_LIGHT
        return (light * SHINE_STEPS).roundToInt() * 255 / SHINE_STEPS shl 24
    }

    /** How much of a cell shines, such as the sun, a star or foam, instead of only being bright. */
    private fun lightIn(sky: Int): Float = ((luminance(sky) - 0.30f).coerceAtLeast(0f) * 0.9f).coerceAtMost(0.5f)

    private fun step(alpha: Float, column: Int, row: Int): Float {
        val level = alpha * ALPHA_STEPS
        val whole = level.toInt()
        return (whole + if (level - whole > bayer8(column, row)) 1 else 0) / ALPHA_STEPS
    }

    /** Whether a pixel lies within the stepped corners. */
    private fun WidgetCanvas.corners(): (Int, Int) -> Boolean {
        val corner = min(px(cornerDp), min(width, height) / 2)
        val radius = max(1, (corner / cell.toFloat()).roundToInt())
        return { x, y ->
            val fromLeft = min(x, width - 1 - x)
            val fromTop = min(y, height - 1 - y)
            val dx = radius - fromLeft / cell - 0.5f
            val dy = radius - fromTop / cell - 0.5f
            fromLeft >= 0 && fromTop >= 0 && (dx <= 0f || dy <= 0f || dx * dx + dy * dy <= radius * radius + 0.25f)
        }
    }

    /** Cuts the stepped corners out of both layers and lays the light along the edge. */
    private fun WidgetCanvas.finish(isInside: (Int, Int) -> Boolean, onTop: Boolean) {
        val corner = min(px(cornerDp), min(width, height) / 2)
        val rim = fine
        val strength = when (material) {
            WidgetMaterial.SKY -> 0.55f
            else -> 1f
        }
        for (y in 0 until height) {
            val fromTop = min(y, height - 1 - y)
            // A glint along the top and a weaker one along the bottom, with little at the sides
            val share = y / height.toFloat()
            val glint = when {
                share < 0.5f -> 0.10f + 0.36f * (1f - share * 2f).let { it * it }
                else -> 0.10f + 0.20f * (share * 2f - 1f).let { it * it }
            }
            for (x in 0 until width) {
                val i = y * width + x
                val fromLeft = min(x, width - 1 - x)
                if (!isInside(x, y)) {
                    ground[i] = 0
                    front[i] = 0
                    continue
                }
                if (fromLeft >= rim + corner && fromTop >= rim) continue
                val onRim = !isInside(fromLeft - rim, fromTop) || !isInside(fromLeft, fromTop - rim)
                if (onRim) {
                    val alpha = (255f * glint * strength).roundToInt() shl 24
                    val layer = if (onTop) front else ground
                    layer[i] = WidgetCanvas.over(layer[i], alpha or 0xFFFFFF)
                }
            }
        }
    }

    companion object {
        /** The sky behind a widget is this high, and the widget shows its top. As in the city list. */
        const val SKY_DP = 266f
        private const val FALL_SCALE = 1.6f

        /** Pixels to a dp of the phone that [FALL_UNIT_PX] was tuned on. */
        private const val SCREEN_DENSITY = 2.75f

        /** The brightest the sky gets behind text, so that white stays readable on it. */
        const val CEILING = 0.52f

        /** White text of a widget's smallest size needs this much of a dark pane behind it. */
        private const val CLEAREST = 0.38f
        private const val CLEAREST_ON_BRIGHT = 0.64f

        /** Tinted text is not as bright as white. */
        private const val DENSER_TINT = 0.12f
        private const val TINTED_LIGHT = 1.2f
        private const val FROSTED = 0.90f

        /** What is behind text is at least this dark, whatever the glass is like. */
        private const val SHADED = 0.78f
        private const val SHADED_COLOR = 0.5f
        private const val SHADE_DP = 5f
        private const val SHADE_GAIN = 1.35f
        private val NO_SHADE = FloatArray(0)
        private const val ALPHA_STEPS = 14f

        /** Alpha of rules and guides, behind which it may rain. */
        private const val FAINT = 0x60

        /** Darker shadows than those of letters belong to something round, like the dark side of the Moon. */
        private const val SOLID = 0xC0
        private const val CALMING = 0.7f

        private const val PLAIN = 0xFF1D2C3A.toInt()
        private const val GLASS_BED = 0xFF0B1420.toInt()
        private const val WHITE_RGB = 0xFFFFFF
        private const val SHINE_STEPS = 12

        /** Taken over by the launcher's tint, which only looks at the alpha. */
        private const val TINT_BED = 0xFF10181F.toInt()

        fun luminance(argb: Int): Float =
            (0.30f * (argb ushr 16 and 0xFF) + 0.59f * (argb ushr 8 and 0xFF) + 0.11f * (argb and 0xFF)) / 255f
    }
}
