package com.sparkweather.app.detail

import com.sparkweather.app.TestAppStrings
import org.junit.Assert.assertEquals
import org.junit.Test

class UnitTextTest {
    private val rules = UnitTextRules.from(TestAppStrings.english())

    @Test
    fun splitsMeasuresSetSmall() {
        assertEquals("96" to "%", rules.splitUnit("96%"))
        assertEquals("1024" to " hPa", rules.splitUnit("1024 hPa"))
        assertEquals("30.12" to " inHg", rules.splitUnit("30.12 inHg"))
        assertEquals("<1" to " mm", rules.splitUnit("<1 mm"))
        assertEquals("14 to 21" to " km", rules.splitUnit("14 to 21 km"))
    }

    @Test
    fun closesUpAmAndPm() {
        assertEquals("7:33" to "AM", rules.splitUnit("7:33 AM"))
        assertEquals("12" to "PM", rules.splitUnit("12PM"))
        assertEquals("3:39" to "PM", rules.splitUnit("3:39 PM", periodOnly = true))
    }

    @Test
    fun leavesSpeedsDegreesAndWordsWhole() {
        for (text in listOf("4 m/s", "12 km/h", "8 mph", "-3°", "--", "Right on average", "07:33")) {
            assertEquals(text to "", rules.splitUnit(text))
        }
        assertEquals("<1 mm" to "", rules.splitUnit("<1 mm", periodOnly = true))
    }

    @Test
    fun setsPeriodsAndCountsSmallAnywhereInASentence() {
        assertEquals("Snow expected around 5AM.", rules.withSmallPeriods("Snow expected around 5 AM.").text)
        assertEquals("28 DAYS", rules.withSmallMeasure("28 days").text)
        assertEquals("357 017 KM", rules.withSmallMeasure("357 017 km").text)
        assertEquals("poor at 1 km, and", rules.withSmallPeriods("poor at 1 km, and").text)
        assertEquals("PM2.5 is low", rules.withSmallPeriods("PM2.5 is low").text)
        assertEquals(1, rules.withSmallPeriods("Total daylight: 8HR").spanStyles.size)
    }

    @Test
    fun aSpeedStandsCloserToItsUnitAndRollsWithoutIt() {
        for (text in listOf("3 m/s", "12 km/h", "7 mph")) {
            val shown = rules.withSmallUnit(text)
            assertEquals(text, shown.text)
            // Only the space is set small, and what is before it are the digits that roll
            assertEquals(text.indexOf(' '), shown.spanStyles.single().start)
            assertEquals(1, shown.spanStyles.single().let { it.end - it.start })
        }
    }
}
