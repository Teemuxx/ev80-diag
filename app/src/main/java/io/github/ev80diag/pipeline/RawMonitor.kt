package io.github.ev80diag.pipeline

import java.util.TreeMap

/** One CAN ID on the raw monitor: its latest payload, how often it arrives, and what differs from the baseline. */
data class MonitorRow(val id: Int, val data: ByteArray, val hz: Double, val changed: BooleanArray, val isNew: Boolean)

/**
 * Experimental screen (spec §5.9): the latest bytes of every ID. After [setBaseline] (a mark does that too), bytes that
 * differ from the baseline and IDs that were not there are flagged, like `can_live.py`. Without a baseline nothing is flagged.
 */
class RawMonitor(private val windowMs: Long = 5_000) {
    private class Entry(var data: ByteArray) { val times = ArrayDeque<Long>() }

    private val live = TreeMap<Int, Entry>()
    private var baseline: Map<Int, ByteArray>? = null

    fun onFrame(id: Int, data: ByteArray, tsMs: Long) {
        val e = live.getOrPut(id) { Entry(data) }
        e.data = data.copyOf()                                 // sources may reuse their buffers
        e.times.addLast(tsMs)
        while (e.times.size > 1 && e.times.first() < tsMs - windowMs) e.times.removeFirst()
    }

    fun setBaseline() { baseline = live.mapValues { it.value.data.copyOf() } }

    fun clear() { live.clear(); baseline = null }

    fun rows(nowMs: Long): List<MonitorRow> {
        val base = baseline
        return live.map { (id, e) ->
            val b = base?.get(id)
            val changed = BooleanArray(e.data.size) { i -> b != null && (i >= b.size || e.data[i] != b[i]) }
            val recent = e.times.count { it >= nowMs - windowMs }
            MonitorRow(id, e.data, recent * 1000.0 / windowMs, changed, isNew = base != null && b == null)
        }
    }
}
