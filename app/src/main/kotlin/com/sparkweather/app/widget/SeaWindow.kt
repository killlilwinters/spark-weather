package com.sparkweather.app.widget

import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SeaLight
import com.sparkweather.core.shaders.SeaSurface
import com.sparkweather.core.shaders.SeaView
import com.sparkweather.core.shaders.StillSea
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.math.roundToInt

/** How the sea is seen through a widget: where its horizon is and how near it seems. All in cells. */
internal class SeaWindow(
    private val canvas: WidgetCanvas,
    layout: TileLayout,
    private val heightM: Float,
    private val scene: WeatherSceneState,
    light: SeaLight,
    private val seed: Int
) {
    val columns = (canvas.width + canvas.cell - 1) / canvas.cell
    val rows = (canvas.height + canvas.cell - 1) / canvas.cell

    /** The window always looks towards the sun or moon, which stands beside the text; how high, is real. */
    private val view = SeaView(
        columns = columns,
        rows = rows,
        horizon = (rows * horizonOf(layout)).roundToInt().toFloat(),
        focal = FOCAL_DP * nearnessOf(layout) * canvas.density / canvas.cell,
        lightX = columns * if (layout == TileLayout.BEAD) 0.5f else LIGHT_X,
        light = light
    )

    /** Rain or snow in front of everything. It falls through the whole window. */
    val fall = SeaFall(columns, rows, canvas.cell / canvas.density, scene, seed)

    /** Where the sky shows it, if it is low enough for that. A bead has only its light, as the figure is there. */
    val disc = DiscPlace(
        x = view.lightX / columns,
        y = view.lightY * canvas.cell / canvas.density / WidgetGround.SKY_DP,
        isSeen = layout != TileLayout.BEAD && light.strength > 0f && !light.isMoon && view.lightY > -DISC_DP * canvas.density / canvas.cell
    )

    /** The first row that a wave may reach. High ones stand before the sky. */
    val top: Int = if (!fall.isDry) 0 else (view.horizon - rows * (0.02f + 0.035f * heightM).coerceAtMost(0.2f)).toInt().coerceAtLeast(0)

    /** The water at its first moment, over [sky]; 0 where the sky is seen. */
    fun still(sky: IntArray): IntArray = open(sky).next(1).copyOf()

    /** The water in motion: the same first moment, then on through a loop. */
    fun open(sky: IntArray): Water = Water(sky)

    inner class Water(private val sky: IntArray) {
        // Waves that differ by less than this look the same, and the picture need not be made again
        private val surface = SeaSurface((heightM * 10f).roundToInt().coerceAtLeast(1) / 10f, seed, LOOP_S)
        private val painting = ArrayList<StillSea>()
        private val nextColumn = AtomicInteger()
        private val out = IntArray(columns * rows)
        private var frame = 0

        init {
            // Foam that is already there when the loop begins
            for (i in FRAMES - WARM_UP until FRAMES) {
                surface.moveTo(i / FRAMES.toFloat())
                surface.foamAfter(LOOP_S / FRAMES)
            }
        }

        /** Painted by this many [painters] at once. Overwritten by the next one. */
        fun next(painters: Int): IntArray {
            surface.moveTo(frame++ % FRAMES / FRAMES.toFloat(), atOnce = painters > 1)
            surface.foamAfter(LOOP_S / FRAMES)
            while (painting.size < painters) painting += StillSea(surface, view, scene, sky)
            if (painters == 1) return painting[0].paint(out).also(::cutAbove)
            // A few columns at a time: a phone has fast and slow cores, and nobody is to wait for the slow ones
            nextColumn.set(0)
            painting.take(painters).parallelStream().forEach { painter ->
                while (true) {
                    val from = nextColumn.getAndAdd(COLUMNS_AT_ONCE)
                    if (from >= columns) break
                    painter.paint(out, from until min(columns, from + COLUMNS_AT_ONCE))
                }
            }
            cutAbove(out)
            return out
        }

        private fun cutAbove(water: IntArray) = water.fill(0, 0, top * columns)
    }

    companion object {
        /** Long enough for the largest waves to pass once, and to forget where it began. */
        const val LOOP_S = 8f

        /** Ten pictures a second. */
        const val FRAMES = 80
        const val FRAME_MS = 100
        private const val WARM_UP = 30
        private const val COLUMNS_AT_ONCE = 8

        /** Like a photo taken with a normal lens. */
        private const val FOCAL_DP = 324f
        private const val LIGHT_X = 0.72f

        /** Half of the sun. */
        private const val DISC_DP = 15f

        /** The share of the height that is sky. */
        fun horizonOf(layout: TileLayout): Float = when (layout) {
            TileLayout.BEAD -> 0.56f
            TileLayout.PILL -> 0.46f
            else -> 0.50f
        }

        /** Small windows show a wider piece, so that it is still a sea. */
        private fun nearnessOf(layout: TileLayout): Float = when (layout) {
            TileLayout.BEAD -> 0.45f
            TileLayout.PILL -> 0.7f
            TileLayout.CARD -> 0.85f
            TileLayout.WIDE -> 1f
        }
    }
}
