package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SkyMath.mix
import com.sparkweather.core.shaders.SkyMath.smoothstep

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

        /** A setting sun: under the header's text, to the right, just above the first card. A rising one is on the left. */
        const val LOW_SUN_X = 0.80f
        const val LOW_SUN_Y = 0.48f

        const val RADIUS = 0.056f

        /** Sunrise and sunset, in degrees: the sun is gone, and the moon starts to show. */
        internal const val HORIZON = -0.8f

        /** How much of the moon shows in the last and first light of a night. */
        private const val PALE_MOON = 0.4f

        fun of(scene: WeatherSceneState): SkyDisc {
            val elevation = scene.solarElevationDeg
            val snow = if (scene.condition.isSnow) 1f else 0f
            val storm = storminess(if (scene.condition.isStorm) 1f else 0f, scene.precipIntensity, scene.cloudCover, snow)
            val open = openness(scene.cloudCover)
            val isShown = isShown(scene)
            if (isMoon(scene)) {
                return SkyDisc(MOON_X, MOON_Y, moonLight(elevation, open, isCalledNight(scene)), isSun = false, isShown)
            }
            val asDay = asDay(elevation, storm, if (scene.condition.isFog) 1f else 0f)
            return SkyDisc(
                x = sunX(elevation, open, asDay, scene.dayProgress),
                y = sunY(elevation, open, asDay, scene.dayProgress),
                light = sunLight(elevation, open),
                isSun = true,
                isShown = isShown
            )
        }

        // The parts of [of], which a sky between two scenes puts together from values in between

        /** How much of a storm it is, 0 to 1, as in the shader. [storm] is 1 in a thunderstorm. */
        internal fun storminess(storm: Float, precip: Float, cover: Float, snow: Float): Float =
            (0.95f * storm + precip * 0.72f * cover * (1f - snow)).coerceIn(0f, 1f)

        /** 1 while the clouds leave room for a low sun. */
        internal fun openness(cover: Float): Float = 1f - smoothstep(0.55f, 0.85f, cover)

        /** Under a closed sky there is no disc, only the place the clouds are lit from. */
        internal fun isShown(scene: WeatherSceneState): Boolean {
            val snow = if (scene.condition.isSnow) 1f else 0f
            val storm = storminess(if (scene.condition.isStorm) 1f else 0f, scene.precipIntensity, scene.cloudCover, snow)
            return scene.cloudCover < 0.62f && scene.precipIntensity < 0.12f && storm < 0.35f && snow == 0f
        }

        /** A forecast can call it night a little before or after the horizon is crossed. */
        internal fun isCalledNight(scene: WeatherSceneState): Boolean =
            scene.condition == WeatherCondition.CLEAR_NIGHT || scene.condition == WeatherCondition.PARTLY_CLOUDY_NIGHT

        /** Then it is night here too, and the moon is where it always is. */
        internal fun isMoon(scene: WeatherSceneState): Boolean = isCalledNight(scene) || scene.solarElevationDeg <= HORIZON

        internal fun moonLight(elevation: Float, open: Float, isCalledNight: Boolean): Float {
            val risen = 1f - smoothstep(-5f, HORIZON, elevation)
            val light = if (isCalledNight) mix(PALE_MOON, 1f, risen) else risen
            return maxOf(light, 1f - open)
        }

        /** On its arc by day, at the moon's place in fog, rain and storms. */
        internal fun asDay(elevation: Float, storm: Float, fog: Float): Float =
            smoothstep(-4f, 4f, elevation) * (1f - smoothstep(0.35f, 0.55f, storm)) * (1f - fog)

        /*
         * The sun's way over the iPhone's screen, measured at 8, 55 and 89% of the day: a flat arc that
         * comes in over the left edge at sunrise, is at the top in the middle of the day and leaves over the
         * right edge. There it would be gone before it sets. Ours turns back in for that and goes
         * down beside the header's text, so that there is a sun in a sunset.
         */
        private const val ARC_WIDTH = 1.16f
        private const val ARC_TOP = 0.03f
        private const val ARC_HEIGHT = 0.19f

        /** Degrees of height over which it turns from the arc to its place at the horizon. */
        private const val ALL_LOW = 1f
        private const val ON_THE_ARC = 10f

        /**
         * Above the arc's lower end a height moves the disc no further. A sky between two scenes counts
         * from here, or a high sun would hang still first and then dash down in a few frames.
         */
        internal fun visibleHeight(elevation: Float): Float = minOf(elevation, ON_THE_ARC)

        private fun low(elevation: Float, open: Float): Float = (1f - smoothstep(ALL_LOW, ON_THE_ARC, elevation)) * open

        internal fun sunX(elevation: Float, open: Float, asDay: Float, dayProgress: Float): Float {
            val arc = 0.5f + ARC_WIDTH * (dayProgress - 0.5f)
            val beside = if (dayProgress < 0.5f) 1f - LOW_SUN_X else LOW_SUN_X
            return mix(mix(MOON_X, arc, asDay), beside, low(elevation, open))
        }

        internal fun sunY(elevation: Float, open: Float, asDay: Float, dayProgress: Float): Float {
            val fromNoon = 2f * dayProgress - 1f
            val arc = ARC_TOP + ARC_HEIGHT * fromNoon * fromNoon
            val sinking = 0.10f * (1f - smoothstep(HORIZON, 5f, elevation)) * open
            return mix(mix(MOON_Y, arc, asDay), LOW_SUN_Y, low(elevation, open)) + sinking
        }

        internal fun sunLight(elevation: Float, open: Float): Float =
            maxOf(smoothstep(HORIZON, 1.5f, elevation), 1f - open)
    }
}

internal object SkyMath {
    fun smoothstep(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
