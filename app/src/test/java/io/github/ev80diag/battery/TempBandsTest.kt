package io.github.ev80diag.battery

import org.junit.Assert.assertEquals
import org.junit.Test

class TempBandsTest {
    @Test fun bandEdges() {
        assertEquals(TempBand.FREEZING, TempBand.of(-20))
        assertEquals(TempBand.FREEZING, TempBand.of(0))
        assertEquals(TempBand.COLD, TempBand.of(1))
        assertEquals(TempBand.COLD, TempBand.of(5))
        assertEquals(TempBand.LIMITED, TempBand.of(6))
        assertEquals(TempBand.LIMITED, TempBand.of(7))
        assertEquals(TempBand.NORMAL, TempBand.of(8))
        assertEquals(TempBand.NORMAL, TempBand.of(30))
        assertEquals(TempBand.WARM, TempBand.of(31))
        assertEquals(TempBand.HOT, TempBand.of(41))
    }

    @Test fun fullCurrentStartsWhereNormalStarts() {
        assertEquals(TempBand.NORMAL.range.first, TempBand.FULL_CURRENT_FROM_C)
    }
}
