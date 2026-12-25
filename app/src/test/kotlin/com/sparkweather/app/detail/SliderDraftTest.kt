package com.sparkweather.app.detail

import com.sparkweather.core.model.TypographyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SliderDraftTest {
    private val draft = SliderDraft()

    @Test
    fun showsTheDraggedValueAndWritesItOnce() {
        draft.drag(0.2f)
        draft.drag(0.8f)
        assertEquals(0.8f, draft.shown(0.5f), 0f)
        assertEquals(0.8f, draft.takePending()!!, 0f)
        assertNull(draft.takePending())
    }

    @Test
    fun holdsTheValueUntilTheStoreCatchesUp() {
        draft.drag(0.8f)
        draft.takePending()
        draft.onStored(0.5f)
        assertEquals(0.8f, draft.shown(0.5f), 0f)
        draft.onStored(0.8f)
        assertEquals(0.3f, draft.shown(0.3f), 0f)
    }

    @Test
    fun aStoredValueNeverDropsAnUnwrittenDrag() {
        draft.drag(0.8f)
        draft.onStored(0.8f)
        assertEquals(0.8f, draft.takePending()!!, 0f)
    }

    @Test
    fun clampsToTheSliderRange() {
        draft.drag(1.4f)
        assertEquals(1f, draft.takePending()!!, 0f)
    }

    @Test
    fun theSwitchMapsOntoTheTwoTypographyModes() {
        assertEquals(TypographyMode.HYBRID_PIXEL_SANS, typographyFor(true))
        assertEquals(TypographyMode.CRISP_PIXEL_SANS, typographyFor(false))
    }

    @Test
    fun settlesOnAValueThatCanBeStored() {
        val halves = SliderDraft { Math.round(it * 2) / 2f }
        halves.drag(0.6f)
        // The thumb follows the finger and settles when it lifts
        assertEquals(0.6f, halves.shown(0f), 0f)
        assertEquals(0.5f, halves.takePending()!!, 0f)
        assertEquals(0.5f, halves.shown(0f), 0f)
    }
}
