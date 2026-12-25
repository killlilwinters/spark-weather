package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Points of a channel that give off light. Places and depths are in heights of the sky. */
internal class LightSources(capacity: Int) {
    val x = FloatArray(capacity)
    val y = FloatArray(capacity)

    /** Light of this stretch: its share of the channel's times its length, a line source cut up. */
    val power = FloatArray(capacity)

    /** Behind the cloud's face if positive, in front of it if negative. */
    val depth = FloatArray(capacity)
    var size = 0
        private set

    fun add(x: Float, y: Float, power: Float, depth: Float) {
        if (size == this.x.size || power <= 0f) return
        this.x[size] = x
        this.y[size] = y
        this.power[size] = power
        this.depth[size] = depth
        size++
    }

    companion object {
        /**
         * Every step of [shape] between the arrivals [from] and [to], each as deep as [depthAt] its
         * height. Steps that share a texel of the map become one source: summed there, they would
         * tell the map nothing more.
         */
        fun of(shape: BoltShape, from: Float = 0f, to: Float = 1f, depthAt: (y: Float) -> Float): LightSources {
            val across = ((shape.aspect + 2f * BEYOND) * CloudScatter.ROWS).toInt() + 1
            val down = ((1f + 2f * BEYOND) * CloudScatter.ROWS).toInt() + 1
            val slot = IntArray(across * down) { -1 }
            val sources = LightSources(minOf(shape.size, slot.size))
            for (i in 0 until shape.size) {
                val p = shape.parent[i]
                if (p < 0 || shape.arrival[i] < from || shape.arrival[i] > to) continue
                val mx = (shape.x[i] + shape.x[p]) / 2f
                val my = (shape.y[i] + shape.y[p]) / 2f
                // Light from far outside the picture would only cost time
                if (my <= -BEYOND || my >= 1f + BEYOND || mx <= -BEYOND || mx >= shape.aspect + BEYOND) continue
                val power = shape.level[i] * hypot(shape.x[i] - shape.x[p], shape.y[i] - shape.y[p])
                val at = ((my + BEYOND) * CloudScatter.ROWS).toInt() * across + ((mx + BEYOND) * CloudScatter.ROWS).toInt()
                val s = slot[at]
                if (s < 0) {
                    slot[at] = sources.size
                    sources.add(mx, my, power, depthAt(my))
                } else {
                    val all = sources.power[s] + power
                    sources.x[s] += (mx - sources.x[s]) * power / all
                    sources.y[s] += (my - sources.y[s]) * power / all
                    sources.power[s] = all
                }
            }
            return sources
        }

        /** How far outside the picture a stretch still counts, in heights. */
        private const val BEYOND = 0.3f
    }
}

/**
 * How the clouds scatter the light of one discharge towards the viewer, worked out once per stroke
 * on a coarse map and not for every pixel of every frame. The shader only looks it up, multiplies
 * by the cloud's own density at each cell and by the stroke's brightness in time.
 *
 * The model is that of the sun and moon in the sky shader, with the light inside the picture:
 *  - **A line light.** The channel is cut into short stretches, each a point light of power by
 *    length, and their light is summed: inverse square from each, which near a long channel adds up
 *    to the gentler falloff of a line.
 *  - **Extinction on the way (Beer-Lambert).** Light is lost as exp(-tau), tau being the cloud
 *    that the straight way from the stretch to the place passes through, sampled in between.
 *  - **Single scattering, strongly forwards (Henyey-Greenstein, g = 0.85 as for cloud droplets).**
 *    The angle is that between the light's way and the line of sight. A channel behind the cloud's
 *    face shines forwards through it: a tight bright core where the cloud in front is thin. One in
 *    front of the cloud would have to be scattered straight back, which droplets hardly do.
 *  - **Multiple scattering, by octaves.** Light scattered many times goes further and forgets its
 *    direction. Each octave has half the extinction, half the anisotropy and half the weight of
 *    the one before (Wrenninge's approximation, as used for film clouds). The later octaves are the
 *    soft glow from inside a thick cloud, and nearly all of the light a bank gives back from a
 *    bolt in front of it.
 *
 * The clouds are a layer seen face on. What the shader's density rises through is taken as how far
 * the cloud bulges towards the viewer, which gives the two cases their relief:
 *  - A channel **behind** the face (the hidden part of a bolt, a flash in the cloud) is seen through
 *    the cloud in front: thin places glow, billows stay dark, and the deeper it is the wider and
 *    dimmer its glow.
 *  - A channel **in front** lights the face from the side, as a lamp held close to a wall lights
 *    its relief: a thick cloud gives light back like a matt surface, so what counts is how squarely
 *    a slope faces the channel (Lambert's cosine, softened for the later octaves because light gets
 *    round a billow inside the cloud), and billows in the way cast shadows.
 *
 * Approximations: one layer and one depth per stretch in place of a volume; an extinction scaled
 * to the picture, not to the thousands of optical depths of a real thundercloud; and the scattering
 * placed at the cloud's face.
 */
internal object CloudScatter {
    /** Rows of the map. The clouds have no detail finer than a twelfth of the sky's width. */
    const val ROWS = 80

    fun columns(aspect: Float): Int = (ROWS * aspect).roundToInt().coerceIn(8, 2 * ROWS)

    /** [CloudField.thickness] at the middle of every texel. */
    fun thicknessGrid(field: CloudField, columns: Int, rows: Int = ROWS): FloatArray =
        FloatArray(columns * rows) { field.thickness((it % columns + 0.5f) / columns, (it / columns + 0.5f) / rows) }

    /**
     * The map for [sources] of a discharge of [energy], 0..1, as opaque ARGB: red is the light the
     * clouds send to the viewer, green the glow of the air right around a channel that is in the open.
     * Both are rolled off to 0..1 and stored as square roots, which keeps the faint end smooth; the
     * clouds' light is first exposed for the channel, see [EXPOSURE].
     * [haze] is how much there is in the air to glow, 0..1.
     */
    fun map(thickness: FloatArray, columns: Int, rows: Int, aspect: Float, sources: LightSources, energy: Float, haze: Float, into: IntArray) {
        val texel = 1f / rows
        val texelX = aspect / columns
        for (row in 0 until rows) {
            val py = (row + 0.5f) * texel
            for (column in 0 until columns) {
                val px = (column + 0.5f) * texelX
                val at = row * columns + column
                val here = thickness[at]
                // The face of the cloud here: how far it bulges, and which way it slopes
                val bulge = RELIEF * here
                val slopeX = RELIEF * (thickness[row * columns + minOf(column + 1, columns - 1)] - thickness[row * columns + maxOf(column - 1, 0)]) / (2f * texelX)
                val slopeY = RELIEF * (thickness[minOf(row + 1, rows - 1) * columns + column] - thickness[maxOf(row - 1, 0) * columns + column]) / (2f * texel)
                val steepness = sqrt(1f + slopeX * slopeX + slopeY * slopeY)
                var cloud = 0f
                var air = 0f
                for (s in 0 until sources.size) {
                    val dx = sources.x[s] - px
                    val dy = sources.y[s] - py
                    val r2 = dx * dx + dy * dy
                    if (r2 > REACH * REACH) continue
                    val r = sqrt(r2)
                    val z = sources.depth[s]
                    val steps = ceil(r / (texel * MARCH_TEXELS)).toInt().coerceIn(1, MOST_MARCH)

                    if (z > 0f) {
                        // Behind the face: through the cloud all the way
                        val d2 = r2 + z * z
                        val d = sqrt(d2)
                        var sum = 0f
                        for (k in 0 until steps) {
                            val f = (k + 0.5f) / steps
                            val gx = ((px + dx * f) / texelX).toInt().coerceIn(0, columns - 1)
                            val gy = ((py + dy * f) / texel).toInt().coerceIn(0, rows - 1)
                            sum += thickness[gy * columns + gx]
                        }
                        val tau = EXTINCTION * d * 0.5f * (sum / steps + here)
                        // cos of the angle between the light's way and the way to the viewer
                        val mu = z / d
                        val e8 = exp(-tau / 8f)
                        val e4 = e8 * e8
                        val e2 = e4 * e4
                        val scattered = e2 * e2 * phase(G, mu) +
                            0.5f * e2 * phase(G / 2f, mu) +
                            0.25f * e4 * phase(G / 4f, mu) +
                            0.125f * e8 * phase(G / 8f, mu)
                        cloud += INSIDE_GAIN * sources.power[s] / (d2 + SOFT * SOFT) * scattered
                    } else {
                        // In front: the face is lit from the side
                        val rise = (-z - bulge).coerceAtLeast(CLOSEST)
                        val d2 = r2 + rise * rise
                        val d = sqrt(d2)
                        // Billows that stand in the straight way from here to the channel
                        var inWay = 0f
                        for (k in 0 until steps) {
                            val f = (k + 0.5f) / steps
                            val gx = ((px + dx * f) / texelX).toInt().coerceIn(0, columns - 1)
                            val gy = ((py + dy * f) / texel).toInt().coerceIn(0, rows - 1)
                            inWay += ((RELIEF * thickness[gy * columns + gx] - (bulge + f * rise)) / SHADOW_EDGE).coerceIn(0f, 1f)
                        }
                        val tau = SHADOW * r * inWay / steps
                        // The normal of the face is (-slopeX, -slopeY, 1): a slope that rises away from the channel looks at it
                        val facing = (rise - slopeX * dx - slopeY * dy) / (d * steepness)
                        val direct = facing.coerceAtLeast(0f)
                        val around = ((facing + WRAP) / (1f + WRAP)).coerceAtLeast(0f)
                        val mu = -rise / d
                        val e4 = exp(-tau / 4f)
                        val e2 = e4 * e4
                        val scattered = direct * (e2 * e2 * phase(G, mu) + 0.5f * e2 * phase(G / 2f, mu)) +
                            around * (0.25f * e2 * phase(G / 4f, mu) + 0.125f * e4 * phase(G / 8f, mu))
                        cloud += FRONT_GAIN * sources.power[s] / (d2 + SOFT * SOFT) * scattered
                        air += sources.power[s] / (r2 + AIR_SOFT * AIR_SOFT) * exp(-r / AIR_REACH)
                    }
                }
                // Half the exponent, because the shader squares what it reads
                val red = (1f - exp(-energy * cloud)).pow(EXPOSURE / 2f)
                val green = sqrt(1f - exp(-AIR_GAIN * energy * haze * air))
                into[at] = OPAQUE or
                    ((red * 255f).roundToInt().coerceIn(0, 255) shl 16) or
                    ((green * 255f).roundToInt().coerceIn(0, 255) shl 8)
            }
        }
    }

    /** Henyey-Greenstein: the share of light scattered at the angle whose cosine is [mu]. */
    fun phase(g: Float, mu: Float): Float {
        val k = 1f + g * g - 2f * g * mu
        return (1f - g * g) / (4f * PI.toFloat() * k * sqrt(k))
    }

    private const val OPAQUE = 0xFF shl 24

    /** Forward scattering of cloud droplets. */
    const val G = 0.85f

    /** Optical depth per height of the sky through cloud of thickness 1. */
    private const val EXTINCTION = 9f

    /** How far cloud of thickness 1 bulges towards the viewer, in heights of the sky. */
    private const val RELIEF = 0.045f

    /** Optical depth per height of the sky through a billow that stands in the way, and how soft its edge is. */
    private const val SHADOW = 40f
    private const val SHADOW_EDGE = 0.02f

    /** How far light gets round a billow by being scattered inside it: 0 would be a hard, matt surface. */
    private const val WRAP = 0.45f

    /** A channel in front is never closer to the cloud's face than this, or one cell would outshine all others. */
    private const val CLOSEST = 0.02f

    /** Beyond this, in heights, a stretch of channel gives a place nothing worth adding up. */
    private const val REACH = 0.75f

    /** The channel is not a line without width: this close, its light stops growing. */
    private const val SOFT = 0.02f

    private const val MARCH_TEXELS = 1.5f
    private const val MOST_MARCH = 14

    /** The halo of a channel in rain or haze: how tight it is and how fast it is gone. */
    private const val AIR_SOFT = 0.012f
    private const val AIR_REACH = 0.03f

    /**
     * From summed light to what the map holds, for a channel in front of the cloud, behind its face,
     * and for the air. Set so that the strongest strike right at the cloud is the upper limit; all
     * that is fainter follows from its energy, depth and distance.
     */
    /**
     * The picture is exposed for the channel, as an eye or a camera is that looks at one: what is
     * lit a little falls back into the dark of the storm, and the sky away from the strike stays
     * dark. Above 1 the faint end is pressed down; 1 would show all the light there is, a grey sky.
     */
    private const val EXPOSURE = 1.6f

    private const val FRONT_GAIN = 5f
    private const val INSIDE_GAIN = 22f
    private const val AIR_GAIN = 0.004f
}
