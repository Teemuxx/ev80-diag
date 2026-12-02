package io.github.ev80diag.ui.tiles

import io.github.ev80diag.R
import io.github.ev80diag.calc.DrivePoint
import io.github.ev80diag.calc.DriveSnapshot
import io.github.ev80diag.data.store.DriveTotals
import io.github.ev80diag.pipeline.RecorderState
import io.github.ev80diag.ui.screen.LiveThresholds
import io.github.ev80diag.ui.screen.LiveUiBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileValuesTest {
    private val none = DriveTotals(0.0, 0.0)
    private fun ctx(state: RecorderState = RecorderState(), sinceCharge: DriveTotals = none, allTime: DriveTotals = none,
                    lastDrive: DriveTotals? = null) =
        TileContext(LiveUiBuilder.build(state, 25.0, LiveThresholds()), state, sinceCharge, allTime, lastDrive, java.util.Locale.US)

    @Test fun consSinceCharge_includesOpenDrive() {
        val st = RecorderState(drive = DriveSnapshot(2.0, 0.6, null, null))
        val t = TileValues.of(TileSpec(TileKind.CONS_SINCE_CHARGE), ctx(st, sinceCharge = DriveTotals(10.0, 3.0)))
        assertEquals("30.0", t.value)
        assertEquals("12", t.sub!!.arg)
    }

    @Test fun cons_nullBelow1km() {
        assertEquals("–", TileValues.of(TileSpec(TileKind.CONS_ALL_TIME), ctx(allTime = DriveTotals(0.5, 0.2))).value)
    }

    @Test fun consSession_openDrive_orTheLastOne() {
        val open = TileValues.of(TileSpec(TileKind.CONS_SESSION), ctx(RecorderState(drive = DriveSnapshot(4.0, 1.0, null, null)), lastDrive = DriveTotals(50.0, 12.0)))
        assertEquals("25.0", open.value); assertEquals(R.string.tile_cons_km, open.sub!!.res)
        val last = TileValues.of(TileSpec(TileKind.CONS_SESSION), ctx(lastDrive = DriveTotals(50.0, 12.0)))
        assertEquals("24.0", last.value)
        assertEquals(R.string.tile_cons_last_drive, last.sub!!.res); assertEquals("50", last.sub!!.arg)
        assertEquals("–", TileValues.of(TileSpec(TileKind.CONS_SESSION), ctx()).value)
    }

    @Test fun consLastMinutes_overTheMinuteCheckpoints() {
        val pts = (0..20).map { DrivePoint(it * 60_000L, it * 0.6, it * 0.15) }     // 36 km/h, 25 kWh/100 km
        val st = RecorderState(drive = DriveSnapshot(12.0, 3.0, null, null, now = pts.last(), minutePoints = pts))
        val t = TileValues.of(TileSpec(TileKind.CONS_LAST_MIN, minutes = 5), ctx(st))
        assertEquals("25.0", t.value); assertEquals("3.0", t.sub!!.arg)
        assertEquals("–", TileValues.of(TileSpec(TileKind.CONS_LAST_MIN, minutes = 5), ctx()).value)
    }

    @Test fun rangeTile_showsBandAndDash() {
        val st = RecorderState(decoded = mapOf("soc_bms" to 60.7, "range_dash_km" to 105.0))
        val t = TileValues.of(TileSpec(TileKind.RANGE_APP), ctx(st))
        assertEquals("94 km", t.value)                                       // 50 points × 0.47 kWh / 25 kWh × 100
        assertEquals(R.string.live_range_band_dash, t.sub!!.res)
        assertEquals("56–108", t.sub!!.arg); assertEquals("105", t.sub!!.arg2)
    }

    @Test fun cellsMinMax() {
        val st = RecorderState(decoded = mapOf("cell_min_mv" to 3271.0, "cell_max_mv" to 3302.0))
        val t = TileValues.of(TileSpec(TileKind.CELLS_MIN_MAX), ctx(st))
        assertEquals("3.271 / 3.302", t.value)
        assertEquals("31", t.sub!!.arg)
    }

    @Test fun everyKind_hasText() {
        for (k in TileKind.entries) {
            val t = TileValues.of(TileSpec(k, minutes = 15), ctx())
            assertTrue("$k", t.value.isNotEmpty())
        }
    }

    @Test fun signalTile_formatsWithUnit() {
        val st = RecorderState(decoded = mapOf("dc_link_v" to 344.2))
        assertEquals("344.2 V", TileValues.of(TileSpec(TileKind.SIGNAL, key = "dc_link_v"), ctx(st)).value)
    }

    @Test fun signalTile_missingValue_dash() {
        assertEquals("–", TileValues.of(TileSpec(TileKind.SIGNAL, key = "dc_link_v"), ctx()).value)
    }

    @Test fun signalTile_gearAndFlags() {
        val st = RecorderState(decoded = mapOf("gear" to 5.0, "hv_flags" to 13.0))
        assertEquals("D", TileValues.of(TileSpec(TileKind.SIGNAL, key = "gear"), ctx(st)).value)
        assertEquals("0x0D", TileValues.of(TileSpec(TileKind.SIGNAL, key = "hv_flags"), ctx(st)).value)
    }
}
