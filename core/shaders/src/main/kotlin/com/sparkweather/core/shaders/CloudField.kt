package com.sparkweather.core.shaders

import com.sparkweather.core.shaders.SkyMath.mix
import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The clouds of the sky shader at one moment, worked out here as the shader does (`sampleCloudDens`
 * in `PixelWeatherSkyShader.kt`): the same noise, in the same single precision. Lightning needs to
 * know them before it strikes, to send its light through them once and not for every pixel.
 *
 * Change the shader's clouds and this must follow.
 */
internal class CloudField(
    private val aspect: Float,
    /** [SkyFlow.clouds] at the moment asked about. */
    private val flow: Float,
    cover: Float,
    private val discX: Float,
    private val discY: Float,
    discLight: Float,
    storm: Float
) {
    private val threshold = mix(0.73f, 0.28f, cover)
    private val breakDepth = discLight * (1f - 0.30f * storm) * 0.26f

    /**
     * How much cloud there is at a place, given in fractions of the sky. Up to 1 it is what the
     * shader's density rises through; beyond, where the picture is simply closed, it goes on
     * growing with the cloud's own shape: the billows of a bank that looks flat until it is lit.
     */
    fun thickness(u: Float, v: Float): Float {
        val yWarp = mix(1.02f, 1.60f, v.coerceIn(0f, 1f))
        val cx = u * aspect * 2.35f
        val cy = v * yWarp * 2.55f
        val base = fbm3(cx * 0.86f - flow, cy * 1.04f)
        val detail = noise2(cx * 3.05f - flow * 2.1f + base * 1.15f, cy * 3.05f - base * 0.55f)
        val shape = base * 0.74f + detail * 0.30f
        val vertical = smoothstep(1.02f, 0.16f, v) * smoothstep(-0.08f, 0.08f, v)
        val breakDist = hypot((u - discX) * aspect * 1.12f, (v - discY) * 1.48f)
        val hole = smoothstep(0.28f, 0.04f, breakDist) * breakDepth
        return ((shape - hole - (threshold - 0.13f)) / 0.37f).coerceAtLeast(0f) * (0.5f + 0.5f * vertical)
    }

    companion object {
        fun fbm3(x: Float, y: Float): Float =
            0.54f * noise2(x, y) +
                0.30f * noise2(x * 2.07f + 19.7f, y * 2.07f + 37.3f) +
                0.16f * noise2(x * 4.19f + 39.4f, y * 4.19f + 74.6f)

        fun noise2(x: Float, y: Float): Float {
            val ix = floor(x)
            val iy = floor(y)
            val fx = x - ix
            val fy = y - iy
            val ux = fx * fx * (3f - 2f * fx)
            val uy = fy * fy * (3f - 2f * fy)
            val a = hash21(ix, iy)
            val b = hash21(ix + 1f, iy)
            val c = hash21(ix, iy + 1f)
            val d = hash21(ix + 1f, iy + 1f)
            return mix(mix(a, b, ux), mix(c, d, ux), uy)
        }

        fun hash21(px: Float, py: Float): Float {
            var x = fract(px * 123.34f)
            var y = fract(py * 456.21f)
            val d = x * (x + 45.32f) + y * (y + 45.32f)
            x += d
            y += d
            return fract(x * y)
        }

        private fun fract(v: Float) = v - floor(v)
    }
}
