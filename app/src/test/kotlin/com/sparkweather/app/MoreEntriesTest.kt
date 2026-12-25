package com.sparkweather.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MoreEntriesTest {
    @Test
    fun onlyTheLabIsMissingFromARelease() {
        assertEquals(MoreEntry.entries.toList(), moreEntries(hasLab = true))
        assertEquals(MoreEntry.entries - MoreEntry.LAB, moreEntries(hasLab = false))
    }
}
