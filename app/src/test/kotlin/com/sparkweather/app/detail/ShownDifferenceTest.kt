package com.sparkweather.app.detail

import com.sparkweather.app.TestAppStrings
import com.sparkweather.core.model.PrecipUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class ShownDifferenceTest {
    private val en = TestAppStrings.english()

    @Test
    fun differencesMatchTheRoundedFiguresBesideThem() {
        // Shown as 0° and -1°, though 1.7° apart
        assertEquals(1, UnitFormat(en).tempDifference(0.3f, -1.4f))
        // Shown as 45 mm and 43 mm, though 1.3 mm apart
        assertEquals(2f, UnitFormat(en).precipDifference(44.6f, 43.3f), 0f)
    }

    @Test
    fun otherUnitsRoundInThatUnit() {
        // Shown as 33° and 29°, though 3.06° apart
        assertEquals(4, UnitFormat(en, useFahrenheit = true).tempDifference(0.3f, -1.4f))
        // Shown as 1.77 in and 1.72 in
        val inch = UnitFormat(en, precip = PrecipUnit.INCH)
        assertEquals("0.05 in", inch.precipAmount(inch.precipDifference(45f, 43.8f)))
    }
}
