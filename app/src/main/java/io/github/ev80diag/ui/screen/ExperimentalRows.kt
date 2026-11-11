package io.github.ev80diag.ui.screen

import io.github.ev80diag.pipeline.RecorderState
import io.github.ev80diag.signals.SignalStatus
import io.github.ev80diag.signals.SignalTable
import io.github.ev80diag.signals.SignalDef

/** Experimental screen: every signal that is not verified, unknown ones first, then by CAN ID. */
object ExperimentalRows {
    fun build(state: RecorderState, table: List<SignalDef> = SignalTable.all): List<DetailRow> =
        table.filter { it.status != SignalStatus.VERIFIED }
            .sortedWith(compareBy({ it.status != SignalStatus.UNKNOWN }, { it.canId }, { it.startByte }))
            .map { d -> DetailRow(d, state.decoded[d.key], state.raw[d.canId]?.joinToString(" ") { "%02X".format(it) }) }
}
