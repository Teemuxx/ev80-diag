package io.github.ev80diag.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveMetricsTest {
    /** 350 V, 50 A (17.5 kW), 36 km/h: one pack and one odometer frame per second. */
    private fun drive(seconds: Int, glitches: Boolean = false): DriveMetrics {
        val m = DriveMetrics()
        val odo0 = 57_509.9
        for (s in 0..seconds) {
            val t = 1_000_000L + s * 1_000L
            m.onPack(t, 350.0, 50.0)
            m.onOdometer(t + 500, odo0 + s * 0.01)
            if (glitches && s == 100) m.onOdometer(t + 600, 0.0)                 // wake frame
            if (glitches && s == 200) m.onOdometer(t + 600, odo0 + s * 0.01 - 1.0) // backwards
        }
        return m
    }

    @Test fun constantDrive() {
        val d = drive(600).snapshot()
        assertEquals(6.0, d.km, 0.01)
        assertEquals(2.917, d.kwh, 0.01)
        assertEquals(48.6, d.kwhPer100Now!!, 0.5)
        assertEquals(48.6, d.kwhPer100Recent!!, 0.5)
    }

    @Test fun odoZeroAndBackwards_ignored() {
        val d = drive(600, glitches = true).snapshot()
        assertEquals(6.0, d.km, 0.01)
        assertEquals(48.6, d.kwhPer100Now!!, 0.5)
    }

    @Test fun recent_nullBelow2km_thenOverUpTo40km() {
        val short = drive(150).snapshot()   // 1.5 km
        assertNull(short.kwhPer100Recent)
        assertNotNull(short.kwhPer100Now)
        val d = drive(400).snapshot()       // 4 km
        assertEquals(48.6, d.kwhPer100Recent!!, 0.5)
        assertEquals(4.0, d.recentKm, 0.02)
        assertEquals(40.0, drive(5000).snapshot().recentKm, 0.02)   // 50 km driven, window 40
    }

    @Test fun lastMinutes_overTheWindow_orFromTheStart() {
        // 10 min at 36 km/h and 17.5 kW, then 10 min at 36 km/h and 35 kW
        val m = DriveMetrics()
        for (s in 0..1200) {
            val t = 1_000_000L + s * 1_000L
            m.onPack(t, 350.0, if (s <= 600) 50.0 else 100.0)
            m.onOdometer(t + 500, 57_509.9 + s * 0.01)
        }
        val d = m.snapshot()
        val last5 = d.lastMinutes(5)
        assertEquals(97.2, last5.kwhPer100!!, 1.0)
        assertEquals(3.0, last5.km, 0.65)
        val last60 = d.lastMinutes(60)             // drive is 20 min old: from its start
        assertEquals(12.0, last60.km, 0.01)
        assertEquals(72.9, last60.kwhPer100!!, 1.0)
        assertTrue(d.minutePoints.size in 20..22)
    }

    @Test fun lastMinutes_noneWithoutDistance() {
        assertNull(drive(20).snapshot().lastMinutes(15).kwhPer100)    // 0.2 km
        assertNull(DriveMetrics().snapshot().lastMinutes(15).kwhPer100)
    }

    @Test fun nothing_belowFirst200m() {
        val d = drive(10).snapshot()    // 0.1 km
        assertNull(d.kwhPer100Now)
    }

    @Test fun standingStill_doesNotGrow() {
        val m = DriveMetrics()
        for (s in 0 until 20_000) { m.onPack(s * 200L, 350.0, 5.0); m.onOdometer(s * 200L + 100, 57_509.9) }   // ~1 h in READY at 5 Hz
        assertEquals(true, m.windowPoints <= 2)
    }
}
