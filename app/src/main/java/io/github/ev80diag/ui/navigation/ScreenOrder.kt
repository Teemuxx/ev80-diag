package io.github.ev80diag.ui.navigation

import kotlin.math.abs

/** The order screens follow when the owner swipes sideways: the bottom bar first, then the ⋯ menu. No wrap-around. */
object ScreenOrder {
    val ALL: List<Screen> = listOf(Screen.Live, Screen.Tiles, Screen.Battery, Screen.Charging, Screen.Details,
        Screen.Connect, Screen.Export, Screen.Experimental, Screen.Settings)

    /** The route after ([forward]) or before [route], or null at the ends and for screens outside the order (Edit van). */
    fun neighbour(route: String?, forward: Boolean): String? {
        val i = ALL.indexOfFirst { it.route == route }
        if (i < 0) return null
        return ALL.getOrNull(if (forward) i + 1 else i - 1)?.route
    }

    /**
     * A finished horizontal drag of [dx] / [dy] pixels: true = forward (a swipe to the left), false = back, null = not a swipe.
     * It has to be at least [minDx] long and clearly more sideways than up or down.
     */
    fun swipeDirection(dx: Float, dy: Float, minDx: Float): Boolean? =
        if (abs(dx) >= minDx && abs(dx) > 2 * abs(dy)) dx < 0 else null
}

/**
 * Elements that use sideways drags themselves (the battery chart) call [block] when a touch starts on them; the screen swipe
 * then ignores that one gesture. (Watching which child "consumed" a drag can't tell a chart from the page's vertical scroll.)
 */
class SwipeGuard {
    @Volatile private var blocked = false
    fun block() { blocked = true }
    /** Whether the gesture that just ended was claimed by a child; clears the mark for the next one. */
    fun takeBlocked(): Boolean = blocked.also { blocked = false }
}

/** Provided by the nav graph; null where there is no screen swipe (previews, tests). */
val LocalSwipeGuard = androidx.compose.runtime.staticCompositionLocalOf<SwipeGuard?> { null }
