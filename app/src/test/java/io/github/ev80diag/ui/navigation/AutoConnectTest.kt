package io.github.ev80diag.ui.navigation

import io.github.ev80diag.pipeline.LinkStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoConnectTest {
    private val live = Screen.Live.route

    @Test fun opensWhenNothingIsConnecting() {
        assertTrue(AutoConnect.shouldOpen(LinkStatus.DISCONNECTED, 2_000, live))
        assertTrue(AutoConnect.shouldOpen(LinkStatus.REFUSED, 5_000, Screen.Charging.route))
    }

    @Test fun notWhileTheRecorderRetries() {
        for (l in listOf(LinkStatus.LOST, LinkStatus.CONNECTING, LinkStatus.CONNECTED))
            assertFalse("$l", AutoConnect.shouldOpen(l, 60_000, live))
    }

    @Test fun waitsTwoSeconds() {
        assertFalse(AutoConnect.shouldOpen(LinkStatus.DISCONNECTED, 1_999, live))
    }

    @Test fun neverLeavesNonLiveScreens() {
        for (r in listOf(Screen.Connect.route, Screen.Export.route, Screen.Experimental.route, Screen.Settings.route, "van/{id}", null))
            assertFalse("$r", AutoConnect.shouldOpen(LinkStatus.DISCONNECTED, 10_000, r))
    }
}
