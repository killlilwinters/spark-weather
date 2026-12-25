package com.sparkweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitTextTest {
    @Test
    fun splitsMeasuresSetSmall() {
        assertEquals("96" to "%", splitUnit("96%"))
        assertEquals("1024" to " hPa", splitUnit("1024 hPa"))
        assertEquals("30.12" to " inHg", splitUnit("30.12 inHg"))
        assertEquals("<1" to " mm", splitUnit("<1 mm"))
        assertEquals("14 to 21" to " km", splitUnit("14 to 21 km"))
    }

    @Test
    fun closesUpAmAndPm() {
        assertEquals("7:33" to "AM", splitUnit("7:33 AM"))
        assertEquals("12" to "PM", splitUnit("12PM"))
        assertEquals("3:39" to "PM", splitUnit("3:39 PM", periodOnly = true))
    }

    @Test
    fun leavesSpeedsDegreesAndWordsWhole() {
        for (text in listOf("4 m/s", "12 km/h", "8 mph", "-3°", "--", "Right on average", "07:33")) {
            assertEquals(text to "", splitUnit(text))
        }
        assertEquals("<1 mm" to "", splitUnit("<1 mm", periodOnly = true))
    }

    @Test
    fun setsPeriodsAndCountsSmallAnywhereInASentence() {
        assertEquals("Snow expected around 5AM.", withSmallPeriods("Snow expected around 5 AM.").text)
        assertEquals("28 DAYS", withSmallMeasure("28 days").text)
        assertEquals("357 017 KM", withSmallMeasure("357 017 km").text)
        assertEquals("poor at 1 km, and", withSmallPeriods("poor at 1 km, and").text)
        assertEquals("PM2.5 is low", withSmallPeriods("PM2.5 is low").text)
        assertEquals(1, withSmallPeriods("Total daylight: 8HR").spanStyles.size)
    }

    @Test
    fun aSpeedStandsCloserToItsUnitAndRollsWithoutIt() {
        for (text in listOf("3 m/s", "12 km/h", "7 mph")) {
            val shown = withSmallUnit(text)
            assertEquals(text, shown.text)
            // Only the space is set small, and what is before it are the digits that roll
            assertEquals(text.indexOf(' '), shown.spanStyles.single().start)
            assertEquals(1, shown.spanStyles.single().let { it.end - it.start })
        }
    }
}
