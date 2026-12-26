package com.sparkweather.core.shaders

import com.sparkweather.core.shaders.SkyMath.mix
import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Moon of [PIXEL_MOON_3D_AGSL], worked out without a GPU for widgets: the same maria, craters, light
 * and ten tones. Change the shader's Moon and this must follow.
 */
object StillMoon {
    /** Radius of the disc as a share of the picture's side. The halo needs the rest. */
    const val RADIUS_WITH_HALO = 0.43f
    const val RADIUS_ALONE = 0.5f

    /**
     * [side] x [side] ARGB cells, clear outside the disc and its halo.
     *
     * @param phase 0 = new, 0.25 = first quarter, 0.5 = full, 0.75 = last quarter.
     * @param rollRad counter-clockwise lean of lunar north from straight up.
     * @param isAlone nothing beside it says that this is the Moon, so the dark side of a thin crescent gets more light from the Earth.
     */
    fun paint(side: Int, phase: Float, rollRad: Float, hasHalo: Boolean, isAlone: Boolean = false): IntArray =
        Painter(side, phase * 2f * PI.toFloat(), rollRad, hasHalo, isAlone).paint()

    private class Painter(private val side: Int, angle: Float, roll: Float, hasHalo: Boolean, isAlone: Boolean) {
        private val radius = floor(side * if (hasHalo) RADIUS_WITH_HALO else RADIUS_ALONE).coerceAtLeast(1f)

        /** On a cell corner, so that the outline is the same on both sides. */
        private val centre = floor(side * 0.5f)
        private val sr = sin(roll)
        private val cr = cos(roll)
        private val lightX = sin(angle)
        private val lightZ = -cos(angle)
        private val litFraction = 0.5f + 0.5f * lightZ
        private val surge = litFraction.let { it * it * it * it }.let { 1f + 0.14f * it * it }
        private val earthshine = (0.17f - 0.07f * litFraction) * if (isAlone) 1f + 1.1f * (1f - litFraction).let { it * it } else 1f
        private val halo = if (hasHalo) 0.10f + 0.70f * litFraction else 0f

        fun paint(): IntArray = IntArray(side * side) { cell(it % side, it / side) }

        private fun cell(x: Int, y: Int): Int {
            val px = (x + 0.5f - centre) / radius
            val py = -(y + 0.5f - centre) / radius
            val r2 = px * px + py * py
            if (r2 > 1f) return haloAt(px, py, r2, x, y)

            val mu = sqrt(1f - r2)
            // Into the frame of the Moon: +X its east, +Y its north, +Z the middle of the near side
            val rx = cr * px + sr * py
            val ry = -sr * px + cr * py
            val lon = atan2(rx, mu)
            val lat = asin(ry.coerceIn(-1f, 1f))
            val cosLat = sqrt((1f - ry * ry).coerceAtLeast(0.002f))
            val tx = lon * cosLat
            val grain = noise2(tx * 11f + 40f, lat * 11f + 40f)
            val wx = lon + 0.034f * sin(lat * 15f + 0.6f)
            val wy = lat + 0.026f * sin(lon * 12f + 1.3f)

            var field = 0f
            for (i in MARIA.indices step 4) {
                val ax = wx * MARIA[i] + MARIA[i + 1]
                val ay = wy * MARIA[i + 2] + MARIA[i + 3]
                field += (1.4f - ax * ax - ay * ay).coerceAtLeast(0f)
            }
            val fray = sin(tx * 33f + grain * 5f) * sin(lat * 29f - grain * 4f)
            var mare = smoothstep(0.26f, 0.72f, field + (grain - 0.5f) * 0.75f + fray * 0.13f)
            val ix = wx * 2.795f + 0.878f
            val iy = wy * 3.581f - 2.125f
            val rim = (1f - abs(ix * ix + iy * iy - 1.22f) * 3.2f).coerceAtLeast(0f) * (ix * 1.8f - 0.2f).coerceIn(0f, 1f)
            mare *= 1f - 0.85f * rim

            val albedo = mix(0.72f, 0.38f, mare) + (grain - 0.5f) * 0.18f + fray * 0.03f + rim * 0.12f + ejecta(lon, lat, grain)

            val facing = rx * lightX + mu * lightZ
            var mu0 = facing
            if (facing > -0.15f) {
                val east = (mu * lightX - rx * lightZ) / cosLat
                val north = -ry * facing / cosLat
                val relief = crater(lon, lat, 5.5f, 0f, east, north) + 0.8f * crater(lon, lat, 12f, 9f, east, north)
                mu0 += relief * (0.36f - 0.22f * mare) * (mu * 1.9f).coerceIn(0.15f, 1f)
            }
            mu0 = mu0.coerceIn(0f, 1f)
            var lit = mu0 * (1.30f / (mu0 + mu + 0.10f) + 0.36f) * surge
            lit = lit.coerceAtMost(1.12f) * smoothstep(-0.02f, 0.10f, facing + mu0 * 0.5f)
            val light = albedo * (lit + earthshine * (0.65f + 0.35f * mu))
            return TONES[floor(light.coerceIn(0f, 0.9999f) * 9f + bayer8(x, y)).toInt().coerceIn(0, 9)]
        }

        private fun haloAt(px: Float, py: Float, r2: Float, x: Int, y: Int): Int {
            if (halo < 0.001f || r2 > 1.3456f) return 0
            val r = sqrt(r2)
            val fall = (1.16f - r) * 6.25f
            val towards = (px * lightX * cr + py * lightX * sr) / r
            val step = floor(fall * fall * (0.55f + 0.75f * towards).coerceIn(0f, 1f) * halo * 5f + bayer8(x, y))
            val alpha = (step * 0.11f).coerceIn(0f, 1f)
            return ((alpha * 255f).toInt() shl 24) or 0x9EBDE0
        }

        /** Tycho, Copernicus, Kepler and Aristarchus, with the rays of the first two. */
        private fun ejecta(lon: Float, lat: Float, grain: Float): Float {
            var sum = 0f
            for (i in RAYED.indices step 5) {
                val kx = lon * RAYED[i] + RAYED[i + 1]
                val ky = lat + RAYED[i + 2]
                val splat = (1f - (kx * kx + ky * ky) * RAYED[i + 3]).coerceAtLeast(0f)
                sum += splat * splat * splat * splat * RAYED[i + 4]
            }
            val cx = lon * 0.985f + 0.344f
            val cy = lat - 0.175f
            val tx = lon * 0.731f + 0.140f
            val ty = lat + 0.750f
            val ofCopernicus = cx * cx + cy * cy < 0.075f
            val d2 = if (ofCopernicus) (cx * cx + cy * cy) * 13.3f else (tx * tx + ty * ty) * 1.05f
            if (d2 < 1f) {
                val angle = if (ofCopernicus) atan2(cy, cx) else atan2(ty, tx)
                val spoke = sin(angle * 8f + 2f * sin(angle * 3f + 0.9f) + 2.4f)
                val reach = 1f - sqrt(d2)
                sum += smoothstep(0.92f - 0.55f * reach, 1f, spoke) * reach * (0.10f + 0.40f * grain)
            }
            return sum
        }

        private fun crater(lon: Float, lat: Float, freq: Float, seed: Float, east: Float, north: Float): Float {
            val y = lat * freq
            val row = floor(y)
            val x = lon * freq * cos((row + 0.5f) / freq) + row * 0.618f
            val column = floor(x)
            val at = column * 12.99f + row * 78.23f + seed
            val hx = hash(at)
            val hy = hash(at + 1.7f)
            val hz = hash(at + 3.9f)
            val size = 0.11f + 0.25f * hz * hz
            val qx = x - column - 0.5f - (hx - 0.5f) * (1f - 2.8f * size)
            val qy = y - row - 0.5f - (hy - 0.5f) * (1f - 2.8f * size)
            val d = sqrt(qx * qx + qy * qy)
            val t = d / size
            val slope = if (t < 1f) t else ((t - 1.6f) * 0.9f).coerceAtMost(0f)
            return -slope * (qx * east + qy * north) / d.coerceAtLeast(0.001f)
        }

        private fun noise2(x: Float, y: Float): Float {
            val ix = floor(x)
            val iy = floor(y)
            val fx = (x - ix).let { it * it * (3f - 2f * it) }
            val fy = (y - iy).let { it * it * (3f - 2f * it) }
            val at = ix + iy * 57f
            return mix(mix(hash(at), hash(at + 1f), fx), mix(hash(at + 57f), hash(at + 58f), fx), fy)
        }

        private fun hash(v: Float): Float = (sin(v) * 4375.85f).let { it - floor(it) }
    }

    /** The twelve ellipses of the shader: scale and shift along, scale and shift across. */
    private val MARIA = floatArrayOf(
        3.370f, 3.176f, 2.387f, -1.000f, 3.016f, 2.263f, 4.093f, -0.214f, 2.795f, 0.878f, 3.581f, -2.125f,
        4.775f, -1.500f, 5.209f, -2.455f, 3.820f, -2.067f, 4.982f, -0.696f, 6.031f, -6.211f, 7.639f, -2.267f,
        6.031f, -5.368f, 4.584f, 0.480f, 8.185f, -5.000f, 8.815f, 2.308f, 5.209f, 1.455f, 5.730f, 2.000f,
        7.639f, 5.200f, 8.185f, 3.429f, 1.364f, 0.143f, 11.459f, -11.400f, 4.775f, 2.083f, 5.730f, 0.400f
    )

    /** Scale and shift along, shift across, sharpness and brightness. */
    private val RAYED = floatArrayOf(
        0.731f, 0.140f, 0.750f, 70f, 0.42f,
        0.985f, 0.344f, -0.175f, 80f, 0.44f,
        0.990f, 0.657f, -0.140f, 130f, 0.40f,
        0.914f, 0.749f, -0.419f, 150f, 0.56f
    )

    private val TONES = intArrayOf(
        0xFF0A1019.toInt(), 0xFF16212F.toInt(), 0xFF253242.toInt(), 0xFF384453.toInt(), 0xFF4E5864.toInt(),
        0xFF68707A.toInt(), 0xFF878D94.toInt(), 0xFFABB0B5.toInt(), 0xFFD1D6DB.toInt(), 0xFFF4F8FD.toInt()
    )
}
