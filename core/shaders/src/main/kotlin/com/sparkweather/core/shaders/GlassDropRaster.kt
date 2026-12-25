package com.sparkweather.core.shaders

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the curved back of a drop does to light that crosses it, by the slope of the water there.
 *
 * Whoever looks at the screen sees a drop through its flat side, the one on the glass. Their line
 * of sight runs straight through the water and leaves it through the dome, from water into air,
 * where it is bent towards the middle of the drop. Behind a drop one therefore sees what lies on
 * the other side of its middle: the picture upside down, and more of it than the drop covers.
 *
 * Where the dome is steeper than about 49 degrees no light gets through at all: it is thrown back
 * into the water. That, and not paint, is the dark rim of a drop on a window.
 */
internal object DropOptics {
    private const val WATER = 1.333f
    private const val STEPS = 96

    /** Slopes beyond this, more than 67 degrees, are as dark as this one. */
    const val STEEPEST = 2.4f

    /** What still shows through a part of the dome that throws the light back. */
    private const val THROWN_BACK = 0.12f

    private val bends = FloatArray(STEPS + 1)
    private val passes = FloatArray(STEPS + 1)

    init {
        var bendAtLimit = 0f
        for (i in 0..STEPS) {
            val slope = i * STEEPEST / STEPS
            val cosIn = 1f / sqrt(1f + slope * slope)
            val sinIn = slope * cosIn
            val sinOut = WATER * sinIn
            if (sinOut >= 0.9995f) {
                bends[i] = bendAtLimit
                passes[i] = THROWN_BACK
                continue
            }
            val cosOut = sqrt(1f - sinOut * sinOut)
            // Tangent of the angle between the way in and the way out
            bends[i] = (sinOut * cosIn - cosOut * sinIn) / (cosOut * cosIn + sinOut * sinIn)
            bendAtLimit = bends[i]
            // Fresnel, for light of no particular polarisation
            val across = (WATER * cosIn - cosOut) / (WATER * cosIn + cosOut)
            val along = (WATER * cosOut - cosIn) / (WATER * cosOut + cosIn)
            passes[i] = max(1f - 0.5f * (across * across + along * along), THROWN_BACK)
        }
    }

    /** How far sideways the line of sight has gone for each unit of depth behind the drop. */
    fun bend(slope: Float): Float = at(bends, slope)

    /** The share of the light behind that comes through, 1 for all of it. */
    fun through(slope: Float): Float = at(passes, slope)

    private fun at(table: FloatArray, slope: Float): Float {
        val at = (slope.coerceIn(0f, STEEPEST) / STEEPEST) * STEPS
        val i = min(at.toInt(), STEPS - 1)
        return table[i] + (table[i + 1] - table[i]) * (at - i)
    }
}

/**
 * Draws the water of a [GlassDropSimulation] onto the pixel grid, one value per cell, for
 * GLASS_DROPS_AGSL to make the picture from. All the optics are worked out here, cell by cell and
 * once per cell, and the shader only fetches what a cell shows.
 *
 * A cell of [map] holds four bytes, the lowest first:
 *  - water: how far away, across and down, the scene is that shows in this cell, in steps of
 *    [SHIFT_STEP_DP] around 128; the share of its light that comes through, 1..255; and 1..127 for
 *    the light on top of it, the rim and the glint.
 *  - ice, a snowflake: 128, 128, how solid it is, and 128..255 for its tone.
 *  - the shadow beside a drop: 0, 0, its depth, 0.
 *  - nothing: 0.
 *
 * Plain arrays and arithmetic: it runs on a desk as well as on a phone. Nothing is allocated while
 * drawing.
 */
internal class GlassDropRaster {
    var columns = 0
        private set
    var rows = 0
        private set
    var map = IntArray(0)
        private set

    /** The rows that hold anything, or an empty range. Only these are ever cleared. */
    var top = 0
        private set
    var bottom = -1
        private set

    // The round parts a drop is made of, seen from its middle: where, and one over the radius squared
    private val partX = FloatArray(MAX_PARTS)
    private val partY = FloatArray(MAX_PARTS)
    private val partRadius = FloatArray(MAX_PARTS)
    private val partInv = FloatArray(MAX_PARTS)
    private var parts = 0

    fun resize(columns: Int, rows: Int) {
        if (columns == this.columns && rows == this.rows) return
        this.columns = columns
        this.rows = rows
        map = IntArray(columns * rows)
        top = 0
        bottom = -1
    }

    /**
     * [cell] is the size of a cell in dp. The light of the scene is at ([lightX], [lightY]) dp if
     * [hasLight], and otherwise comes from the upper left as everywhere in the app. ([pullX],
     * [pullY]) is the pull along the glass, see [DropPull]: a drop hangs into it.
     */
    fun draw(
        sim: GlassDropSimulation,
        cell: Float,
        lightX: Float,
        lightY: Float,
        hasLight: Boolean,
        pullX: Float,
        pullY: Float
    ) {
        if (columns == 0 || rows == 0) return
        if (bottom >= top) java.util.Arrays.fill(map, top * columns, (bottom + 1) * columns, 0)
        top = rows
        bottom = -1

        for (i in 0 until GlassDropSimulation.MAX_FLAKES) if (sim.flakeLive[i]) drawFlake(sim, i, cell)
        for (i in 0 until GlassDropSimulation.MAX_DROPS) {
            if (sim.live[i]) drawDrop(sim, i, cell, lightX, lightY, hasLight, pullX, pullY)
        }
        for (i in 0 until GlassDropSimulation.MAX_SPRAY) {
            if (sim.sprayLive[i]) light(floor(sim.sprayX[i] / cell).toInt(), floor(sim.sprayY[i] / cell).toInt(), SPRAY_LIGHT)
        }
        for (i in 0 until GlassDropSimulation.MAX_RIPPLES) if (sim.rippleLive[i]) drawRipple(sim, i, cell)
    }

    // ----------------------------------------------------------------------------------- Drops

    private fun part(x: Float, y: Float, radius: Float) {
        if (parts == MAX_PARTS || radius <= 0f) return
        partX[parts] = x
        partY[parts] = y
        partRadius[parts] = radius
        partInv[parts] = 1f / (radius * radius)
        parts++
    }

    private fun drawDrop(
        sim: GlassDropSimulation,
        i: Int,
        cell: Float,
        lightX: Float,
        lightY: Float,
        hasLight: Boolean,
        pullX: Float,
        pullY: Float
    ) {
        val cx = sim.x[i]
        val cy = sim.y[i]
        val wide = 1f + sim.wobble[i]
        val r = sim.radius[i] * wide
        if (r <= 0f) return
        // The same water spread wider lies flatter: its edge meets the glass at a smaller angle
        val steep = (GlassDropSimulation.CONTACT_SIN / (wide * wide * wide)).coerceIn(FLATTEST, STEEPEST_EDGE)

        // Where the light comes from, seen from this drop
        var lx = DEFAULT_LIGHT_X
        var ly = DEFAULT_LIGHT_Y
        if (hasLight) {
            val dx = lightX - cx
            val dy = lightY - cy
            val far = hypot(dx, dy)
            if (far > r) {
                lx = dx / far
                ly = dy / far
            }
        }

        val dx = sim.dirX[i]
        val dy = sim.dirY[i]
        val out = sim.drawnOut[i]
        if (r < cell * BEAD_BELOW_CELLS) {
            // Too small for a shape: one lit cell, or as long as it is still a piece of trail, a line
            val reach = out * TRAIL_PIECE_DP
            var along = -reach
            do {
                light(floor((cx + dx * along) / cell).toInt(), floor((cy + dy * along) / cell).toInt(), BEAD_LIGHT)
                along += 0.7f * cell
            } while (along <= reach)
            return
        }

        parts = 0
        part(0f, 0f, r)
        if (out > 0f) {
            // A piece of trail: three in a row, closing up into one bead
            part(dx * r * 1.5f * out, dy * r * 1.5f * out, r * (1f - 0.2f * out))
            part(-dx * r * 1.5f * out, -dy * r * 1.5f * out, r * (1f - 0.2f * out))
        } else if (r >= cell * ROUND_BELOW_CELLS) {
            // No drop on glass is round: two bulges, each drop its own
            val seed = sim.shape[i]
            val a = (seed and 0xFF) / 255f
            val b = ((seed shr 8) and 0xFF) / 255f
            val c = ((seed shr 16) and 0x7F) / 127f
            val turn = a * 6.2832f
            val other = turn + 1.9f + 2.5f * b
            part(cos(turn) * r * (0.24f + 0.16f * b), sin(turn) * r * (0.24f + 0.16f * b), r * (0.80f - 0.10f * c))
            part(cos(other) * r * (0.22f + 0.18f * c), sin(other) * r * (0.22f + 0.18f * c), r * (0.74f + 0.08f * a))
        }
        val run = sim.stretch[i]
        if (run > 0.02f) {
            // Drawn out behind itself as it runs: a full head and a thin tail
            part(-dx * r * (0.5f + 0.75f * run), -dy * r * (0.5f + 0.75f * run), r * (0.80f - 0.22f * run))
            if (run > 0.25f) part(-dx * r * (0.9f + 1.5f * run), -dy * r * (0.9f + 1.5f * run), r * (0.52f - 0.14f * run))
        }
        val gulp = sim.gulp[i]
        if (gulp > 0f) {
            val g = gulp * gulp * (3f - 2f * gulp)
            part(sim.gulpX[i] * g, sim.gulpY[i] * g, sim.gulpRadius[i] * (0.4f + 0.6f * g))
        }

        var left = 0f
        var right = 0f
        var up = 0f
        var down = 0f
        for (p in 0 until parts) {
            left = min(left, partX[p] - partRadius[p])
            right = max(right, partX[p] + partRadius[p])
            up = min(up, partY[p] - partRadius[p])
            down = max(down, partY[p] + partRadius[p])
        }
        val shade = (SHADOW_REACH * r).coerceIn(cell, SHADOW_MOST_CELLS * cell)
        val margin = shade + cell
        val firstColumn = max(floor((cx + left - margin) / cell).toInt(), 0)
        val lastColumn = min(floor((cx + right + margin) / cell).toInt(), columns - 1)
        val firstRow = max(floor((cy + up - margin) / cell).toInt(), 0)
        val lastRow = min(floor((cy + down + margin) / cell).toInt(), rows - 1)
        if (firstColumn > lastColumn || firstRow > lastRow) return
        touch(firstRow, lastRow)

        val pull = min(hypot(pullX, pullY), 1f)
        val hangX = if (pull > 1e-4f) pullX / hypot(pullX, pullY) else 0f
        val hangY = if (pull > 1e-4f) pullY / hypot(pullX, pullY) else 0f
        val depth = BEHIND * r
        val rimDp = RIM_CELLS * cell
        val crown = sim.crown[i]
        val body = SkyMath.smoothstep(0.2f, 0.55f, steep)
        val castsShadow = r >= cell * SHADOW_FROM_CELLS
        var drawn = false

        for (row in firstRow..lastRow) {
            val py = (row + 0.5f) * cell - cy
            val base = row * columns
            for (column in firstColumn..lastColumn) {
                val px = (column + 0.5f) * cell - cx

                // How deep inside the drop, 1 in the middle of a part and 0 on its edge, and the
                // way further in. Where parts meet they run into each other as water does.
                var ex = px - partX[0]
                var ey = py - partY[0]
                var inside = 1f - (ex * ex + ey * ey) * partInv[0]
                var inX = -2f * ex * partInv[0]
                var inY = -2f * ey * partInv[0]
                for (p in 1 until parts) {
                    ex = px - partX[p]
                    ey = py - partY[p]
                    val other = 1f - (ex * ex + ey * ey) * partInv[p]
                    val near = max(MELD - abs(inside - other), 0f) / MELD
                    val more = near * near * MELD * 0.25f
                    val share = 0.5f * near
                    val ox = -2f * ex * partInv[p]
                    val oy = -2f * ey * partInv[p]
                    if (inside >= other) {
                        inside += more
                        inX += (ox - inX) * share
                        inY += (oy - inY) * share
                    } else {
                        inside = other + more
                        inX = ox + (inX - ox) * share
                        inY = oy + (inY - oy) * share
                    }
                }

                if (inside <= 0f) {
                    if (!castsShadow) continue
                    // Beside the drop, away from the light: its shadow on what lies behind
                    val sx = px + lx * shade
                    val sy = py + ly * shade
                    var cover = 0f
                    for (p in 0 until parts) {
                        ex = sx - partX[p]
                        ey = sy - partY[p]
                        cover = max(cover, 1f - (ex * ex + ey * ey) * partInv[p])
                    }
                    if (cover > 0f) {
                        val at = base + column
                        val old = map[at]
                        val depthByte = (min(cover * 3f, 1f) * 255f).toInt().coerceAtLeast(1)
                        if (old == 0 || (old ushr 24 == 0 && (old shr 16 and 0xFF) < depthByte)) map[at] = depthByte shl 16
                    }
                    continue
                }

                val rimward = 1f - min(inside, 1f)
                val inward = hypot(inX, inY)
                var ux = 0f
                var uy = 0f
                if (inward > 1e-6f) {
                    ux = inX / inward
                    uy = inY / inward
                }
                // Hanging: steeper where the drop leans into the pull, flatter behind
                val leans = -(ux * hangX + uy * hangY) * pull
                val edge = (steep * (1f + HANGS * leans)).coerceAtMost(STEEPEST_EDGE)
                val slope = sqrt(rimward) * edge / sqrt(1f - edge * edge * rimward)

                val bend = DropOptics.bend(slope) * depth
                val shiftX = ((ux * bend) / SHIFT_STEP_DP).roundToInt().coerceIn(-127, 127) + 128
                val shiftY = ((uy * bend) / SHIFT_STEP_DP).roundToInt().coerceIn(-127, 127) + 128

                // 1 on the side away from the light, -1 on the side towards it
                val far = ux * lx + uy * ly
                val distance = sqrt(rimward)
                var through: Float
                var lit: Float
                if (inward > 1e-6f && inside < inward * rimDp) {
                    // The outermost cell all round: dark where the dome turns the light away, bright
                    // where the light that went through the drop gathers. Whole steps, so it is a
                    // clean line and not a dither.
                    through = if (far < -0.7f) 0.25f else if (far < -0.3f) 0.5f else if (far < 0f) 0.75f else 1f
                    lit = if (far >= 0.3f) 0.75f else if (far > 0f) 0.5f else 0f
                } else {
                    // Inside it runs from shade to light across the drop, which dithers
                    val side = far * SkyMath.smoothstep(0.1f, 0.9f, distance)
                    val passes = DropOptics.through(slope)
                    through = (if (passes > 0.9f) 1f else passes) * (1f - SHADED * max(-side, 0f))
                    lit = GATHERED * max(side, 0f)
                }
                // A splash lies flat and thin: what there is of a rim is its crown, lit all round
                through = 1f - (1f - through) * body
                lit *= body
                if (crown > 0f) lit += crown * CROWN_LIGHT * SkyMath.smoothstep(0.5f, 0.85f, distance)

                map[base + column] = shiftX or (shiftY shl 8) or
                    ((through * 255f).toInt().coerceIn(1, 255) shl 16) or
                    ((1 + (lit.coerceIn(0f, 1f) * LIGHT_STEPS).roundToInt()) shl 24)
                drawn = true
            }
        }

        // The glint: one hard point of light, where the dome faces half way to the light
        if (drawn && body > 0.5f) {
            val gx = cx + lx * GLINT_AT * r
            val gy = cy + ly * GLINT_AT * r
            val size = max(0.55f * cell, GLINT_SIZE * r)
            for (row in max(floor((gy - size) / cell).toInt(), 0)..min(floor((gy + size) / cell).toInt(), rows - 1)) {
                for (column in max(floor((gx - size) / cell).toInt(), 0)..min(floor((gx + size) / cell).toInt(), columns - 1)) {
                    val ex = (column + 0.5f) * cell - gx
                    val ey = (row + 0.5f) * cell - gy
                    val at = row * columns + column
                    val kind = map[at] ushr 24
                    if (ex * ex + ey * ey <= size * size && kind in 1..127) map[at] = (map[at] and 0x00FFFFFF) or (GLINT shl 24)
                }
            }
        }

        if (!drawn) light(floor(cx / cell).toInt(), floor(cy / cell).toInt(), BEAD_LIGHT)
    }

    // --------------------------------------------------------------------------- Small things

    /** Light on a cell with nothing else to show: spray in flight, the ring of a small hit. */
    private fun light(column: Int, row: Int, amount: Float) {
        if (column < 0 || row < 0 || column >= columns || row >= rows) return
        touch(row, row)
        val at = row * columns + column
        val old = map[at]
        val kind = old ushr 24
        val level = 1 + (amount.coerceIn(0f, 1f) * LIGHT_STEPS).roundToInt()
        when {
            // Clear water that bends nothing
            kind == 0 -> map[at] = 128 or (128 shl 8) or (255 shl 16) or (level shl 24)
            kind < 128 && level > kind -> map[at] = (old and 0x00FFFFFF) or (level shl 24)
        }
    }

    private fun drawRipple(sim: GlassDropSimulation, i: Int, cell: Float) {
        val age = sim.rippleAge[i]
        val ring = RIPPLE_FROM_CELLS + (RIPPLE_TO_CELLS - RIPPLE_FROM_CELLS) * age
        val reach = ceil(ring).toInt() + 1
        val column = floor(sim.rippleX[i] / cell).toInt()
        val row = floor(sim.rippleY[i] / cell).toInt()
        val amount = RIPPLE_LIGHT * (1f - age)
        for (dy in -reach..reach) {
            for (dx in -reach..reach) {
                if (abs(hypot(dx.toFloat(), dy.toFloat()) - ring) < 0.5f) light(column + dx, row + dy, amount)
            }
        }
    }

    /**
     * A snowflake: six arms with branches, one cell thick. Worked out for one twelfth of it, into
     * which every cell is folded, so it is the same on all sides. As it melts, the arms shorten
     * from their tips.
     */
    private fun drawFlake(sim: GlassDropSimulation, i: Int, cell: Float) {
        val whole = sim.flakeWater[i]
        if (whole <= 0f) return
        // Fewer cells than this to an arm and it is a blot, whatever the size of the cells
        val arm = max(sim.flakeArm[i], ARM_LEAST_CELLS * cell)
        // Ice lies flat, so what is left of it goes with the square of what is left of an arm
        val left = sqrt((sim.flakeIce[i] / whole).coerceIn(0f, 1f))
        val settled = sim.flakeSettled[i]
        val length = arm * left * (0.75f + 0.25f * settled)
        val half = max(0.5f * cell, ARM_HALF_OF_ARM * arm)
        if (length < cell) return
        // Its middle in the middle of a cell, or the two sides would differ
        val cx = (floor(sim.flakeX[i] / cell) + 0.5f) * cell
        val cy = (floor(sim.flakeY[i] / cell) + 0.5f) * cell
        val reach = length + half + cell
        val firstColumn = max(floor((cx - reach) / cell).toInt(), 0)
        val lastColumn = min(floor((cx + reach) / cell).toInt(), columns - 1)
        val firstRow = max(floor((cy - reach) / cell).toInt(), 0)
        val lastRow = min(floor((cy + reach) / cell).toInt(), rows - 1)
        if (firstColumn > lastColumn || firstRow > lastRow) return
        touch(firstRow, lastRow)

        val isUpright = sim.flakeUpright[i]
        val isFine = arm >= TWO_BRANCHES_FROM_CELLS * cell
        for (row in firstRow..lastRow) {
            for (column in firstColumn..lastColumn) {
                var x = (column + 0.5f) * cell - cx
                var y = (row + 0.5f) * cell - cy
                if (isUpright) {
                    val t = x
                    x = t * COS_30 + y * SIN_30
                    y = -t * SIN_30 + y * COS_30
                }
                // Three folds over the line at 30 degrees bring any cell next to the arm along x
                y = abs(y)
                for (fold in 0 until 3) {
                    val over = -SIN_30 * x + COS_30 * y
                    if (over > 0f) {
                        x += 2f * over * SIN_30
                        y -= 2f * over * COS_30
                    }
                    y = abs(y)
                }
                var off = if (x <= length) y else hypot(x - length, y)
                var tone = 1f
                val twig = if (isFine) {
                    min(branch(x, y, 0.40f * arm, 0.26f * arm, length), branch(x, y, 0.68f * arm, 0.20f * arm, length))
                } else {
                    branch(x, y, 0.56f * arm, 0.30f * arm, length)
                }
                if (twig < off) {
                    off = twig
                    tone = 0.7f
                }
                if (off >= half * 1.01f) continue
                // The tip that is melting is half water already
                val solid = if (x > length - cell && left < 0.98f) 150 else 255
                tone *= 0.5f + 0.5f * settled
                map[row * columns + column] = 128 or (128 shl 8) or (solid shl 16) or ((128 + (tone * 127f).toInt().coerceIn(0, 127)) shl 24)
            }
        }
    }

    /** Distance from (x, y) to a branch that leaves the arm at [from], 60 degrees off it. */
    private fun branch(x: Float, y: Float, from: Float, length: Float, armLength: Float): Float {
        // A branch goes as the melting reaches the place it grows from
        if (armLength <= from) return Float.MAX_VALUE
        val along = ((x - from) * SIN_30 + y * COS_30).coerceIn(0f, length)
        return hypot(x - from - SIN_30 * along, y - COS_30 * along)
    }

    private fun touch(first: Int, last: Int) {
        if (first < top) top = first
        if (last > bottom) bottom = last
    }

    companion object {
        private const val MAX_PARTS = 8

        /** The unit the shift of the scene is stored in. 127 of them is the furthest a drop can look. */
        const val SHIFT_STEP_DP = 0.5f

        /**
         * How far behind the glass the picture lies, in radii of the drop. At seven a drop shows
         * about twice its own width of the scene, upside down: enough to see what it is, and to see
         * that it is not where it belongs.
         */
        private const val BEHIND = 7f

        /** Sines of the shallowest edge of a splash and of the steepest edge of a hanging drop. */
        private const val FLATTEST = 0.10f
        private const val STEEPEST_EDGE = 0.95f

        /** How much steeper the low side of a drop is under full pull. */
        private const val HANGS = 0.24f

        /** Parts of one drop closer than this in depth run together. */
        private const val MELD = 0.45f

        /** Below this many cells a drop is one round bead. */
        private const val ROUND_BELOW_CELLS = 2.2f

        // The app's light: from the upper left
        private const val DEFAULT_LIGHT_X = -0.6f
        private const val DEFAULT_LIGHT_Y = -0.8f

        /** The glint sits this share of the radius towards the light, and is this share of it wide. */
        private const val GLINT_AT = 0.42f
        private const val GLINT_SIZE = 0.13f

        /** Light is stored in this many steps. The step above them all is the glint. */
        const val LIGHT_STEPS = 125f
        const val GLINT = 127

        /** Width of the rim, and how much darker and lighter the two sides of the body get. */
        private const val RIM_CELLS = 0.95f
        private const val SHADED = 0.5f
        private const val GATHERED = 0.55f
        private const val CROWN_LIGHT = 0.75f

        /** Below this many cells a drop is a lit cell, and a piece of trail a line this long each way. */
        private const val BEAD_BELOW_CELLS = 1.15f
        private const val TRAIL_PIECE_DP = 6f
        private const val SHADOW_FROM_CELLS = 2.5f

        private const val SHADOW_REACH = 0.28f
        private const val SHADOW_MOST_CELLS = 2.5f

        private const val SPRAY_LIGHT = 0.8f
        private const val BEAD_LIGHT = 0.55f
        private const val RIPPLE_LIGHT = 0.9f
        private const val RIPPLE_FROM_CELLS = 0.3f
        private const val RIPPLE_TO_CELLS = 2.7f

        // A snowflake, in shares of the length of an arm
        private const val ARM_LEAST_CELLS = 4.5f
        private const val ARM_HALF_OF_ARM = 0.05f
        private const val TWO_BRANCHES_FROM_CELLS = 8.5f
        private const val SIN_30 = 0.5f
        private const val COS_30 = 0.8660254f
    }
}
