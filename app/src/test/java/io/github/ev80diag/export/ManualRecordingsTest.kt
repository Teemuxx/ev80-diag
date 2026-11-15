package io.github.ev80diag.export

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualRecordingsTest {
    private val dir: File = Files.createTempDirectory("manual").toFile()

    @Test fun list_newestFirst_logsOnly() {
        File(dir, "ev80_raw_20261115_101500.log.gz").writeText("a")
        File(dir, "ev80_raw_20261115_101500.marks").writeText("m")
        File(dir, "ev80_raw_20261115_120000.log.gz").writeText("b")
        assertEquals(listOf("ev80_raw_20261115_120000.log.gz", "ev80_raw_20261115_101500.log.gz"), ManualRecordings.list(dir).map { it.name })
        assertTrue(ManualRecordings.list(File(dir, "missing")).isEmpty())
    }

    @Test fun zip_holdsLogAndMarks() {
        val log = File(dir, "ev80_raw_20261115_101500.log.gz").apply { writeBytes(byteArrayOf(31, -117, 8)) }
        File(dir, "ev80_raw_20261115_101500.marks").writeText("(1.0) MARK relay closed\n")
        val out = ManualRecordings.zip(log, File(dir, "out.zip"))
        ZipFile(out).use { z ->
            assertArrayEquals(byteArrayOf(31, -117, 8), z.getInputStream(z.getEntry("can.log.gz")).readBytes())
            assertEquals("(1.0) MARK relay closed\n", z.getInputStream(z.getEntry("session.marks")).reader().readText())
        }
    }

    @Test fun zip_withoutMarks() {
        val log = File(dir, "ev80_raw_20261115_120000.log.gz").apply { writeBytes(byteArrayOf(1)) }
        ZipFile(ManualRecordings.zip(log, File(dir, "o.zip"))).use { z -> assertNull(z.getEntry("session.marks")) }
    }

    @Test fun delete_removesLogAndMarks() {
        val log = File(dir, "ev80_raw_20261115_101500.log.gz").apply { writeText("a") }
        val marks = File(dir, "ev80_raw_20261115_101500.marks").apply { writeText("m") }
        ManualRecordings.delete(log)
        assertTrue(!log.exists() && !marks.exists())
    }
}
