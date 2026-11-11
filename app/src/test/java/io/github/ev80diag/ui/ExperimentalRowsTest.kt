package io.github.ev80diag.ui

import io.github.ev80diag.pipeline.RecorderState
import io.github.ev80diag.signals.SignalStatus
import io.github.ev80diag.signals.SignalTable
import io.github.ev80diag.ui.screen.ExperimentalRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperimentalRowsTest {
    @Test fun onlyNonVerified_unknownFirst() {
        val rows = ExperimentalRows.build(RecorderState(decoded = mapOf("bms_stage_200b1" to 7.0)))
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.none { it.def.status == SignalStatus.VERIFIED })
        val statuses = rows.map { it.def.status }
        assertEquals("unknown rows come before probable ones", statuses.sortedBy { it != SignalStatus.UNKNOWN }, statuses)
        assertEquals(7.0, rows.first { it.def.key == "bms_stage_200b1" }.value!!, 0.0)
    }

    @Test fun specUnknowns_arePresent() {
        val keys = SignalTable.all.filter { it.status == SignalStatus.UNKNOWN }.map { it.canId to it.startByte }
        assertTrue(0x200 to 1 in keys); assertTrue(0x550 to 7 in keys)
    }
}
