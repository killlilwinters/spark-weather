package com.sparkweather.core.shaders

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** Time between two pictures of the sky. */
internal const val SKY_TICK_MS = 38L

/**
 * Lifecycle of one banded sky picture: which tick is being painted, how many bands are done, and
 * which tick is ready to draw. Plain state so unit tests can drive every hand-off between banded
 * and single-frame ticks without a GPU.
 */
internal class SkyBandState {
    var bands = emptyList<IntRange>()
        private set
    var width = 0
        private set
    var painted = 0
        private set
    var isPainting = false
        private set
    var isReady = false
        private set
    var shown = 0
        private set
    private var paintingTick = NO_TICK
    private var readyTick = NO_TICK

    fun begin(gridW: Int, gridH: Int, count: Int, tick: Long = 0L) {
        bands = SkyBands.split(gridH, count)
        width = gridW
        painted = 0
        isPainting = true
        isReady = false
        paintingTick = tick
        readyTick = NO_TICK
    }

    /** Records one completed band. False if the picture was given up meanwhile. */
    fun markPainted(): Boolean {
        if (!isPainting) return false
        painted++
        if (painted == bands.size) {
            isPainting = false
            isReady = true
            readyTick = paintingTick
            shown = 1 - shown
        }
        return true
    }

    /** True only for the tick whose bands just finished, never for a later single-frame tick. */
    fun isReadyFor(tick: Long): Boolean = isReady && readyTick == tick

    fun giveUp(): Boolean {
        if (!isPainting && !isReady) return false
        isPainting = false
        isReady = false
        readyTick = NO_TICK
        return true
    }

    private companion object {
        const val NO_TICK = Long.MIN_VALUE
    }
}

/**
 * The next picture of the sky, painted in bands over the frames until it is due.
 *
 * All of the sky at once takes the GPU longer than a frame, which nobody sees while only the clouds
 * drift. While pages move, though, each tick would make them miss a frame. The bands together are
 * the same picture at the same rate; it is shown once the last of them is there.
 */
internal class SkyBands(private val context: GraphicsContext) : RememberObserver {
    // One picture is shown while the other is painted
    private val pictures = List(2) { ArrayList<GraphicsLayer>(MAX_BANDS) }
    private val state = SkyBandState()

    /** How many layers of each picture have their texture; one drawn again without it costs its whole band. */
    private val alive = IntArray(2)

    /** Moves whenever [Workshop] has to be drawn anew. */
    private var revision by mutableIntStateOf(0)

    /** True from the last band on, until the sky is painted some other way. */
    val isReady: Boolean get() = state.isReady

    /** True only for [tick], whose bands just finished. */
    fun isReadyFor(tick: Long): Boolean = state.isReadyFor(tick)

    fun begin(gridW: Int, gridH: Int, count: Int, tick: Long = 0L) {
        state.begin(gridW, gridH, count, tick)
    }

    /** Paints one more band with [paint]. False if the picture was given up meanwhile. */
    fun paintNext(paint: DrawScope.(topLeft: Offset, size: Size) -> Unit): Boolean {
        if (!state.isPainting) return false
        val target = 1 - state.shown
        val picture = pictures[target]
        val bandIndex = state.painted
        val rows = state.bands[bandIndex]
        if (picture.size <= bandIndex) {
            picture += context.createGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
        }
        val height = rows.last - rows.first + 1
        picture[bandIndex].record(UNIT_DENSITY, LayoutDirection.Ltr, IntSize(state.width, height)) {
            val top = rows.first.toFloat()
            translate(top = -top) { paint(Offset(0f, top), Size(state.width.toFloat(), height.toFloat())) }
        }
        state.markPainted()
        alive[target] = if (state.isReady) state.painted else maxOf(alive[target], state.painted)
        revision++
        return true
    }

    /** Draws the finished picture. */
    fun draw(scope: DrawScope) = with(scope) {
        val shownPicture = pictures[state.shown]
        state.bands.forEachIndexed { i, rows ->
            translate(top = rows.first.toFloat()) { drawLayer(shownPicture[i]) }
        }
    }

    /** The sky was painted in one go: the bands are out of date. */
    fun giveUp() {
        if (!state.giveUp()) return
        alive.fill(0)
        revision++
    }

    /**
     * The renderer paints a layer only if something on screen draws it, and forgets its texture as
     * soon as nothing does. This draws all of them into one hidden pixel, under the finished sky.
     */
    @Composable
    fun Workshop() {
        Spacer(
            Modifier.size(1.dp).graphicsLayer { }.drawBehind {
                if (revision < 0) return@drawBehind
                clipRect(right = 1f, bottom = 1f) {
                    pictures.forEachIndexed { i, picture -> for (band in 0 until alive[i]) drawLayer(picture[band]) }
                }
            }
        )
    }

    override fun onRemembered() = Unit
    override fun onAbandoned() = onForgotten()
    override fun onForgotten() {
        state.giveUp()
        alive.fill(0)
        pictures.forEach { picture ->
            picture.forEach(context::releaseGraphicsLayer)
            picture.clear()
        }
    }

    companion object {
        const val MAX_BANDS = 6
        private val UNIT_DENSITY = Density(1f)

        /** As many as there are frames in a tick, so that no frame is without its share. */
        fun countFor(refreshRate: Float): Int = ceil(SKY_TICK_MS * refreshRate / 1000f).toInt().coerceIn(1, MAX_BANDS)

        /** [rows] in [count] bands of nearly the same height. */
        fun split(rows: Int, count: Int): List<IntRange> {
            val n = count.coerceIn(1, rows.coerceAtLeast(1))
            return List(n) { rows * it / n until rows * (it + 1) / n }
        }
    }
}
