package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SkyMath.mix
import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a sky is fitted into a still picture. Sizes are in cells of the pixel grid.
 *
 * @param skyRows how high the whole sky is; the picture shows its top.
 * @param unit size of a cell in [FALL_UNIT_PX], which rain and snow are measured in.
 * @param discX where the sun or moon stands, as a share of the width. Null leaves it at its own place.
 * @param discY the same down the sky, as a share of [skyRows].
 * @param hasDisc false leaves the sun or moon out and only its light behind the edge.
 * @param seed other clouds and other stars for another place.
 * @param ceiling the brightest the sky gets behind text, 0 to 1; only the sun and moon go above it.
 */
class StillSkyView(
    val columns: Int,
    val rows: Int,
    val skyRows: Int = rows,
    val unit: Float = 1f,
    val discX: Float? = null,
    val discY: Float? = null,
    val discScale: Float = 1f,
    val hasDisc: Boolean = true,
    val seed: Int = 0,
    val ceiling: Float = 1f
)

/**
 * One moment of the weather sky, worked out without a GPU: for widgets, which are pictures that another
 * app shows. The same light, clouds, tones and dithering as `PixelWeatherSkyShader.kt`, with rain and
 * snow as in the city list's cards. Change the shader's sky and this must follow.
 */
object StillSky {
    /**
     * One opaque ARGB color for each cell. With [calm], a list of as many cells, that one gets the same
     * sky without stars, rain and snow: the ground for text, which they would make hard to read.
     */
    fun paint(scene: WeatherSceneState, view: StillSkyView, calm: IntArray? = null): IntArray {
        val frame = SkyFrame().apply { set(scene) }
        view.discX?.let { frame.discX = it }
        view.discY?.let { frame.discY = it }
        if (view.ceiling < 1f && scene.condition == WeatherCondition.CLEAR_DAY) frame.greyUnderClouds()
        return Painter(frame, view, calm).paint()
    }

    /**
     * Under a closed sky the day's tones are blue, and the white of the clouds in front makes it grey.
     * With the light held down for text there is no white, so the tones themselves turn grey.
     */
    private fun SkyFrame.greyUnderClouds() {
        val closed = smoothstep(0.62f, 0.9f, cloudCover) * MOST_GREY
        for (i in 0 until SkyRamp.SIZE) {
            ramp[i] = mix(ramp[i], SkyRamp.tone(SkyRamp.SNOW, i, 0f), closed)
        }
    }

    private const val MOST_GREY = 0.8f

    private class Painter(private val f: SkyFrame, private val view: StillSkyView, private val calm: IntArray?) {
        private val columns = view.columns
        private val skyRows = view.skyRows.coerceAtLeast(1)
        private val aspect = columns / skyRows.toFloat()
        private val isDay = smoothstep(-6f, 16f, f.solarElevationDeg)
        private val storm = SkyDisc.storminess(f.storm, f.precip, f.cloudCover, f.snow)
        private val clear = f.clarity.coerceIn(0f, 1f)
        private val lowSun = if (f.discIsSun) smoothstep(0.24f, 0.42f, f.discY) else 0f

        /** Minutes of drifting clouds, for places to be anywhere in. */
        private val time = CloudField.hash21((view.seed and 0xFFF).toFloat(), (view.seed ushr 12 and 0xFFF).toFloat()) * 900f
        private val flow = time * (0.025f + 0.048f * f.wind)
        private val clouds = CloudField(aspect, flow, f.cloudCover, f.discX, f.discY, f.discLight, f.storm)
        private val stars = if (isDay < 1f) StarField(columns, skyRows, StarField.SEED + view.seed).map else null

        // One place's figures, kept here so that nothing is allocated for a cell
        private var density = 0f

        fun paint(): IntArray {
            val out = IntArray(columns * view.rows)
            for (y in 0 until view.rows) for (x in 0 until columns) out[y * columns + x] = cell(x, y)
            return out
        }

        private fun cell(x: Int, y: Int): Int {
            val u = (x + 0.5f) / columns
            val v = (y + 0.5f) / skyRows
            val dx = (u - f.discX) * aspect / view.discScale
            val dy = (v - f.discY) / view.discScale
            val dist = hypot(dx, dy)
            val sky = capped(light(u, v, dist).coerceIn(0f, 0.9999f))

            var color = tone(sky, x, y, plain = 0f)
            if (view.hasDisc && f.discShown > 0f && dist < 0.056f) color = disc(color, sky, dx, dy, dist, x, y)
            calm?.set(y * columns + x, color)
            color = star(color, x, y, v, dist)
            return fall(color, x, y)
        }

        /** Keeps the light under the ceiling without cutting it off: clouds stay clouds. */
        private fun capped(light: Float): Float {
            val top = view.ceiling
            if (top >= 1f) return light
            val knee = top * 0.6f
            if (light <= knee) return light
            return knee + (top - knee) * (1f - exp(-(light - knee) / (top - knee)))
        }

        private fun light(u: Float, v: Float, dist: Float): Float {
            var sky = mix(f.glowTop, f.glowBottom, v.coerceIn(0f, 1f).pow(f.glowCurve))
            sky = mix(sky, mix(0.02f, 0.46f, (v * 1.15f).coerceIn(0f, 1f).pow(0.95f)), clear)
            val halo = f.discLight * exp(-dist * dist * mix(mix(11.5f, 26f, clear), 19f, lowSun)) *
                mix(mix(0.46f, 0.56f, storm), 0.27f, lowSun)
            sky += halo * (1f - f.snow * 0.35f)

            density = clouds.thickness(u, v).let { smoothUnit(it) }
            if (density > 0.005f) {
                val yWarp = mix(1.02f, 1.60f, v.coerceIn(0f, 1f))
                val cx = u * aspect * 2.35f
                val cy = v * yWarp * 2.55f
                val lx = f.discX - u
                val ly = f.discY - v
                val length = hypot(lx, ly).coerceAtLeast(0.001f)
                val stepX = lx / length * aspect * 1.3f
                val stepY = ly / length * 1.3f
                val d1 = coarse(cx + stepX * 0.14f, cy + stepY * 0.14f, isFine = true)
                val d2 = coarse(cx + stepX * 0.32f, cy + stepY * 0.32f, isFine = false)
                val beer = exp(-(density * 1.05f + d1 * 1.45f + d2 * 1.10f) * 1.95f)
                val powder = 1f - exp(-density * 3.8f)
                // Under a closed sky the hidden light reaches the clouds on all of a wide picture
                val cos = (1f - dist * mix(0.75f, 1.85f, f.discShown)).coerceIn(-1f, 1f)
                val hg = (1f - 0.4624f) / (12.566f * (1.4624f - 1.36f * cos).coerceAtLeast(0.08f).pow(1.5f))
                val direct = beer * (0.52f + 0.72f * powder) * (0.45f + (hg * 0.95f).coerceIn(0f, 1.35f))
                val lining = f.discLight * exp(-dist * mix(1.1f, 3.2f, f.discShown)) * (1f - density * 0.58f) * (0.45f + 0.55f * beer)
                val ambient = (mix(0.11f, 0.36f, isDay * (1f - storm * 0.68f)) + (1f - f.discShown) * 0.26f * (1f - d1)) *
                    (1f - density * 0.38f)
                var cloud = (ambient + direct * 0.68f + lining * 0.48f).coerceIn(0.04f, 1f)
                cloud = mix(cloud, 0.68f + 0.22f * beer, f.fog * 0.45f)
                sky = mix(sky, cloud, density * (0.94f - 0.14f * smoothstep(0.68f, 1f, v)))
            }
            return sky * mix(1f, mix(0.64f, 0.92f, clear), smoothstep(0.56f, 1f, v))
        }

        /** [CloudField.thickness] as the shader's density. */
        private fun smoothUnit(thickness: Float): Float {
            val t = thickness.coerceAtMost(1f)
            return t * t * (3f - 2f * t)
        }

        private fun coarse(cx: Float, cy: Float, isFine: Boolean): Float {
            val x = cx * 0.86f - flow
            val y = cy * 1.04f
            val shape = 0.96f * if (isFine) {
                0.65f * CloudField.noise2(x, y) + 0.35f * CloudField.noise2(x * 2.13f + 11.3f, y * 2.13f + 27.1f)
            } else {
                CloudField.noise2(x, y)
            }
            val threshold = mix(0.73f, 0.28f, f.cloudCover)
            return smoothstep(threshold - 0.12f, threshold + 0.26f, shape)
        }

        private fun tone(light: Float, x: Int, y: Int, plain: Float): Int {
            val band = floor(light.coerceIn(0f, 0.9999f) * 5f + bayer8(x, y)).toInt().coerceIn(0, 5) * 3
            fun channel(i: Int) = mix(f.ramp[band + i], f.plainRamp[band + i], plain)
            return opaque(channel(0), channel(1), channel(2))
        }

        private fun disc(below: Int, sky: Float, dx: Float, dy: Float, dist: Float, x: Int, y: Int): Int {
            if (bayer8(x, y) > f.discShown - 0.0001f) return below
            val mask = f.discLight * smoothstep(0.056f, 0.048f, dist)
            if (mask <= 0.01f) return below
            var light = 0.98f
            var lit = 1f
            if (!f.discIsSun) {
                val mx = dx * 18.6f
                val my = -dy * 18.6f
                val mz = sqrt((1f - mx * mx - my * my).coerceAtLeast(0f))
                val wx = mx + 0.035f * sin(my * 17f + 0.6f)
                val wy = my + 0.035f * sin(mx * 17f + 1.3f)
                fun lobe(cx: Float, cy: Float, kx: Float, ky: Float): Float {
                    val ex = (wx - cx) * kx
                    val ey = (wy - cy) * ky
                    return ex * ex + ey * ey
                }
                val sx = (wx + 0.75f * wy - 0.61f) * 5f
                val sy = (wy - 0.28f) * 2.9f
                val nearest = minOf(
                    minOf(lobe(-0.68f, 0.24f, 4.4f, 2.6f), lobe(-0.25f, 0.55f, 3.4f, 4f)),
                    minOf(lobe(0.82f, 0.29f, 10f, 7.5f), lobe(-0.40f, -0.34f, 3.7f, 5.2f)),
                    sx * sx + sy * sy
                )
                val mare = smoothstep(1.35f, 0.65f, nearest)
                val angle = f.moonPhase * 6.2831853f
                lit = smoothstep(-0.04f, 0.22f, mx * sin(angle) - mz * kotlin.math.cos(angle))
                light = mix(sky * (0.80f - 0.16f * mare), 0.98f - 0.30f * mare, lit)
            }
            return blend(below, tone(light, x, y, if (clear > 0.001f) lit else 0f), mask * (1f - density * 0.25f))
        }

        private fun star(below: Int, x: Int, y: Int, v: Float, dist: Float): Int {
            val star = stars?.get(y.coerceAtMost(skyRows - 1) * columns + x) ?: return below
            val level = (star ushr 16 and 0xFF) / 255f
            if (level <= 0.01f) return below
            val seen = (1f - isDay) * smoothstep(0.55f, 0.08f, density) *
                smoothstep(mix(0.08f, 0.10f, clear), mix(0.18f, 0.20f, clear), dist)
            if (seen <= 0.04f) return below
            val high = smoothstep(mix(0.62f, 0.86f, clear), mix(0.05f, 0.42f, clear), v)
            val appears = (star and 0xFF) / 255f
            val out = if (appears < 0.002f) 1f else ((clear - appears) * 7f).coerceIn(0f, 1f)
            val tint = (star ushr 8 and 0xFF) / 255f * 17f % 1f
            val color = when {
                tint < 0.18f -> 0xFFB8D1FF.toInt()
                tint < 0.65f -> 0xFFDBF0FF.toInt()
                tint < 0.93f -> 0xFFFFF5DB.toInt()
                else -> 0xFFFFDBB8.toInt()
            }
            return blend(below, color, (level * out * seen * high * 0.94f).coerceIn(0f, 0.96f))
        }

        private fun fall(below: Int, x: Int, y: Int): Int {
            if (f.precip <= 0.04f) return below
            val px = x * view.unit
            val py = y * view.unit
            if (!f.isSnowing) {
                val far = streak(px, py, 15f, 62f, 0.18f, 0.34f, seed = 1f)
                val near = streak(px, py, 21f, 84f, 0.22f, 0.40f, seed = 2f)
                return blend(below, RAIN, (far * 0.38f + near * 0.66f).coerceIn(0f, 0.66f))
            }
            var hit = 0f
            for (i in 0 until 3) {
                val layer = i + 1f
                val size = mix(14f, 30f, i * 0.5f)
                val sx = px + sin(time * (0.28f + layer * 0.12f) + py * 0.008f + layer * 2.1f) * 8f * layer
                val sy = py - time * (18f + 12f * layer)
                val ix = floor(sx / size)
                val iy = floor(sy / size)
                if (CloudField.hash21(ix + layer * 17.3f, iy + layer * 17.3f) >= 0.24f * f.precip) continue
                val cx = 0.25f + 0.5f * CloudField.hash21(ix * 2.1f, iy * 2.1f)
                val cy = 0.25f + 0.5f * CloudField.hash21(ix * 3.7f, iy * 3.7f)
                val radius = maxOf(if (i == 2) 0.08f else 0.07f, 1.19f * view.unit / size)
                if (hypot(sx / size - ix - cx, sy / size - iy - cy) <= radius) hit = maxOf(hit, 0.55f + 0.22f * i)
            }
            return if (hit > 0f) blend(below, FLAKE, hit.coerceAtMost(0.94f)) else below
        }

        /** One cell wide, a faint tail over a bright tip. */
        private fun streak(px: Float, py: Float, wide: Float, high: Float, shortest: Float, longest: Float, seed: Float): Float {
            val column = floor(px / wide)
            val chance = CloudField.hash21(column, seed + 3.1f)
            val y = py + chance * 17.31f % 1f * high * 6f
            val row = floor(y / high)
            val r = CloudField.hash21(column + seed * 7.3f, row + 13.1f)
            if (r > 0.08f + 0.42f * f.precip) return 0f
            val target = 0.14f + 0.72f * CloudField.hash21(column * 1.9f + seed, row * 1.9f + 11.3f)
            if (kotlin.math.abs(target * wide - (px - column * wide)) > 0.5f * view.unit) return 0f
            val share = mix(shortest, longest, CloudField.hash21(column * 3.1f + seed, row * 3.1f + 5.7f))
            val end = (1f - share) * CloudField.hash21(column * 4.7f + seed, row * 4.7f + 9.3f) + share
            val back = end * high - (y - row * high)
            val length = share * high
            if (back < 0f || back > length) return 0f
            val bright = 0.50f + 0.50f * CloudField.hash21(column * 5.3f + seed, row * 5.3f + 2.1f)
            return bright * (0.10f + 0.90f * (1f - back / length).pow(1.4f))
        }
    }

    private const val RAIN = 0xFFDBEDFA.toInt()
    private const val FLAKE = 0xFFF5FAFF.toInt()
}

/** The 8x8 Bayer matrix of the shaders, 0 to 1. */
fun bayer8(x: Int, y: Int): Float = Bayer8[(y and 7) * 8 + (x and 7)]

private val Bayer8 = FloatArray(64) { i ->
    fun two(x: Int, y: Int): Float = ((x and 1) * 0.5f + (y and 1) * 0.75f) % 1f
    val x = i and 7
    val y = i shr 3
    two(x, y) + 0.25f * two(x shr 1, y shr 1) + 0.0625f * two(x shr 2, y shr 2)
}

private fun opaque(r: Float, g: Float, b: Float): Int {
    fun channel(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

private fun blend(below: Int, over: Int, amount: Float): Int {
    if (amount <= 0f) return below
    fun channel(shift: Int): Int {
        val from = below ushr shift and 0xFF
        return (from + ((over ushr shift and 0xFF) - from) * amount + 0.5f).toInt()
    }
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}
