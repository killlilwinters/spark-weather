package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SkyMath.mix
import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * What shines on the water.
 *
 * @param elevationDeg its real height over the horizon. From below it nothing reaches the water.
 * @param strength 1 for a clear sun or a full moon, 0 behind closed clouds.
 */
class SeaLight(val elevationDeg: Float, val strength: Float, val isMoon: Boolean) {
    companion object {
        /** By day the sun and by night the moon, with [moonElevationDeg] and the lit share of its disc. */
        fun of(scene: WeatherSceneState, moonElevationDeg: Float, moonLit: Float): SeaLight {
            val open = if (SkyDisc.isShown(scene)) SkyDisc.openness(scene.cloudCover) else 0f
            if (!SkyDisc.isMoon(scene)) return SeaLight(scene.solarElevationDeg, open, isMoon = false)
            // Its light grows faster than its lit part
            return SeaLight(moonElevationDeg, open * moonLit.coerceIn(0f, 1f).pow(1.5f), isMoon = true)
        }
    }
}

/**
 * A window onto the sea. Sizes are in cells of the pixel grid.
 *
 * @param horizon the row of the horizon.
 * @param focal how large things are: a meter at a distance of a meter is this many cells.
 * @param lightX the column the sun or moon stands over.
 */
class SeaView(val columns: Int, val rows: Int, val horizon: Float, val focal: Float, val lightX: Float, val light: SeaLight) {
    /** The row at which the sun or moon stands. */
    val lightY: Float get() = horizon - focal * tan(radians)

    internal val radians: Float get() = light.elevationDeg * PI.toFloat() / 180f
}

/**
 * Draws a [SeaSurface] under the sky of a city: what the water mirrors is that sky, by the angle at
 * which each spot is seen (Fresnel), and under it is dark water, green where a wave is thin against the
 * light. Then come the glitter of the sun or moon and the foam, and all of it goes into a few tones with
 * the same dithering as the sky.
 *
 * @param sky the picture of the sky the sea lies under, [SeaView.columns] wide and at least to the horizon.
 */
class StillSea(private val surface: SeaSurface, private val view: SeaView, scene: WeatherSceneState, sky: IntArray) {
    private val columns = view.columns
    private val rows = view.rows
    private val eye = EYE_M + surface.heightM * EYE_PER_HEIGHT
    private val sheets = surface.sheets

    /** How far apart the looks into the distance are, as a factor. */
    private val stride = 1f + 1.6f / view.focal

    /** The water at the lower edge. Nearer waves are held lower: one of them would hide all the others. */
    private val nearest = view.focal * eye / (rows - view.horizon) * 0.55f

    private val mirror = Mirror(sky, columns, view.horizon.toInt().coerceIn(1, rows))
    private val palette: Palette
    private val day = smoothstep(-7f, 14f, scene.solarElevationDeg)

    // What a column of cells has gathered so far
    private val bright = FloatArray(rows)
    private val green = FloatArray(rows)
    private val shine = FloatArray(rows)
    private val white = FloatArray(rows)
    private val cover = FloatArray(rows)

    private val body = FloatArray(3)
    private val thin = FloatArray(3)
    private val lamp = FloatArray(3)
    private val far = FloatArray(3)
    private val looks = Looks()
    private val bodyLight: Float
    private val thinLight: Float
    private val farLight: Float

    // The place of a spot in each sheet, from the search for its height to the look at its slope
    private val corners = IntArray(sheets.size * 4)
    private val across = FloatArray(sheets.size)
    private val along = FloatArray(sheets.size)

    init {
        // Water has the color of the light that comes back out of it, so it darkens with the day
        val lit = mix(0.24f, 1f, day)
        val top = mirror.at(1f, 0.5f)
        // and under a red sky it is no longer blue
        val warm = ((top[0] - top[2]) * 2.2f).coerceIn(0f, 0.75f)
        body[0] = mix(mix(0.020f, 0.030f, day) + 0.05f * top[0] * lit, 0.42f * top[0], warm)
        body[1] = mix(mix(0.058f, 0.165f, day) + 0.10f * top[1] * lit, 0.50f * top[1], warm)
        body[2] = mix(mix(0.120f, 0.250f, day) + 0.12f * top[2] * lit, 0.62f * top[2] + 0.05f, warm)
        // Under grey clouds the sea is slate, and the darker the clouds the darker it is
        val strongest = max(top[0], max(top[1], top[2]))
        val grey = 1f - smoothstep(0.30f, 0.62f, (strongest - min(top[0], min(top[1], top[2]))) / strongest.coerceAtLeast(0.02f))
        val slate = mix(0.10f, 0.42f, day) * light(top) + 0.035f
        body[0] = mix(body[0], slate * 0.72f, grey * 0.85f)
        body[1] = mix(body[1], slate * 1.02f, grey * 0.85f)
        body[2] = mix(body[2], slate * 1.16f, grey * 0.85f)
        thin[0] = 0.05f * lit
        thin[1] = 0.36f * lit
        thin[2] = 0.34f * lit
        val low = 1f - smoothstep(0.04f, 0.42f, view.radians)
        if (view.light.isMoon) set(lamp, 0.86f, 0.92f, 1f) else set(lamp, 1f, mix(0.97f, 0.78f, low), mix(0.90f, 0.46f, low))
        mirror.at(0.02f, 0.5f).copyInto(far)
        bodyLight = light(body)
        thinLight = light(thin)
        farLight = light(far)
        palette = Palette(body, thin, far, lamp, mirror, lit)
    }

    private fun set(to: FloatArray, r: Float, g: Float, b: Float) {
        to[0] = r
        to[1] = g
        to[2] = b
    }

    /**
     * One color for each cell of the water as it is now; 0 where the sky is seen. Several of these can share
     * one surface and paint their own [parts] of one picture at the same time.
     */
    fun paint(out: IntArray = IntArray(columns * rows), parts: IntRange = 0 until columns): IntArray {
        for (x in parts) {
            for (y in 0 until rows) out[y * columns + x] = 0
            column(x, out)
        }
        return out
    }

    private fun column(x: Int, out: IntArray) {
        bright.fill(0f)
        green.fill(0f)
        shine.fill(0f)
        white.fill(0f)
        cover.fill(0f)
        val side = (x + 0.5f - columns / 2f) / view.focal
        val toLight = (x + 0.5f - view.lightX) / view.focal
        var highest = rows.toFloat()
        var i = 0
        while (i < looks.count && highest > 0f) {
            height = heightAt(side, i)
            val y = view.horizon + view.focal * (eye - height) / looks.z[i]
            if (y < highest) {
                lean(i)
                shade(side, toLight, i)
                gather(max(0f, y), highest)
                highest = y
            }
            i++
        }
        for (y in 0 until rows) {
            val share = cover[y]
            if (share <= 0.02f) continue
            // The crest of a wave against the sky ends in whole cells
            if (share < 0.5f && y < highest + 1f) continue
            val by = 1f / share
            out[y * columns + x] = palette.color(bright[y] * by, green[y] * by, shine[y] * by, white[y] * by, x, y)
        }
    }

    private fun gather(from: Float, to: Float) {
        var y = floor(from).toInt()
        while (y < to && y < rows) {
            val part = min(to, y + 1f) - max(from, y.toFloat())
            if (part > 0f) {
                bright[y] += brightness * part
                green[y] += leaf * part
                shine[y] += glint * part
                white[y] += froth * part
                cover[y] += part
            }
            y++
        }
    }

    // One spot of the water, kept here so that nothing is allocated for it
    private var height = 0f
    private var slopeX = 0f
    private var slopeZ = 0f
    private var froth = 0f
    private var glint = 0f
    private var brightness = 0f

    /** How much of the spot is water with light coming through it. */
    private var leaf = 0f

    /**
     * The distances that every column looks at, and what depends on nothing but the distance. A picture has
     * some hundred thousand spots and a film eighty pictures, so whatever can be known before is.
     */
    private inner class Looks {
        val z: FloatArray
        val count: Int

        /** The size of what can be told apart there. */
        val size: FloatArray

        /** How much of each sheet is seen, three to a distance. */
        val shown: FloatArray

        // What is too fine to be seen still turns the surface: Bruneton and others, "Real-time Realistic Ocean Lighting"
        val rough: FloatArray
        val fresnelPower: FloatArray
        val fresnelPart: FloatArray
        val spread: FloatArray

        val haze: FloatArray
        val lift: FloatArray

        init {
            val distances = ArrayList<Float>()
            var next = nearest
            while (next < FARTHEST_M) {
                distances += next
                next += next * (stride - 1f)
            }
            z = distances.toFloatArray()
            count = z.size
            size = FloatArray(count) { max(z[it] / view.focal, z[it] * (stride - 1f) * 0.6f) }
            shown = FloatArray(count * sheets.size)
            rough = FloatArray(count)
            for (i in 0 until count) {
                var hidden = 0f
                for (s in sheets.indices) {
                    val typical = if (s == 0) surface.peakM * 0.6f else sheets[s].size / 7f
                    val part = 1f - smoothstep(0.25f, 1.1f, size[i] / typical)
                    hidden += sheets[s].slopeVariance * (1f - part * part)
                    shown[i * sheets.size + s] = part
                }
                rough[i] = sqrt(hidden / 2f)
            }
            fresnelPower = FloatArray(count) { 5f * exp(-2.69f * rough[it]) }
            fresnelPart = FloatArray(count) { 1f + 22.7f * rough[it].pow(1.5f) }
            spread = FloatArray(count) { 0.0011f + rough[it] * rough[it] }
            haze = FloatArray(count) { 1f - exp(-z[it] / HAZE_M) }
            lift = FloatArray(count) { mix(0.45f, 1f, smoothstep(nearest, nearest * 2.6f, z[it])) }
        }
    }

    /** Finds the water at the distance [i] of the [looks]. That is all there is to know of a spot behind a wave. */
    private fun heightAt(side: Float, i: Int): Float {
        val z = looks.z[i]
        val wx = side * z
        // The sheets lie askew, so that no row of theirs lines up with a row of the picture
        var px = wx * TURN_COS + z * TURN_SIN
        var pz = -wx * TURN_SIN + z * TURN_COS
        var sum = 0f
        for (s in sheets.indices) {
            val shown = looks.shown[i * sheets.size + s]
            if (shown <= 0f) continue
            val sheet = sheets[s]
            val water = sheet.water
            sheet.place(px * sheet.perMetre, pz * sheet.perMetre) { c00, c10, c01, c11, tx, tz ->
                corners[s * 4] = c00
                corners[s * 4 + 1] = c10
                corners[s * 4 + 2] = c01
                corners[s * 4 + 3] = c11
                across[s] = tx
                along[s] = tz
                sum += between(water, SeaSurface.HEIGHT, c00, c10, c01, c11, tx, tz) * shown
                // Shorter waves ride on the water of the longer ones, and so does foam
                px += between(water, SeaSurface.FROM_X, c00, c10, c01, c11, tx, tz) * shown
                pz += between(water, SeaSurface.FROM_Z, c00, c10, c01, c11, tx, tz) * shown
            }
            if (s == 0) {
                foamX = px
                foamZ = pz
            }
        }
        return sum * looks.lift[i]
    }

    /** How steep the spot that [heightAt] has just found is, and how much foam lies on it. */
    private fun lean(i: Int) {
        var sx = 0f
        var sz = 0f
        for (s in sheets.indices) {
            val shown = looks.shown[i * sheets.size + s]
            if (shown <= 0f) continue
            val water = sheets[s].water
            val c00 = corners[s * 4]
            val c10 = corners[s * 4 + 1]
            val c01 = corners[s * 4 + 2]
            val c11 = corners[s * 4 + 3]
            sx += between(water, SeaSurface.SLOPE_X, c00, c10, c01, c11, across[s], along[s]) * shown
            sz += between(water, SeaSurface.SLOPE_Z, c00, c10, c01, c11, across[s], along[s]) * shown
        }
        slopeX = sx * TURN_COS - sz * TURN_SIN
        slopeZ = sx * TURN_SIN + sz * TURN_COS
        froth = 0f
        val sheet = sheets[0]
        if (!sheet.hasFoam || looks.shown[i * sheets.size] <= 0f) return
        froth = sheet.place(foamX * sheet.perMetre, foamZ * sheet.perMetre) { c00, c10, c01, c11, tx, tz ->
            between(sheet.water, SeaSurface.FOAM, c00, c10, c01, c11, tx, tz)
        }
        if (froth > 0f) froth = lace(froth, looks.size[i])
    }

    private fun between(water: FloatArray, field: Int, c00: Int, c10: Int, c01: Int, c11: Int, tx: Float, tz: Float): Float {
        val p = water[c00 + field] + (water[c10 + field] - water[c00 + field]) * tx
        val q = water[c01 + field] + (water[c11 + field] - water[c01 + field]) * tx
        return p + (q - p) * tz
    }

    private var foamX = 0f
    private var foamZ = 0f

    /** Fresh foam is a closed cap. As it gets older it tears into a net, and then into flecks. */
    private fun lace(amount: Float, size: Float): Float {
        val grain = LACE_M * (0.6f + 0.25f * surface.heightM.coerceAtMost(4f))
        val net = FoamNet.at(foamX / grain, foamZ / grain)
        val fine = FoamNet.at(foamX / grain * 2.7f + 0.37f, foamZ / grain * 2.7f)
        val holes = mix(net * 0.65f + fine * 0.35f, 0.5f, smoothstep(0.3f, 1.4f, size / grain))
        // Even a closed cap is not one white: it is a heap of bubbles
        return smoothstep(holes - 0.16f, holes + 0.16f, amount.pow(0.8f) * 1.25f - 0.12f) * mix(1f, 0.62f + 0.38f * (1f - fine), 0.8f)
    }

    private fun shade(side: Float, toLight: Float, i: Int) {
        val z = looks.z[i]
        // From the spot to the eye
        val vx = -side * z
        val vy = eye - height
        val length = sqrt(vx * vx + vy * vy + z * z)
        val ex = vx / length
        val ey = vy / length
        val ez = -z / length
        val normal = 1f / sqrt(1f + slopeX * slopeX + slopeZ * slopeZ)
        val nx = -slopeX * normal
        val nz = -slopeZ * normal
        val facing = (ex * nx + ey * normal + ez * nz).coerceIn(0f, 1f)
        val rough = looks.rough[i]
        val fresnel = (0.02f + 0.98f * (1f - facing).pow(looks.fresnelPower[i]) / looks.fresnelPart[i]).coerceIn(0f, 1f)

        // Where the mirrored light comes from. A slope that would mirror the water mirrors the sky over it.
        val rx = 2f * facing * nx - ex
        val ry = 2f * facing * normal - ey
        val up = abs(ry) + rough * 0.9f
        val across = 0.5f + rx * 0.35f
        val mirrored = mirror.at(up, across)
        val dim = if (ry < 0f) 0.62f else 1f

        // Light that has gone through the thin top of a wave
        val crest = smoothstep(0.16f, 0.62f, height / surface.heightM.coerceAtLeast(0.3f)) * min(1f, surface.heightM)
        val steep = smoothstep(0.05f, 0.55f, slopeZ)
        val through = crest * (0.25f + 0.75f * steep) * 0.62f
        // The deep side of a wave is seen into, and is dark
        val depth = 1f - 0.55f * smoothstep(-0.02f, 0.38f, slopeZ) * (1f - crest)
        val water = mix(bodyLight * depth, thinLight, through)
        val haze = looks.haze[i]
        // The backs of waves lie flat to the eye and hold most of the sky
        val back = 1f + 0.9f * smoothstep(0.02f, 0.30f, -slopeZ)
        brightness = 1.1f * mix(mix(water, light(mirrored) * dim, (fresnel * back).coerceAtMost(1f)), farLight, haze * 0.6f)
        leaf = through * (1f - fresnel) * (1f - haze)
        glint = if (view.light.strength > 0f && view.radians > -0.01f) glitter(toLight, ey, ez, looks.spread[i]) * fresnel(facing) else 0f
    }

    private fun fresnel(facing: Float) = 0.02f + 0.98f * (1f - facing).pow(5)

    private val lightCos = cos(max(view.radians, 0.015f))
    private val lightSin = sin(max(view.radians, 0.015f))

    /** How much of the sun or moon the spot mirrors: how near its slope is to the one that would. */
    private fun glitter(lightSide: Float, ey: Float, ez: Float, spread: Float): Float {
        // The light stands over its own column, at a distance without end
        val along = lightCos / sqrt(1f + lightSide * lightSide)
        val lx = -lightSide * along
        val lz = along
        val hx = lx
        val hy = lightSin + ey
        val hz = lz + ez
        val needX = -hx / hy
        val needZ = -hz / hy
        val dx = slopeX - needX
        val dz = slopeZ - needZ
        val chance = exp(-(dx * dx + dz * dz) / (2f * spread)) / (6.2832f * spread)
        return (chance * view.light.strength * (if (view.light.isMoon) 0.9f else 1.6f) / (4f * hy.coerceAtLeast(0.05f))).coerceAtMost(4f)
    }

    /** The sky as water sees it: from its row over the horizon, without anything small. */
    private class Mirror(sky: IntArray, columns: Int, rows: Int) {
        private val lights = FloatArray(WIDE * HIGH * 3)
        private val result = FloatArray(3)
        val brightest = FloatArray(3)

        init {
            for (j in 0 until HIGH) for (i in 0 until WIDE) {
                // Wide patches that overlap: the waves blur the sky anyway
                val y0 = (rows - 1 - (j + 1.6f) / HIGH * rows).toInt().coerceIn(0, rows - 1)
                val y1 = (rows - 1 - (j - 0.6f) / HIGH * rows).toInt().coerceIn(y0, rows - 1)
                val x0 = ((i - 0.8f) / WIDE * columns).toInt().coerceIn(0, columns - 1)
                val x1 = ((i + 1.8f) / WIDE * columns).toInt().coerceIn(x0, columns - 1)
                var n = 0
                val at = (j * WIDE + i) * 3
                for (y in y0..y1) for (x in x0..x1) {
                    val c = sky[y * columns + x]
                    lights[at] += (c ushr 16 and 0xFF) / 255f
                    lights[at + 1] += (c ushr 8 and 0xFF) / 255f
                    lights[at + 2] += (c and 0xFF) / 255f
                    n++
                }
                for (k in 0..2) lights[at + k] /= n.toFloat()
                if (lights[at] + lights[at + 1] + lights[at + 2] > brightest.sum()) for (k in 0..2) brightest[k] = lights[at + k]
            }
        }

        /** The light from [up], the sine of its height, and [across], 0 to 1. */
        fun at(up: Float, across: Float): FloatArray {
            val v = ((up / SEEN_UP).coerceIn(0f, 1f) * (HIGH - 1)).coerceAtMost(HIGH - 1.001f)
            val u = (across.coerceIn(0f, 1f) * (WIDE - 1)).coerceAtMost(WIDE - 1.001f)
            val j = v.toInt()
            val i = u.toInt()
            val tv = v - j
            val tu = u - i
            for (k in 0..2) {
                val low = mix(lights[(j * WIDE + i) * 3 + k], lights[(j * WIDE + i + 1) * 3 + k], tu)
                val high = mix(lights[((j + 1) * WIDE + i) * 3 + k], lights[((j + 1) * WIDE + i + 1) * 3 + k], tu)
                result[k] = mix(low, high, tv)
            }
            return result
        }

        private companion object {
            const val WIDE = 8
            const val HIGH = 8

            /** The sine up to which the picture of the sky is spread. */
            const val SEEN_UP = 0.8f
        }
    }

    /** The tones of a sea. */
    private class Palette(body: FloatArray, thin: FloatArray, far: FloatArray, lamp: FloatArray, mirror: Mirror, lit: Float) {
        private val tones = IntArray(TONES)
        private val lights = FloatArray(TONES)
        private val green = pack(thin[0] * 0.8f + body[0] * 0.4f, thin[1] * 0.8f + body[1] * 0.4f, thin[2] * 0.8f + body[2] * 0.4f)
        private val foam: Int
        private val foamShade: Int
        private val glow: Int
        private val glowSoft: Int

        init {
            val end = FloatArray(3) { max(far[it], mirror.brightest[it]) }
            val middle = mirror.at(0.35f, 0.3f).copyOf()
            for (i in 0 until TONES) {
                val t = i / (TONES - 1f)
                val c = FloatArray(3) {
                    val half = mix(body[it], middle[it], 0.62f)
                    when {
                        t < 0.4f -> mix(body[it] * 0.52f, body[it] * 1.25f, t / 0.4f)
                        t < 0.7f -> mix(body[it] * 1.25f, half, (t - 0.4f) / 0.3f)
                        else -> mix(half, end[it], (t - 0.7f) / 0.3f)
                    }
                }
                tones[i] = pack(c[0], c[1], c[2])
                lights[i] = light(c)
            }
            // Foam is white in the light of the hour, and in its own shade nearly the color of the sky
            val sun = FloatArray(3) { mix(end[it], 1f, mix(0.18f, 0.72f, lit)) }
            foam = pack(sun[0], sun[1], sun[2])
            foamShade = pack(mix(end[0], sun[0], 0.35f), mix(end[1], sun[1], 0.4f), mix(end[2], sun[2], 0.45f))
            glow = pack(lamp[0], lamp[1], lamp[2])
            glowSoft = pack(mix(end[0], lamp[0], 0.55f), mix(end[1], lamp[1], 0.55f), mix(end[2], lamp[2], 0.55f))
        }

        fun color(light: Float, leaf: Float, shine: Float, white: Float, x: Int, y: Int): Int {
            val grain = bayer8(x, y)
            if (white > 0.10f + 0.62f * grain) return if (white > 0.62f + 0.3f * grain) foam else foamShade
            if (shine > 0.16f + 0.7f * grain) return if (shine > 0.75f + 0.9f * grain) glow else glowSoft
            if (leaf > 0.14f + 0.55f * grain) return green
            var i = 0
            while (i < TONES - 2 && light > lights[i + 1]) i++
            val t = (light - lights[i]) / (lights[i + 1] - lights[i]).coerceAtLeast(0.004f)
            return if (t > 0.15f + 0.7f * grain) tones[i + 1] else tones[i]
        }

        private fun pack(r: Float, g: Float, b: Float): Int {
            fun channel(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        }

        private companion object {
            const val TONES = 7
        }
    }

    private companion object {
        fun light(c: FloatArray) = 0.30f * c[0] + 0.59f * c[1] + 0.11f * c[2]

        /** The eye is on a small boat or a pier, and higher when the waves are. */
        const val EYE_M = 1.6f
        const val EYE_PER_HEIGHT = 0.18f
        const val FARTHEST_M = 4000f
        const val HAZE_M = 700f
        const val LACE_M = 1.1f
        const val TURN_COS = 0.927f
        const val TURN_SIN = 0.375f
    }
}

/** A net of bubbles, the same again after every whole number: 0 on its threads and 1 in the middle of its holes. */
internal object FoamNet {
    private const val SIZE = 128
    private const val HOLES = 8
    private val net = FloatArray(SIZE * SIZE)

    init {
        val random = SeaRandom(7)
        val px = FloatArray(HOLES * HOLES) { random.next() }
        val py = FloatArray(HOLES * HOLES) { random.next() }
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            val u = (x + 0.5f) / SIZE * HOLES
            val v = (y + 0.5f) / SIZE * HOLES
            var first = 9f
            var second = 9f
            for (j in -1..1) for (i in -1..1) {
                val cx = floor(u).toInt() + i
                val cy = floor(v).toInt() + j
                val k = Math.floorMod(cy, HOLES) * HOLES + Math.floorMod(cx, HOLES)
                val dx = cx + px[k] - u
                val dy = cy + py[k] - v
                val d = sqrt(dx * dx + dy * dy)
                if (d < first) {
                    second = first
                    first = d
                } else if (d < second) {
                    second = d
                }
            }
            net[y * SIZE + x] = ((second - first) * 1.7f).coerceIn(0f, 1f)
        }
    }

    /** One hole is about one unit wide. */
    fun at(x: Float, y: Float): Float {
        val i = (floor(x * SIZE / HOLES)).toInt() and SIZE - 1
        val j = (floor(y * SIZE / HOLES)).toInt() and SIZE - 1
        return net[j * SIZE + i]
    }
}
