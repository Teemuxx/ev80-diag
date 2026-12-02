package io.github.ev80diag.ui.tiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileLayoutTest {
    private val def = TileLayout.LIVE_DEFAULT

    @Test fun liveDefault_isTheSixOf0_5sLive_withBmsSoc() {
        assertEquals(def, TileLayout.decode(null))
        assertEquals(listOf(TileKind.SOC_BMS, TileKind.RANGE_APP, TileKind.SPEED, TileKind.CONS_NOW, TileKind.V12, TileKind.TEMP_BATT_AVG),
            def.map { it.kind })
    }

    @Test fun roundTrip_withMinutesAndSignal() {
        val layout = def.toMutableList().also {
            it[3] = TileSpec(TileKind.CONS_LAST_MIN, minutes = 15)
            it[4] = TileSpec(TileKind.SIGNAL, key = "dc_link_v")
        }
        val text = TileLayout.encode(layout)
        assertEquals("CONS_LAST_MIN:15", text.split(';')[3])
        assertEquals("SIGNAL:dc_link_v", text.split(';')[4])
        assertEquals(layout, TileLayout.decode(text))
    }

    @Test fun corruptLayout_fallsBackPerSlot() {
        val l = TileLayout.decode("SOC_APP;NO_SUCH_TILE;SPEED")
        assertEquals(6, l.size)
        assertEquals(TileKind.SOC_APP, l[0].kind)
        assertEquals(def[1], l[1])
        assertEquals(TileKind.SPEED, l[2].kind)
        for (i in 3 until 6) assertEquals(def[i], l[i])
    }

    /** Removed kinds (TEMP_MOTOR in 0.4, CONS_PERIOD in 0.6) fall back in their slot. */
    @Test fun decode_removedKinds_fallBack() {
        val l = TileLayout.decode("TEMP_MOTOR;CONS_PERIOD:1000:2000;SPEED")
        assertEquals(def[0], l[0]); assertEquals(def[1], l[1])
        assertEquals(TileKind.SPEED, l[2].kind)
        assertTrue(TileKind.entries.none { it.name == "TEMP_MOTOR" || it.name == "CONS_PERIOD" })
    }

    @Test fun minutesOutOfRange_fallsBack() {
        assertEquals(def[0], TileLayout.decode("CONS_LAST_MIN:0")[0])
        assertEquals(def[0], TileLayout.decode("CONS_LAST_MIN:601")[0])
        assertEquals(def[0], TileLayout.decode("CONS_LAST_MIN:x")[0])
        assertEquals(600, TileLayout.decode("CONS_LAST_MIN:600")[0].minutes)
    }

    @Test fun signalTile_unknownKey_fallsBackToDefault() {
        assertEquals(def[0], TileLayout.decode("SIGNAL:no_such_signal")[0])
        assertEquals(def[0], TileLayout.decode("SIGNAL")[0])
    }

    /** The 8-tile layout of the removed Tiles screen (key "tiles") is not read: Live starts from its default. */
    @Test fun store_usesItsOwnKey() {
        val kv = io.github.ev80diag.data.MapKeyValue()
        kv.putString("tiles", "SPEED;SPEED;SPEED;SPEED;SPEED;SPEED;SPEED;SPEED")
        val store = TileLayoutStore(kv)
        assertEquals(def, store.load())
        val mine = def.reversed()
        store.save(mine)
        assertEquals(mine, store.load())
    }
}
