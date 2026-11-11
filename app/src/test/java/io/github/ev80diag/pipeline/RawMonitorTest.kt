package io.github.ev80diag.pipeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RawMonitorTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun noBaseline_nothingHighlighted() {
        val m = RawMonitor()
        m.onFrame(0x550, bytes(1, 2, 3, 4, 5, 6, 7, 8), 1_000)
        m.onFrame(0x200, bytes(6, 0), 1_100)
        val rows = m.rows(1_200)
        assertEquals(listOf(0x200, 0x550), rows.map { it.id })          // sorted by id
        assertTrue(rows.none { it.isNew || it.changed.any { c -> c } })
    }

    @Test fun baseline_thenByteChange_flagsThatByteOnly() {
        val m = RawMonitor()
        m.onFrame(0x550, bytes(1, 2, 3, 4, 5, 6, 7, 8), 1_000)
        m.setBaseline()
        m.onFrame(0x550, bytes(1, 2, 3, 4, 5, 6, 7, 9), 1_100)
        val row = m.rows(1_200).single()
        assertEquals(listOf(false, false, false, false, false, false, false, true), row.changed.toList())
        assertFalse(row.isNew)
        assertArrayEquals(bytes(1, 2, 3, 4, 5, 6, 7, 9), row.data)
    }

    @Test fun baseline_thenNewId_isNew() {
        val m = RawMonitor()
        m.onFrame(0x550, bytes(1), 1_000)
        m.setBaseline()
        m.onFrame(0x7E8, bytes(2, 3), 1_100)
        val rows = m.rows(1_200).associateBy { it.id }
        assertTrue(rows.getValue(0x7E8).isNew); assertFalse(rows.getValue(0x550).isNew)
    }

    @Test fun hz_overLast5s() {
        val m = RawMonitor()
        for (i in 0 until 50) m.onFrame(0x300, bytes(0), i * 100L)       // 10 Hz for 5 s
        assertEquals(10.0, m.rows(5_000).single().hz, 0.5)
        assertEquals(0.0, m.rows(60_000).single().hz, 0.0)               // silent for a minute
    }

    @Test fun dlcChange_extraBytesCountAsChanged() {
        val m = RawMonitor()
        m.onFrame(0x321, bytes(1, 2), 1_000)
        m.setBaseline()
        m.onFrame(0x321, bytes(1, 2, 3), 1_100)
        assertEquals(listOf(false, false, true), m.rows(1_200).single().changed.toList())
    }

    @Test fun baselineIsACopy_laterFramesDontChangeIt() {
        val m = RawMonitor()
        val buf = bytes(1, 1)
        m.onFrame(0x100, buf, 1_000)
        m.setBaseline()
        buf[0] = 9                                   // the source reuses its buffer
        m.onFrame(0x100, buf, 1_100)
        assertTrue(m.rows(1_200).single().changed[0])
    }

    @Test fun clear_forgetsEverything() {
        val m = RawMonitor()
        m.onFrame(0x100, bytes(1), 1_000); m.setBaseline(); m.clear()
        assertTrue(m.rows(1_100).isEmpty())
    }
}
