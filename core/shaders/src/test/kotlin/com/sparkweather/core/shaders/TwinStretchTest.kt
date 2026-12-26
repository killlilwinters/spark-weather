package com.sparkweather.core.shaders

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwinStretchTest {
    /** Stretches by what the content leaves over and gives it back first, as Android's effect does. */
    private class Rubber(private val log: MutableList<String> = mutableListOf(), private val name: String = "") : OverscrollEffect {
        var pulled = 0f
        var absorbed = 0f
        override val isInProgress get() = pulled != 0f

        override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
            val back = if (pulled > 0f && delta.y < 0f) maxOf(delta.y, -pulled) else 0f
            pulled += back
            val left = Offset(0f, delta.y - back)
            val scrolled = performScroll(left)
            pulled += (left.y - scrolled.y).coerceAtLeast(0f)
            return delta
        }

        override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
            log += "$name before"
            val used = performFling(velocity)
            absorbed = velocity.y - used.y
            pulled = 0f
            log += "$name after"
        }
    }

    /** Content that can still move down by [room]. */
    private class Content(var room: Float) {
        var moves = 0
        fun move(by: Offset): Offset {
            moves++
            val used = by.y.coerceAtMost(room)
            room -= used
            return Offset(0f, used)
        }
    }

    @Test
    fun `both effects stretch alike while the content scrolls once`() {
        val page = Rubber()
        val overlay = Rubber()
        val twins = TwinStretch(page, overlay)
        val content = Content(room = 30f)
        val steps = listOf(20f, 25f, 40f, -10f, 5f, -70f, -15f)
        steps.forEach { step ->
            val used = twins.applyToScroll(Offset(0f, step), NestedScrollSource.UserInput, content::move)
            assertEquals(Offset(0f, step), used)
            assertEquals(page.pulled, overlay.pulled, 0f)
            assertEquals(page.isInProgress, twins.isInProgress)
        }
        assertEquals(steps.size, content.moves)
        // 60 were pulled and given back; the content got the rest of the way
        assertEquals(0f, page.pulled, 0f)
        assertEquals(30f - steps.sum(), content.room, 0.001f)
    }

    @Test
    fun `a pull past the end reaches both effects in full`() {
        val page = Rubber()
        val overlay = Rubber()
        TwinStretch(page, overlay).applyToScroll(Offset(0f, 48f), NestedScrollSource.UserInput) { Offset.Zero }
        assertEquals(48f, page.pulled, 0f)
        assertEquals(48f, overlay.pulled, 0f)
    }

    @Test
    fun `one fling runs inside both effects and what is left hits both`() = runBlocking {
        val log = mutableListOf<String>()
        val page = Rubber(log, "page")
        val overlay = Rubber(log, "overlay")
        TwinStretch(page, overlay).applyToFling(Velocity(0f, 900f)) { given ->
            log += "fling"
            Velocity(0f, given.y - 200f)
        }
        // The twin must not wait for the end of the fling to begin, nor the first for the twin
        assertEquals(listOf("page before", "overlay before", "fling", "overlay after", "page after"), log)
        assertEquals(200f, page.absorbed, 0f)
        assertEquals(200f, overlay.absorbed, 0f)
        assertTrue(!page.isInProgress && !overlay.isInProgress)
    }

    @Test
    fun `every page has an effect with a node of its own that pulls the shared stretch`() {
        val made = mutableListOf<Rubber>()
        val stretch = SceneStretch(object : OverscrollFactory {
            override fun createOverscrollEffect() = Rubber().also { made += it }
            override fun equals(other: Any?) = this === other
            override fun hashCode() = 0
        })
        val pages = List(3) { stretch.ofPage() }
        // Two scrolls with one node crash as soon as a page comes back and leaves again
        assertEquals(3, pages.map { it.node }.distinct().size)
        pages.forEach { it.applyToScroll(Offset(0f, 10f), NestedScrollSource.UserInput) { Offset.Zero } }
        assertEquals(30f, made.maxOf { it.pulled }, 0f)
    }
}
