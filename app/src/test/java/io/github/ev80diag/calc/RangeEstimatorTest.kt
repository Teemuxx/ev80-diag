package io.github.ev80diag.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RangeEstimatorTest {
    @Test fun range_fromBmsSoc_toDashZero() {
        // (80 - 10.7) × 0.47 kWh = 32.57 kWh at 25 kWh/100 km = 130.3 km
        assertEquals(130.3, RangeEstimator.rangeKm(80.0, 25.0)!!, 0.1)
    }

    @Test fun belowReserve_isZero() {
        assertEquals(0.0, RangeEstimator.rangeKm(9.0, 25.0)!!, 0.0)
    }

    @Test fun noRange_withoutSocOrAPlausibleConsumption() {
        assertNull(RangeEstimator.rangeKm(null, 25.0))
        assertNull(RangeEstimator.rangeKm(80.0, null))
        assertNull(RangeEstimator.rangeKm(80.0, 2.0))
        assertNull(RangeEstimator.rangeKm(80.0, -10.0))
    }

    @Test fun prior_needs50kmOfStoredDrives() {
        assertEquals(25.0, RangeEstimator.prior(49.0, 12.0), 0.0)
        assertEquals(24.5, RangeEstimator.prior(400.0, 98.0), 0.001)
    }

    @Test fun consumption_movesAQuarterTowardTheTrail_rampedOver40km() {
        assertEquals(24.5, RangeEstimator.consumption(24.5, null, 0.0), 0.0)
        // 40 km at 32.5: 24.5 + 0.25 × 8 = 26.5
        assertEquals(26.5, RangeEstimator.consumption(24.5, 32.5, 40.0), 0.001)
        // 10 km at 32.5: a quarter of the ramp
        assertEquals(25.0, RangeEstimator.consumption(24.5, 32.5, 10.0), 0.001)
    }
}
