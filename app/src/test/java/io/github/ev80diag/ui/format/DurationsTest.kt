package io.github.ev80diag.ui.format

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationsTest {
    @Test fun hoursMinutes_formats() {
        assertEquals("0:00", hoursMinutes(0))
        assertEquals("0:04", hoursMinutes(3 * 60_000 + 40_000))     // 3.7 min
        assertEquals("1:05", hoursMinutes(65 * 60_000L))
        assertEquals("10:00", hoursMinutes(600 * 60_000L))
        assertEquals("0:00", hoursMinutes(-5_000))
    }
}
