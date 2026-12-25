package com.sparkweather.core.shaders

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * All that is drawn of one strike, made in one go before it happens: the channel on the sky's cells
 * and the light of each pulse in the clouds. Plain arrays, so it can be made on any thread and tested.
 */
internal class StrikeArt(
    val plan: StrikePlan,
    val gridW: Int,
    val gridH: Int,
    /** [BoltRaster]'s cells, or null for a flash inside the cloud. */
    val bolt: IntArray?,
    /** [CloudScatter]'s map for each pulse of a flash in the cloud; one for all strokes of a bolt. */
    val lights: Array<IntArray>,
    val columns: Int,
    val rows: Int,
    /** The channel where it is in the open, for glass: x, y as fractions of the sky, top to bottom. */
    val path: FloatArray?,
    /** The middle of the light, as fractions of the sky, and how wide it is as a fraction of its height. */
    val glintX: Float,
    val glintY: Float,
    val glintRadius: Float,
    /** How far down the picture the leader has come at each sixteenth of its way; empty without a channel. */
    private val leaderDepths: FloatArray = FloatArray(0)
) {
    /** How far down the leader's tips are when it has come [leader] of its way, as a fraction of the sky's height. */
    fun leaderDepth(leader: Float): Float {
        if (leaderDepths.isEmpty()) return 1f
        val at = (leader * (leaderDepths.size - 1)).coerceIn(0f, leaderDepths.size - 1f)
        val low = at.toInt().coerceAtMost(leaderDepths.size - 2)
        return leaderDepths[low] + (leaderDepths[low + 1] - leaderDepths[low]) * (at - low)
    }

    companion object {
        /**
         * [clouds] are those of the moment it will strike. [haze] is how much rain or mist there is
         * in the air around a channel to glow, 0..1.
         */
        fun make(
            plan: StrikePlan,
            gridW: Int,
            gridH: Int,
            clouds: CloudField,
            haze: Float,
            keepClear: KeepClear? = KeepClear.HEADER
        ): StrikeArt {
            val aspect = gridW / gridH.toFloat()
            val columns = CloudScatter.columns(aspect)
            val rows = CloudScatter.ROWS
            val thickness = CloudScatter.thicknessGrid(clouds, columns, rows)
            val random = Random(plan.seed)

            if (plan.kind == StrikeKind.BOLT) {
                val shape = StepLeader.grow(plan.seed, aspect, keepClear)
                // It comes out of the cloud above the header or just beside its top
                val depth = BoltDepth(base = 0.05f + 0.15f * random.nextFloat(), inside = plan.depth, front = 0.05f + 0.05f * random.nextFloat())
                val cells = IntArray(gridW * gridH)
                BoltRaster.draw(shape, plan.seed, gridW, gridH, cells, depth, clouds::thickness)
                val light = IntArray(columns * rows)
                val sources = LightSources.of(shape) { depth.at(it) }
                CloudScatter.map(thickness, columns, rows, aspect, sources, plan.energy, haze, light)
                keepReadable(light, columns, rows, keepClear)

                val path = ArrayList<Float>()
                for (i in 0 until shape.size) {
                    val isSeen = shape.order[i] == 0 && shape.y[i] in 0f..1f && shape.x[i] in 0f..aspect && depth.at(shape.y[i]) < 0f
                    if (isSeen) { path += shape.x[i] / aspect; path += shape.y[i] }
                }
                val depths = FloatArray(LEADER_DEPTHS + 1)
                for (i in 0 until shape.size) {
                    val from = (shape.arrival[i] * LEADER_DEPTHS).toInt().coerceIn(0, LEADER_DEPTHS)
                    if (shape.y[i] > depths[from]) depths[from] = shape.y[i]
                }
                for (k in 1..LEADER_DEPTHS) depths[k] = maxOf(depths[k], depths[k - 1])
                val middle = (path.size / 4) * 2
                return StrikeArt(
                    plan, gridW, gridH, cells, arrayOf(light), columns, rows,
                    path = path.toFloatArray().takeIf { it.isNotEmpty() },
                    glintX = path.getOrElse(middle) { 0.5f },
                    glintY = path.getOrElse(middle + 1) { 0.3f },
                    glintRadius = BOLT_GLINT_RADIUS,
                    leaderDepths = depths
                )
            }

            val shape = CloudDischarge.grow(plan.seed, aspect, plan.x * aspect, plan.y, plan.reach)
            val pulses = plan.timeline.pulses
            var sumX = 0f
            var sumY = 0f
            for (i in 0 until shape.size) { sumX += shape.x[i]; sumY += shape.y[i] }
            val lights = Array(pulses) { k ->
                // One stretch after another, each overlapping the last: the flash crawls along the bank
                val sources = LightSources.of(shape, from = k / pulses.toFloat() - CRAWL_OVERLAP, to = (k + 1) / pulses.toFloat() + CRAWL_OVERLAP) { plan.depth }
                IntArray(columns * rows).also {
                    CloudScatter.map(thickness, columns, rows, aspect, sources, plan.energy, 0f, it)
                    keepReadable(it, columns, rows, keepClear)
                }
            }
            return StrikeArt(
                plan, gridW, gridH, null, lights, columns, rows, null,
                glintX = sumX / shape.size / aspect,
                glintY = sumY / shape.size,
                glintRadius = FLASH_GLINT_RADIUS
            )
        }

        /**
         * White figures stand in [keepClear], and a cloud lit to its lightest tone behind them
         * would swallow them for the length of a flash. Around their middle the cloud's brightest
         * light is rolled off to [READABLE] at most; fainter light stays as it is, and the hold
         * lets go so gradually towards the sides that no frame shows in the sky.
         */
        private fun keepReadable(light: IntArray, columns: Int, rows: Int, keepClear: KeepClear?) {
            if (keepClear == null) return
            val knee = sqrt(READABLE_FROM)
            val limit = sqrt(READABLE)
            val middleU = (keepClear.left + keepClear.right) / 2f
            val middleV = (keepClear.top + keepClear.bottom) / 2f
            val wide = (keepClear.right - keepClear.left) / 2f * READABLE_SPREAD
            val high = (keepClear.bottom - keepClear.top) / 2f * READABLE_SPREAD
            for (row in 0 until rows) {
                val dv = ((row + 0.5f) / rows - middleV) / high
                for (column in 0 until columns) {
                    val at = row * columns + column
                    // Stored as a square root
                    val red = (light[at] shr 16 and 0xFF) / 255f
                    if (red <= knee) continue
                    val du = ((column + 0.5f) / columns - middleU) / wide
                    val inside = exp(-(du * du + dv * dv))
                    if (inside < 0.02f) continue
                    val held = knee + (limit - knee) * (1f - exp(-(red - knee) / (limit - knee)))
                    val kept = red + (held - red) * inside
                    light[at] = (light[at] and 0xFF00FFFF.toInt()) or ((kept * 255f).roundToInt().coerceIn(0, 255) shl 16)
                }
            }
        }

        /**
         * The most light a cloud right behind the header takes, as a share of the lightest tone,
         * what is left alone, and how far beyond the figures the hold reaches (as a bell's width).
         */
        private const val READABLE = 0.5f
        private const val READABLE_FROM = 0.2f
        private const val READABLE_SPREAD = 1.5f

        private const val LEADER_DEPTHS = 16
        private const val CRAWL_OVERLAP = 0.18f
        private const val BOLT_GLINT_RADIUS = 0.05f
        private const val FLASH_GLINT_RADIUS = 0.14f
    }
}
