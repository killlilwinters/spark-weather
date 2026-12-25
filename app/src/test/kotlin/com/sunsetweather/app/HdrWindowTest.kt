package com.sunsetweather.app

import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.shaders.LightLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class HdrWindowTest {
    private fun desired(condition: WeatherCondition) = desiredHeadroom(condition.toSceneState())

    @Test
    fun onlyScenesWithLightAskForHeadroom() {
        assertEquals(LightLevel.BRIGHT_HEADROOM, desired(WeatherCondition.CLEAR_DAY), 0f)
        assertEquals(LightLevel.BRIGHT_HEADROOM, desired(WeatherCondition.THUNDERSTORM), 0f)
        assertEquals(LightLevel.NIGHT_HEADROOM, desired(WeatherCondition.CLEAR_NIGHT), 0f)
        for (c in listOf(WeatherCondition.HEAVY_RAIN, WeatherCondition.SNOW)) {
            assertEquals(c.name, 1f, desired(c), 0f)
        }
        val overcast = WeatherCondition.CLEAR_DAY.toSceneState().copy(cloudCover = 0.9f)
        assertEquals(1f, desiredHeadroom(overcast), 0f)
    }
}
