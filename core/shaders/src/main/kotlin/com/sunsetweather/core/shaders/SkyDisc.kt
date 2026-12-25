package com.sunsetweather.core.shaders

import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherSceneState
import com.sunsetweather.core.shaders.SkyMath.mix
import com.sunsetweather.core.shaders.SkyMath.smoothstep

/**
 * The sun or moon of the weather sky, and where it is. The one place that decides this: the sky
 * shader is given the result, and the header can read it to keep text clear of the disc.
 *
 * [x] is a fraction of the window's width; [y] and [RADIUS] are fractions of its height. [light]
 * fades the disc and its glow, and is 0 between sunset and moonrise. The sun and the moon trade
 * places only there, so nothing ever jumps.
 */
class SkyDisc private constructor(
    val x: Float,
    val y: Float,
    val light: Float,
    val isSun: Boolean,
    /** False when the sky is too overcast for a disc, as in the shader. */
    val isShown: Boolean
) {
    companion object {
        /** The moon never moves. */
        const val MOON_X = 0.76f
        const val MOON_Y = 0.185f

        /** A low sun: under the header's text, to the right, just above the first card. */
        const val LOW_SUN_X = 0.80f
        const val LOW_SUN_Y = 0.48f

        const val RADIUS = 0.056f

        /** Sunrise and sunset, in degrees: the sun is gone, and the moon starts to show. */
        private const val HORIZON = -0.8f

        /** How much of the moon shows in the last and first light of a night. */
        private const val PALE_MOON = 0.4f

        fun of(scene: WeatherSceneState): SkyDisc {
            val elevation = scene.solarElevationDeg
            val snow = if (scene.condition.isSnow) 1f else 0f
            val storm = ((if (scene.condition.isStorm) 0.95f else 0f) +
                scene.precipIntensity * 0.72f * scene.cloudCover * (1f - snow)).coerceIn(0f, 1f)
            // Under a closed sky there is no disc, only the place the clouds are lit from
            val isShown = scene.cloudCover < 0.62f && scene.precipIntensity < 0.12f && storm < 0.35f && snow == 0f
            val open = 1f - smoothstep(0.55f, 0.85f, scene.cloudCover)

            // A forecast can call it night a little before or after the horizon is crossed. Then it
            // is night here too, and the moon is where it always is.
            val isNight = scene.condition == WeatherCondition.CLEAR_NIGHT ||
                scene.condition == WeatherCondition.PARTLY_CLOUDY_NIGHT
            if (isNight || elevation <= HORIZON) {
                val risen = 1f - smoothstep(-5f, HORIZON, elevation)
                val light = if (isNight) mix(PALE_MOON, 1f, risen) else risen
                return SkyDisc(MOON_X, MOON_Y, maxOf(light, 1f - open), isSun = false, isShown)
            }

            // High by day, at the moon's place in fog, rain and storms
            val asDay = smoothstep(-4f, 4f, elevation) *
                (1f - smoothstep(0.35f, 0.55f, storm)) * (if (scene.condition.isFog) 0f else 1f)
            val high = ((elevation + 30f) / 75f).coerceIn(0f, 1f)
            val dayX = mix(MOON_X, 0.74f, asDay)
            val dayY = mix(MOON_Y, 0.19f - 0.05f * high, asDay)

            // First to the right, then down past the text, and a little further as it sets
            val right = (1f - smoothstep(16f, 32f, elevation)) * open
            val down = (1f - smoothstep(6f, 26f, elevation)) * open
            val sinking = 0.10f * (1f - smoothstep(HORIZON, 5f, elevation)) * open
            val shown = smoothstep(HORIZON, 1.5f, elevation)
            return SkyDisc(
                x = mix(dayX, LOW_SUN_X, right),
                y = mix(dayY, LOW_SUN_Y, down) + sinking,
                light = maxOf(shown, 1f - open),
                isSun = true,
                isShown = isShown
            )
        }
    }
}

internal object SkyMath {
    fun smoothstep(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
