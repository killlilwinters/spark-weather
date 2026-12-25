package com.sunsetweather.app.detail

import com.sunsetweather.core.model.TypographyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TintDraftTest {
    private val draft = TintDraft()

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
}
