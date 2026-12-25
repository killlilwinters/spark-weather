package com.sunsetweather.app.detail

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MenuHostTest {
    private val host = MenuHost()
    private fun spec() = MenuSpec(listOf(MenuItem("One")), 0) { }
    private fun trigger() = MenuTrigger(host).apply {
        bounds = Rect(0f, 0f, 10f, 10f)
        spec = ::spec
    }

    @Test
    fun `opened again on its way back it is the same menu with the same motion`() {
        val button = trigger()
        button.open()
        val menu = host.menus.single()
        val first = menu.spec
        button.open()
        assertSame(menu, host.menus.single())
        // The end of the closing that was turned round must not take it away
        host.hasClosed(menu, first)
        assertSame(menu, button.menu)
        host.hasClosed(menu, menu.spec)
        assertNull(button.menu)
    }

    @Test
    fun `a second button leaves the first menu to finish its way back`() {
        val first = trigger()
        val second = trigger()
        first.open()
        second.open()
        assertEquals(listOf(first, second), host.menus.map { it.trigger })
        host.drop(first)
        assertEquals(listOf(second), host.menus.map { it.trigger })
    }

    @Test
    fun `the release of a press that opened the menu does not open it again`() {
        val button = trigger()
        button.gesture.hasOpened = true
        button.open()
        assertNull(button.menu)
    }

    @Test
    fun `nothing opens from a button that has no place yet`() {
        MenuTrigger(host).open()
        assertEquals(0, host.menus.size)
    }
}
