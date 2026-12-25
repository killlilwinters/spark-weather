package com.sparkweather.app

import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.ForecastTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAssemblyTest {
    private val conditions = PageContent(
        location = DefaultLocations.tokyo,
        snapshot = DefaultLocations.fallbackSnapshot(DefaultLocations.tokyo),
        demoOverride = null,
        forecastTab = ForecastTab.CONDITIONS,
        note = null
    )
    private val wind = conditions.copy(forecastTab = ForecastTab.WIND)

    private fun page(isInView: Boolean = false) = PageAssembly(startsInView = isInView, first = conditions) { isInView }

    private fun PageAssembly.finish() = apply { repeat(CityPagePart.COUNT) { advance() } }

    @Test
    fun aPageOutOfSightGrowsByOnePartATurn() {
        val page = page()
        assertEquals(0, page.parts { false })
        page.advance()
        assertEquals(1, page.parts { false })
        page.finish()
        assertEquals(CityPagePart.COUNT, page.parts { false })
        assertFalse(page.hasWork)
    }

    @Test
    fun aPageInViewIsNeverShorterThanTheScreen() {
        assertEquals(CityPagePart.FILL_SCREEN, page(isInView = true).parts { false })
        var isInView = false
        val early = PageAssembly(startsInView = false, first = conditions) { isInView }
        isInView = true
        assertEquals(CityPagePart.FILL_SCREEN, early.parts { false })
        // Scrolled down, it may show any part
        assertEquals(CityPagePart.COUNT, early.parts { true })
    }

    @Test
    fun aPageInViewShowsNewsAtOnceAndOthersOnTheirTurn() {
        assertEquals(wind, page(isInView = true).content(wind))
        val beside = page().finish()
        beside.update(wind)
        assertEquals(conditions, beside.content(wind))
        assertTrue(beside.hasWork)
        beside.advance()
        assertEquals(wind, beside.content(wind))
        assertFalse(beside.hasWork)
    }

    @Test
    fun theNearestPageHasTheFirstTurn() {
        val near = page()
        val pages = mapOf(0 to page(), 2 to page(isInView = true).finish(), 3 to near, 5 to page())
        assertSame(near, PageAssemblies.nextPage(pages, current = 2, isScrolling = false))
        near.finish()
        assertSame(pages[0], PageAssemblies.nextPage(pages, current = 2, isScrolling = false))
    }

    @Test
    fun aSwipeWaitsOnlyForANeighbourThatCannotFillTheScreen() {
        val neighbour = page()
        val pages = mapOf(0 to page(), 2 to page(isInView = true), 3 to neighbour)
        repeat(CityPagePart.FILL_SCREEN) {
            assertSame(neighbour, PageAssemblies.nextPage(pages, current = 2, isScrolling = true))
            neighbour.advance()
        }
        assertNull(PageAssemblies.nextPage(pages, current = 2, isScrolling = true))
    }

    @Test
    fun aPageFurtherAwayIsBuiltOnlyAsFarAsAFlingShowsIt() {
        val far = page()
        val pages = mapOf(0 to page(isInView = true).finish(), 1 to page().finish(), 2 to far)
        repeat(CityPagePart.FILL_SCREEN) {
            assertSame(far, PageAssemblies.nextPage(pages, current = 0, isScrolling = false))
            far.advance()
        }
        assertNull(PageAssemblies.nextPage(pages, current = 0, isScrolling = false))
        // New data still reaches it, and next door it gets the rest
        far.update(wind)
        assertSame(far, PageAssemblies.nextPage(pages, current = 0, isScrolling = false))
        far.advance()
        assertNull(PageAssemblies.nextPage(pages, current = 0, isScrolling = false))
        assertSame(far, PageAssemblies.nextPage(pages, current = 1, isScrolling = false))
    }

    @Test
    fun theFirstPictureReachesTheEdgesOfTheWindow() {
        // Up to the right edge, wherever the strip starts
        for (width in listOf(320f, 392f, 411f, 600f, 1280f)) {
            assertTrue(FirstPicture.hours(width) * ForecastChartStyle.COLUMN >= width)
        }
        // Down to the lower edge, with rows at their lowest and the cards as high as they go
        for (height in listOf(480f, 640f, 785f, 914f, 1280f)) {
            val top = height * HeroGeometry.CardTop + 131f
            assertTrue(top + FirstPicture.days(height) * 50f >= height)
        }
    }
}
