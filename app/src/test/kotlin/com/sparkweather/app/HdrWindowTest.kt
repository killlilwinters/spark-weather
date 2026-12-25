package com.sparkweather.app

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.shaders.LightLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrWindowTest {
    private fun desired(condition: WeatherCondition) = desiredHeadroom(condition.toSceneState())

    @Test
    fun onlyScenesWithLightAskForHeadroom() {
        assertEquals(LightLevel.BRIGHT_HEADROOM, desired(WeatherCondition.CLEAR_DAY), 0f)
        // A storm asks for the most, and for all of its time, not for each strike
        assertEquals(LightLevel.STORM_HEADROOM, desired(WeatherCondition.THUNDERSTORM), 0f)
        assertTrue(LightLevel.STORM_HEADROOM > LightLevel.BRIGHT_HEADROOM)
        assertEquals(LightLevel.NIGHT_HEADROOM, desired(WeatherCondition.CLEAR_NIGHT), 0f)
        for (c in listOf(WeatherCondition.HEAVY_RAIN, WeatherCondition.SNOW)) {
            assertEquals(c.name, 1f, desired(c), 0f)
        }
        val overcast = WeatherCondition.CLEAR_DAY.toSceneState().copy(cloudCover = 0.9f)
        assertEquals(1f, desiredHeadroom(overcast), 0f)
    }

    @Test
    fun aRowOfTapsIsOneChangeOfHeadroom() {
        val hold = TouchHold()
        assertFalse(hold.update(false, 0L))
        assertNull(hold.leftMs(0L))
        var now = 1000L
        repeat(20) {
            assertTrue(hold.update(true, now))
            assertTrue(hold.update(false, now + 90))
            // The next tap comes well within the hold
            now += TOUCH_HOLD_MS - 500
            assertTrue(hold.update(false, now))
        }
    }

    @Test
    fun roomIsKeptForAWhileAfterALongPressAndThenGivenBack() {
        val hold = TouchHold()
        assertTrue(hold.update(true, 0L))
        // Nothing wakes the loop while a finger just rests on the glass
        assertNull(hold.leftMs(60_000L))
        assertTrue(hold.update(false, 60_000L))
        assertEquals(TOUCH_HOLD_MS, hold.leftMs(60_000L))
        assertTrue(hold.update(false, 60_000L + TOUCH_HOLD_MS - 1))
        assertFalse(hold.update(false, 60_000L + TOUCH_HOLD_MS))
        assertNull(hold.leftMs(60_000L + TOUCH_HOLD_MS))
    }
}
