package com.sparkweather.core.shaders

import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The cells of a rounded piece of glass, the same ones its shader has: a cell is glass if its middle
 * lies within the shape. All in px, from the top left.
 */
internal class GlassCells(val width: Float, val height: Float, val cell: Float, radius: Float, val density: Float) {
    val columns = ceil(width / cell).toInt().coerceAtLeast(1)
    val rows = ceil(height / cell).toInt().coerceAtLeast(1)
    private val halfX = width / 2f
    private val halfY = height / 2f
    private val r = radius.coerceIn(0f, min(halfX, halfY))
    private val straightX = 2f * (halfX - r)
    private val straightY = 2f * (halfY - r)
    private val arc = (PI / 2).toFloat() * r

    /** Length of the edge. */
    val edge: Float = 2f * (straightX + straightY) + 4f * arc

    // Written by [measure] and [edgeAt], so that neither allocates
    var depth = 0f
        private set
    var outX = 0f
        private set
    var outY = 0f
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    fun middle(index: Int): Float = (index + 0.5f) * cell

    /** Finds how deep in the glass the point is, negative outside, and which way is out. */
    fun measure(px: Float, py: Float) {
        val dx = px - halfX
        val dy = py - halfY
        val sx = if (dx >= 0f) 1f else -1f
        val sy = if (dy >= 0f) 1f else -1f
        val qx = abs(dx) - (halfX - r)
        val qy = abs(dy) - (halfY - r)
        if (qx > 0f || qy > 0f) {
            val mx = max(qx, 0f)
            val my = max(qy, 0f)
            val length = hypot(mx, my)
            depth = r - length
            outX = if (length > 1e-5f) sx * mx / length else 0f
            outY = if (length > 1e-5f) sy * my / length else sy
        } else {
            depth = r - max(qx, qy)
            outX = if (qx > qy) sx else 0f
            outY = if (qx > qy) 0f else sy
        }
    }

    /** Finds the point [along] the edge, clockwise from the start of the top side, and which way is out. */
    fun edgeAt(along: Float) {
        var s = along.mod(edge)
        fun side(fromX: Float, fromY: Float, dirX: Float, dirY: Float, nx: Float, ny: Float) {
            x = fromX + dirX * s
            y = fromY + dirY * s
            outX = nx
            outY = ny
        }
        fun corner(cx: Float, cy: Float, from: Double) {
            val a = from + (if (r > 0f) s / r else 0f)
            outX = cos(a).toFloat()
            outY = sin(a).toFloat()
            x = cx + r * outX
            y = cy + r * outY
        }
        if (s < straightX) return side(r, 0f, 1f, 0f, 0f, -1f)
        s -= straightX
        if (s < arc) return corner(width - r, r, -PI / 2)
        s -= arc
        if (s < straightY) return side(width, r, 0f, 1f, 1f, 0f)
        s -= straightY
        if (s < arc) return corner(width - r, height - r, 0.0)
        s -= arc
        if (s < straightX) return side(width - r, height, -1f, 0f, 0f, 1f)
        s -= straightX
        if (s < arc) return corner(r, height - r, PI / 2)
        s -= arc
        if (s < straightY) return side(0f, height - r, 0f, -1f, -1f, 0f)
        s -= straightY
        corner(r, r, PI)
    }
}

/**
 * Frost that has grown in from the edge of a piece of glass. For every cell it knows how much frost it
 * takes to reach it, so any strength is one pass over the cells: more frost only ever adds to less.
 */
internal class FrostField(val cells: GlassCells, seed: Int) {
    private val arrival = FloatArray(cells.columns * cells.rows) { NEVER }
    private val tone = ByteArray(arrival.size)
    private val random = Random(seed)
    private val drift = FloatArray(17) { random.nextFloat() }
    private val dp = cells.density

    init {
        growRime()
        growCrystals()
    }

    /** How thick the frost is where the edge faces ([outX], [outY]), up to 1, uneven [along] the edge. */
    private fun weight(outX: Float, outY: Float, along: Float): Float {
        val facing = 0.5f + 0.5f * (outX * FrozenGlassStyle.HeavyX + outY * FrozenGlassStyle.HeavyY)
        val even = facing * facing * (3f - 2f * facing)
        val at = along * drift.size
        val i = floor(at).toInt()
        val part = at - i
        val noise = drift[i.mod(drift.size)] * (1f - part) + drift[(i + 1).mod(drift.size)] * part
        val thin = FrozenGlassStyle.ThinSide
        return ((thin + (1f - thin) * even) * (0.72f + 0.56f * noise)).coerceIn(0f, 1f)
    }

    private fun growRime() {
        val rime = max(FrozenGlassStyle.Rime.value * dp, 0.95f * cells.cell)
        val haze = max(FrozenGlassStyle.Haze.value * dp, 2.6f * cells.cell)
        for (row in 0 until cells.rows) for (column in 0 until cells.columns) {
            val px = cells.middle(column)
            val py = cells.middle(row)
            cells.measure(px, py)
            val depth = cells.depth
            if (depth < 0f || depth > haze) continue
            // Around the middle once: near enough to a way along the edge for a slow change
            val around = 0.5f + kotlin.math.atan2(py - cells.height / 2f, px - cells.width / 2f) / (2 * PI).toFloat()
            val weight = weight(cells.outX, cells.outY, around)
            val grain = bayer8(column, row)
            if (depth <= rime) {
                freeze(column, row, (1f - 1.05f * weight + 0.4f * grain).coerceAtLeast(0.02f), RIME)
            } else {
                val density = 0.6f * weight * (1f - depth / (haze * (0.35f + 0.65f * weight)))
                if (density > grain) freeze(column, row, 0.25f + 0.75f * depth / haze, HAZE)
            }
        }
    }

    private fun growCrystals() {
        val gap = max(FrozenGlassStyle.NeedleGap.value * dp, 2.7f * cells.cell)
        var along = random.nextFloat() * gap
        var isLong = random.nextBoolean()
        while (along < cells.edge) {
            cells.edgeAt(along)
            val weight = weight(cells.outX, cells.outY, along / cells.edge)
            val reach = max(FrozenGlassStyle.Needle.value * dp, 2.6f * cells.cell)
            // Long and short in turn, or they grow together into a band
            val length = reach * weight * if (isLong) 0.8f + 0.2f * random.nextFloat() else 0.2f + 0.3f * random.nextFloat()
            isLong = !isLong
            val lean = (random.nextFloat() - 0.5f) * 1.1f
            // Light falls from the top left through the glass on to the far edge
            val lit = max(0f, 0.7071f * (cells.outX + cells.outY))
            needle(cells.x, cells.y, atan(-cells.outX, -cells.outY) + lean, length, start = 0.1f + 0.4f * (1f - weight), lit, hasBarbs = true)
            along += gap * (0.6f + 0.8f * random.nextFloat())
        }
    }

    private fun atan(x: Float, y: Float) = kotlin.math.atan2(y, x)

    /** A straight crystal with, like a fern, shorter ones to both sides. */
    private fun needle(x: Float, y: Float, angle: Float, length: Float, start: Float, lit: Float, hasBarbs: Boolean) {
        val dirX = cos(angle)
        val dirY = sin(angle)
        // One cell at a time along its steeper way, or slanted crystals come out two cells thick
        val stride = cells.cell / max(abs(dirX), abs(dirY))
        val barbGap = max(FrozenGlassStyle.BarbGap.value * dp, 2f * cells.cell)
        var nextBarb = barbGap * (0.6f + 0.5f * random.nextFloat())
        var side = if (random.nextBoolean()) 1f else -1f
        var way = 0f
        // The longest crystal is out at full strength, and only then
        val slowness = 0.85f / max(FrozenGlassStyle.Needle.value * dp, 2.6f * cells.cell)
        val facets = FrozenGlassStyle.Facets + FrozenGlassStyle.LitFacets * lit
        var lastCell = -1
        while (way <= length) {
            val px = x + dirX * way
            val py = y + dirY * way
            val column = floor(px / cells.cell).toInt()
            val row = floor(py / cells.cell).toInt()
            val index = row * cells.columns + column
            if (index != lastCell) {
                lastCell = index
                val sparkles = random.nextFloat() < facets
                freeze(column, row, start + way * slowness, if (sparkles) FACET else if (hasBarbs && way < 0.7f * length) ICE else PALE)
            }
            if (hasBarbs && way >= nextBarb) {
                nextBarb += barbGap
                val barb = FrozenGlassStyle.Barb.value * dp * (1f - way / length)
                if (barb > 1.2f * cells.cell) {
                    needle(px, py, angle + side * BARB_ANGLE, barb, start + way * slowness, lit, hasBarbs = false)
                }
                side = -side
            }
            way += stride
        }
    }

    private fun freeze(column: Int, row: Int, at: Float, kind: Byte) {
        if (column !in 0 until cells.columns || row !in 0 until cells.rows) return
        cells.measure(cells.middle(column), cells.middle(row))
        if (cells.depth < 0f) return
        val index = row * cells.columns + column
        val capped = at.coerceAtMost(1f)
        // Crystals lie on the haze, and the brighter tone wins where two cross
        if (kind > tone[index]) tone[index] = kind
        if (capped < arrival[index]) arrival[index] = capped
    }

    fun isFrozen(column: Int, row: Int, strength: Float): Boolean =
        strength > 0f && arrival[row * cells.columns + column] <= strength

    /** ARGB, not premultiplied. A crystal's newest cells are still thin. */
    fun colours(strength: Float): IntArray = IntArray(arrival.size) { index ->
        val since = strength - arrival[index]
        when {
            strength <= 0f || since < 0f -> 0
            tone[index] == HAZE || tone[index] == RIME -> TONES[tone[index].toInt()]
            since < THIN -> TONES[PALE.toInt()]
            else -> TONES[tone[index].toInt()]
        }
    }

    companion object {
        private const val NEVER = 9f
        private const val THIN = 0.06f
        private const val BARB_ANGLE = 1.05f

        private const val HAZE: Byte = 1
        private const val RIME: Byte = 2
        private const val PALE: Byte = 3
        private const val ICE: Byte = 4
        private const val FACET: Byte = 5
        private val TONES = with(FrozenGlassStyle) {
            intArrayOf(0, HazeTone.toArgb(), RimeTone.toArgb(), PaleTone.toArgb(), IceTone.toArgb(), FacetTone.toArgb())
        }

        private fun bayer2(x: Float, y: Float): Float {
            val a = floor(x)
            val b = floor(y)
            return (a * 0.5f + b * b * 0.75f).mod(1f)
        }

        /** The dither of the shaders, 0 until 1. */
        fun bayer8(column: Int, row: Int): Float {
            val x = column.toFloat()
            val y = row.toFloat()
            return bayer2(x, y) + 0.25f * bayer2(0.5f * x, 0.5f * y) + 0.0625f * bayer2(0.25f * x, 0.25f * y)
        }
    }
}

/**
 * Cracks that run in from the edge as the glass is strained, as cells in the order in which they open.
 */
internal class IceCracks(cells: GlassCells, seed: Int) {
    /** Column, row and strain at which it opens, for each cell. */
    val columns: IntArray
    val rows: IntArray
    val opensAt: FloatArray
    val count: Int get() = columns.size

    init {
        val random = Random(seed)
        val found = LinkedHashMap<Int, Float>()
        fun open(x: Float, y: Float, at: Float): Boolean {
            val column = floor(x / cells.cell).toInt()
            val row = floor(y / cells.cell).toInt()
            if (column !in 0 until cells.columns || row !in 0 until cells.rows) return false
            cells.measure(cells.middle(column), cells.middle(row))
            if (cells.depth < 0f) return false
            val key = row * cells.columns + column
            found[key] = min(found[key] ?: 1f, at.coerceIn(0.01f, 1f))
            return true
        }

        fun run(fromX: Float, fromY: Float, heading: Float, length: Float, from: Float, forks: Boolean) {
            val stride = cells.cell / 2f
            val kink = max(4f * cells.density, 2.5f * cells.cell)
            var x = fromX
            var y = fromY
            var angle = heading
            var way = 0f
            var sinceKink = 0f
            var fork = length * (0.35f + 0.25f * random.nextFloat())
            while (way < length) {
                val at = from + (1f - from) * (way / length)
                if (!open(x, y, at) && way > 2f * cells.cell) return
                x += cos(angle) * stride
                y += sin(angle) * stride
                way += stride
                sinceKink += stride
                if (sinceKink >= kink) {
                    sinceKink = 0f
                    angle = heading + (random.nextFloat() - 0.5f) * 1.7f
                }
                if (forks && way >= fork) {
                    fork = Float.MAX_VALUE
                    val side = if (random.nextBoolean()) 1f else -1f
                    run(x, y, angle + side * 0.95f, (length - way) * 0.75f, at, forks = false)
                }
            }
        }

        val depth = min(cells.width, cells.height)
        val number = max(3, (cells.edge / (52f * cells.density)).toInt())
        val turn = random.nextFloat()
        for (i in 0 until number) {
            cells.edgeAt(cells.edge * ((i + turn + 0.35f * random.nextFloat()) / number))
            val inward = kotlin.math.atan2(-cells.outY, -cells.outX)
            run(
                cells.x, cells.y, inward + (random.nextFloat() - 0.5f) * 0.7f,
                // Hardly past the icon's edge, or white cracks and a white icon run into one
                length = depth * (0.32f + 0.2f * random.nextFloat()),
                from = 0.5f * i / number, forks = true
            )
        }
        val ordered = found.entries.sortedBy { it.value }
        columns = IntArray(ordered.size) { ordered[it].key % cells.columns }
        rows = IntArray(ordered.size) { ordered[it].key / cells.columns }
        opensAt = FloatArray(ordered.size) { ordered[it].value }
    }
}
