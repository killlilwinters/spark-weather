package com.sparkweather.app.map

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MapMorphTest {
    private val clock = BroadcastFrameClock()
    private val morph = MapMorph(CoroutineScope(Dispatchers.Unconfined + clock))
    private var ms = 0L

    /** Runs [until] ms further, one frame of 60 a second at a time. */
    private fun run(until: Long, onFrame: () -> Unit = {}) {
        val end = ms + until
        while (ms < end) {
            ms += 16
            clock.sendFrame(ms * 1_000_000)
            // What Android does once a frame, and snapshotFlow waits for
            Snapshot.sendApplyNotifications()
            onFrame()
        }
    }

    @Test
    fun opensInTheOrderOfTheRecording() {
        morph.from(MapOrigin(12.dp))
        morph.open(reduceMotion = false)
        assertTrue(morph.isShown)
        run(190)
        assertTrue("box ${morph.box.value}", morph.box.value in 0.86f..0.96f)
        assertEquals("no controls are set up while the box moves", 0, morph.controlParts)
        assertEquals(0f, morph.page.value, 0f)
        assertEquals(0f, morph.pin.value, 0f)
        assertFalse(morph.isWeatherDue)
        run(320)
        assertEquals(1f, morph.box.value, 0f)
        assertEquals(1f, morph.labels.value, 0.05f)
        assertEquals(0f, morph.panels.value, 0f)
        assertTrue(morph.isCovering)
        run(100)
        assertEquals("all controls are there before the panels fade in", MapControlPart.COUNT, morph.controlParts)
        assertEquals(0f, morph.panels.value, 0f)
        run(500)
        assertEquals(1f, morph.panels.value, 0f)
        assertTrue(morph.isWeatherDue)
    }

    @Test
    fun closingStopsTheWeatherAtOnceAndEndsOnTheCard() {
        morph.open(false)
        run(1200)
        morph.close(false)
        assertFalse(morph.isWeatherDue)
        assertFalse(morph.isCovering)
        run(200)
        assertEquals("controls are kept while the box moves", MapControlPart.COUNT, morph.controlParts)
        assertEquals("the box waits for the controls", 1f, morph.box.value, 0f)
        run(1000)
        assertFalse(morph.isShown)
        for (value in listOf(morph.box, morph.labels, morph.pin, morph.buttons, morph.panels)) assertEquals(0f, value.value, 0f)
        assertEquals(1f, morph.page.value, 0f)
    }

    @Test
    fun turningRoundNeverJumps() {
        for (turnAt in listOf(40L, 100L, 160L, 240L, 400L, 700L)) {
            var last = 0f
            var fastest = 0f
            val watch = {
                fastest = maxOf(fastest, abs(morph.box.value - last))
                last = morph.box.value
            }
            morph.open(false)
            run(turnAt, watch)
            morph.close(false)
            run(100, watch)
            morph.open(false)
            run(1400, watch)
            assertEquals(1f, morph.box.value, 0f)
            morph.close(false)
            run(1400, watch)
            assertFalse(morph.isShown)
            assertTrue("turned at $turnAt: $fastest in one frame", fastest < 0.16f)
        }
    }

    @Test
    fun reduceMotionOnlyFades() {
        morph.open(true)
        run(32)
        assertEquals(1f, morph.box.value, 0f)
        assertTrue(morph.fade.value < 0.5f)
        run(300)
        assertTrue(morph.isCovering && morph.isWeatherDue)
        morph.close(true)
        run(300)
        assertFalse(morph.isShown)
        assertEquals(1f, morph.fade.value, 0f)
    }

    @Test
    fun boxRunsFromTheCardToTheScreen() {
        val card = Rect(102f, 900f, 978f, 1776f)
        val screen = Size(1080f, 2160f)
        assertEquals(card, MapMorphMath.box(card, screen, 0f))
        assertEquals(Rect(0f, 0f, 1080f, 2160f), MapMorphMath.box(card, screen, 1f))
        assertEquals(0f, MapMorphMath.corner(33f, 0.7f), 0f)
        assertEquals(Offset.Zero, MapMorphMath.shift(card, screen, 1f))
        // The middle of the full map lies on the middle of the card
        assertEquals(Offset(0f, 900f + 438f - 1080f), MapMorphMath.shift(card, screen, 0f))
    }
}
