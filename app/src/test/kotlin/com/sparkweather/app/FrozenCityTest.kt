package com.sparkweather.app

import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.shaders.FrozenGlassStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrozenCityTest {
    @Test
    fun iceStaysBrokenPerCityAndButton() {
        val thawed = ThawedGlass()
        thawed.thaw("oslo", FreezingButton.LIST)
        assertTrue(thawed.isThawed("oslo", FreezingButton.LIST))
        assertFalse(thawed.isThawed("oslo", FreezingButton.MAP))
        assertFalse(thawed.isThawed("nuuk", FreezingButton.LIST))
        // Twice changes nothing, and a new run starts frozen
        thawed.thaw("oslo", FreezingButton.LIST)
        assertTrue(thawed.isThawed("oslo", FreezingButton.LIST))
        assertFalse(ThawedGlass().isThawed("oslo", FreezingButton.LIST))
    }

    @Test
    fun theLabFreezesOnlyItsOwnGlassAnew() {
        val thawed = ThawedGlass()
        thawed.thaw("oslo", FreezingButton.LIST)
        thawed.thaw(ThawedGlass.inLab("oslo"), FreezingButton.LIST)
        thawed.refreezeLab()
        assertFalse(thawed.isThawed(ThawedGlass.inLab("oslo"), FreezingButton.LIST))
        assertTrue(thawed.isThawed("oslo", FreezingButton.LIST))
    }

    @Test
    fun onlyARealForecastFreezesAndUnrounded() {
        val snapshot = DefaultLocations.fallbackSnapshot()
        fun with(tempC: Int, exact: Float?, isLive: Boolean = true) =
            snapshot.copy(isLive = isLive, current = snapshot.current.copy(tempC = tempC, tempExactC = exact)).frostTemperatureC()
        assertEquals(-0.3f, with(0, -0.3f)!!, 0f)
        assertEquals(-4f, with(-4, null)!!, 0f)
        assertNull(with(-4, -4.2f, isLive = false))
    }

    @Test
    fun theSettingIsOnAtFirst() = assertTrue(AppPreferences().frozenGlass)

    private fun FrostStep.at(left: Float, right: Float, fraction: Float) {
        isBetween = fraction > 0f
        this.left = left
        this.right = right
        this.fraction = fraction
        advance(1f / 60f)
    }

    @Test
    fun frostFollowsTheFingerAndIsExactAtBothEnds() {
        val step = FrostStep().apply { left = 0.8f; advance(Float.MAX_VALUE) }
        assertEquals(0.8f, step.shown, 0f)
        for (i in 1..9) {
            step.at(0.8f, 0f, i / 10f)
            assertEquals(0.8f * (1f - i / 10f), step.shown, 1e-6f)
        }
        // A quick swipe back, and on to the end
        step.at(0.8f, 0f, 0.2f)
        assertEquals(0.64f, step.shown, 1e-6f)
        step.at(0.8f, 0f, 0.8f)
        step.at(0f, 0f, 0f)
        assertEquals(0f, step.shown, 0f)
    }

    @Test
    fun aNewForecastOrBrokenIceChangesItOverTime() {
        val step = FrostStep()
        step.at(1f, 1f, 0f)
        assertTrue(step.shown in 0.001f..0.1f)
        assertFalse(step.isFollowing)
        repeat((FrozenGlassStyle.ChangeSeconds * 60).toInt() + 1) { step.at(1f, 1f, 0f) }
        assertEquals(1f, step.shown, 0f)
        assertTrue(step.isFollowing)
    }

    @Test
    fun aSwipeThatStartsMeanwhileMakesNoJump() {
        val step = FrostStep()
        step.at(1f, 1f, 0f)
        var before = step.shown
        for (i in 1..20) {
            step.at(1f, 0f, i / 40f)
            assertTrue(kotlin.math.abs(step.shown - before) < 0.08f)
            before = step.shown
        }
    }
}
