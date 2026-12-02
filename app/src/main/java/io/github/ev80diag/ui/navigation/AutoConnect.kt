package io.github.ev80diag.ui.navigation

import io.github.ev80diag.pipeline.LinkStatus

/**
 * Open Connect by itself when nothing is connected and nothing is trying to (0.6, owner's wish). While the recorder
 * retries after a lost link the state is LOST or CONNECTING, so this only fires once the service has stopped
 * (Disconnect, a refused adapter, "only while open" after 10 minutes of van off, the end of a replay).
 * Once per drop and once per return to the app, so the owner can still go back to look at old data.
 */
object AutoConnect {
    const val DELAY_MS = 2_000L

    /** Screens of live values; the others (Export, Experimental, Settings, Edit van) are never left by themselves. */
    private val LIVE_SCREENS = setOf(Screen.Live.route, Screen.Battery.route, Screen.Charging.route, Screen.Details.route)

    fun idle(link: LinkStatus): Boolean = link == LinkStatus.DISCONNECTED || link == LinkStatus.REFUSED

    fun shouldOpen(link: LinkStatus, idleForMs: Long, route: String?): Boolean =
        idle(link) && idleForMs >= DELAY_MS && route in LIVE_SCREENS
}
