package io.github.ev80diag.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenOrderTest {
    @Test fun forwardFromLive_isBattery() = assertEquals(Screen.Battery.route, ScreenOrder.neighbour(Screen.Live.route, forward = true))

    @Test fun backFromLive_isNull() = assertNull(ScreenOrder.neighbour(Screen.Live.route, forward = false))

    @Test fun forwardFromSettings_isNull() = assertNull(ScreenOrder.neighbour(Screen.Settings.route, forward = true))

    @Test fun backFromSettings_isExperimental() = assertEquals(Screen.Experimental.route, ScreenOrder.neighbour(Screen.Settings.route, forward = false))

    @Test fun vanEdit_hasNoNeighbour() {
        assertNull(ScreenOrder.neighbour("van/{id}", forward = true))
        assertNull(ScreenOrder.neighbour(null, forward = false))
    }

    @Test fun everyBarAndMenuScreen_isInOrder() {
        val routes = ScreenOrder.ALL.map { it.route }
        assertEquals(routes.distinct(), routes)
        val all = Screen::class.java.classes.mapNotNull { c -> runCatching { c.getField("INSTANCE").get(null) as Screen }.getOrNull() }.filter { it !is Screen.VanEdit }
        assertTrue(all.size >= 8)
        assertEquals(all.map { it.route }.toSet(), routes.toSet())
    }

    @Test fun swipeLeft_isForward() = assertEquals(true, ScreenOrder.swipeDirection(-300f, 20f, 200f))

    @Test fun swipeRight_isBack() = assertEquals(false, ScreenOrder.swipeDirection(300f, -20f, 200f))

    @Test fun shortSwipe_isNothing() = assertNull(ScreenOrder.swipeDirection(-150f, 0f, 200f))

    @Test fun mostlyVertical_isNothing() {
        assertNull(ScreenOrder.swipeDirection(-300f, 200f, 200f))
        assertTrue(ScreenOrder.swipeDirection(-300f, 100f, 200f) != null)
    }

    /** The battery chart pans sideways itself: it marks its touch, and the screen swipe skips exactly that gesture. */
    @Test fun swipeGuard_blocksOneGesture() {
        val g = SwipeGuard()
        assertFalse(g.takeBlocked())
        g.block()
        assertTrue(g.takeBlocked())
        assertFalse("the next gesture is free again", g.takeBlocked())
    }
}
