package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition

/** The six tones, dark to light, that the Bayer matrix dithers each sky into. */
internal object SkyRamp {
    private val overcast = ramp(
        0.063f, 0.102f, 0.141f, // #101A24
        0.114f, 0.173f, 0.227f, // #1D2C3A
        0.180f, 0.255f, 0.322f, // #2E4152
        0.286f, 0.373f, 0.443f, // #495F71
        0.486f, 0.573f, 0.643f, // #7C92A4
        0.804f, 0.863f, 0.902f // #CDDCE6
    )
    private val night = ramp(
        0.043f, 0.071f, 0.114f, // #0B121D
        0.090f, 0.141f, 0.208f, // #172435
        0.153f, 0.227f, 0.314f, // #273A50
        0.263f, 0.357f, 0.451f, // #435B73
        0.490f, 0.584f, 0.671f, // #7D95AB
        0.851f, 0.902f, 0.949f // #D9E6F2
    )

    /** Near black-blue overhead, with a slightly violet navy lower down. */
    private val clearNight = ramp(
        0.012f, 0.018f, 0.063f, // #030510
        0.051f, 0.057f, 0.125f, // #0D0F20
        0.114f, 0.145f, 0.247f, // #1D253F
        0.208f, 0.271f, 0.404f, // #354567
        0.420f, 0.502f, 0.624f, // #6B809F
        0.851f, 0.902f, 0.949f // #D9E6F2
    )
    private val sunny = ramp(
        0.059f, 0.208f, 0.384f, // #0F3562
        0.106f, 0.333f, 0.580f, // #1B5594
        0.180f, 0.478f, 0.757f, // #2E7AC1
        0.357f, 0.655f, 0.875f, // #5BA7DF
        0.659f, 0.847f, 0.961f, // #A8D8F5
        0.965f, 0.980f, 1.000f // #F6FAFF
    )
    private val sunset = ramp(
        0.149f, 0.078f, 0.129f, // #261421
        0.369f, 0.141f, 0.180f, // #5E242E
        0.620f, 0.235f, 0.184f, // #9E3C2F
        0.839f, 0.388f, 0.208f, // #D66335
        0.957f, 0.616f, 0.298f, // #F49D4C
        1.000f, 0.902f, 0.600f // #FFE699
    )
    private val snow = ramp(
        0.149f, 0.196f, 0.247f, // #26323F
        0.247f, 0.310f, 0.369f, // #3F4F5E
        0.373f, 0.439f, 0.502f, // #5F7080
        0.537f, 0.604f, 0.659f, // #899AA8
        0.737f, 0.788f, 0.831f, // #BCC9D4
        0.949f, 0.969f, 0.988f // #F2F7FC
    )
    private val mist = ramp(
        0.137f, 0.169f, 0.227f, // #232B3A
        0.353f, 0.243f, 0.282f, // #5A3E48
        0.580f, 0.329f, 0.341f, // #945457
        0.769f, 0.459f, 0.400f, // #C47566
        0.894f, 0.659f, 0.545f, // #E4A88B
        0.988f, 0.902f, 0.780f // #FCE6C7
    )

    /** The ramps by name, for a sky between two scenes that mixes them. */
    const val OVERCAST = 0
    const val SUNNY = 1
    const val SUNSET = 2
    const val SNOW = 3
    const val MIST = 4
    const val NIGHT = 5
    private val byKind = arrayOf(overcast, sunny, sunset, snow, mist, night)

    /** Three numbers for each of the six tones. */
    const val SIZE = 18

    fun kindOf(condition: WeatherCondition): Int = when (condition) {
        WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM -> OVERCAST
        WeatherCondition.CLEAR_DAY -> SUNNY
        WeatherCondition.SUNSET -> SUNSET
        WeatherCondition.SNOW -> SNOW
        WeatherCondition.FOG -> MIST
        WeatherCondition.PARTLY_CLOUDY_NIGHT, WeatherCondition.CLEAR_NIGHT -> NIGHT
    }

    /** True for the ramps of an open sky, which follow the light and not the weather. */
    fun followsLight(kind: Int): Boolean = kind == SUNNY || kind == SUNSET || kind == NIGHT

    /** One number of the ramp [kind]. A clear night fades in with [clarity], see [nightClarity]. */
    fun tone(kind: Int, i: Int, clarity: Float): Float =
        if (kind == NIGHT) SkyMath.mix(night[i], clearNight[i], clarity) else byKind[kind][i]

    /** Red, green and blue of each tone. */
    fun of(condition: WeatherCondition, clarity: Float): FloatArray {
        val kind = kindOf(condition)
        return if (kind == NIGHT) FloatArray(SIZE) { tone(kind, it, clarity) } else byKind[kind]
    }

    private fun ramp(vararg rgb: Float): FloatArray = rgb
}
