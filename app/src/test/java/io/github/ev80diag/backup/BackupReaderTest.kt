package io.github.ev80diag.backup

import io.github.ev80diag.data.store.CellBlob
import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.data.store.SampleEntity
import io.github.ev80diag.data.store.SessionEntity
import io.github.ev80diag.export.BundleWriter
import io.github.ev80diag.export.ProfileExport
import io.github.ev80diag.export.SessionExporter
import io.github.ev80diag.export.SessionMeta
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupReaderTest {
    private val dir: File = Files.createTempDirectory("backup").toFile()
    private val tmp = File(dir, "tmp").apply { mkdirs() }

    class FakeSink(val root: File) : RestoreSink {
        var profile: ProfileEntity? = null
        var capacity: Float? = null
        val sessions = ArrayList<SessionEntity>()
        val samples = ArrayList<SampleEntity>()
        val sampleBatches = ArrayList<Int>()
        val marks = ArrayList<MarkEntity>()
        val cells = ArrayList<CellSnapshotEntity>()
        override suspend fun profile(p: ProfileEntity, capacityAh: Float?): Long { profile = p; capacity = capacityAh; return 50 }
        override suspend fun session(s: SessionEntity): Long { sessions.add(s); return 100L + sessions.size }
        override suspend fun samples(batch: List<SampleEntity>) { sampleBatches.add(batch.size); samples.addAll(batch) }
        override suspend fun mark(m: MarkEntity) { marks.add(m) }
        override suspend fun cells(batch: List<CellSnapshotEntity>) { cells.addAll(batch) }
        override fun file(name: String) = File(root, name).also { it.parentFile.mkdirs() }
        override fun photoFile(name: String) = File(root, "photos/$name").also { it.parentFile.mkdirs() }
        override fun audioFile(name: String) = File(root, "audio/$name").also { it.parentFile.mkdirs() }
    }

    private val van = ProfileEntity(id = 4, name = "ET", createdMs = 1_700_000_000_000, vin = "LSHTEST0000000001",
        lastOdoKm = 57509.9, lastChargeKwh = 13024.0, lastSeenMs = 1_790_000_000_000)
    private val drive = SessionEntity(id = 2, profileId = 4, type = "DRIVE", outcome = "ENDED", startMs = 1_000, endMs = 61_000,
        adapterKind = "STN_BT", adapterName = "OBDLink LX", framesTotal = 452_025, distanceKm = 3.6, driveKwh = 1.24)
    private val charge = SessionEntity(id = 3, profileId = 4, type = "CHARGE_AC", outcome = "COMPLETE", startMs = 70_000, endMs = 99_000,
        chargerName = "Ionity, A7", chargedKwh = 0.26, adapterKind = "GS_USB", droppedFrames = 3, framesTotal = 10)
    private val rawBytes = byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 1, 2, 3)

    private fun samples(sessionId: Long, n: Int) = List(n) { i ->
        SampleEntity(sessionId, 1_000L + i * 1000, packV = 350.5 + i, packA = if (i % 2 == 0) -80.4 else null, socBms = 55.5,
            insulationKOhm = 1930.0, energyKwh = 30.25 + i)
    }

    private fun meta(s: SessionEntity) = SessionMeta(appVersion = "0.5.0", adapter = "x", timestampResolutionMs = 200, type = s.type,
        outcome = s.outcome, startMs = s.startMs, endMs = s.endMs, chargerName = s.chargerName, chargedKwh = s.chargedKwh,
        framesTotal = s.framesTotal, droppedFrames = s.droppedFrames, profileName = "ET")

    /** A backup made by the real writers; [sampleCount] samples in the drive. */
    private fun backup(sampleCount: Int = 3, schemaJson: String? = null, mutate: (ZipOutputStream.() -> Unit)? = null): File {
        val raw = File(dir, "raw.log.gz").apply { writeBytes(rawBytes) }
        val marksFile = File(dir, "s.marks").apply { writeText("(1.0) MARK x\n") }
        val photo = File(dir, "m_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val voice = File(dir, "m_2.m4a").apply { writeBytes(byteArrayOf(7, 7, 7)) }
        val b2 = BundleWriter.write(File(dir, "b2.ev80"), meta(drive), null, null, SessionExporter.samplesCsv(samples(2, sampleCount)))
        val b3 = BundleWriter.write(File(dir, "b3.ev80"), meta(charge), raw, marksFile, SessionExporter.samplesCsv(samples(3, 2)))
        val marks = listOf(MarkEntity(1, 4, 3, 75_000, "dash, \"range\"", photoPath = photo.path), MarkEntity(2, 4, null, 80_000, "loose", audioPath = voice.path))
        val cells = listOf(CellSnapshotEntity(4, 5_000, CellBlob.pack(IntArray(104) { 3300 + it }), true),
            CellSnapshotEntity(4, 15_000, CellBlob.pack(IntArray(104) { 3400 - it }), false))
        return ProfileExport.write(File(dir, "all.zip"), schemaJson ?: ProfileExport.profileJson(van, 160f, "0.5.0", 5, 2),
            ProfileExport.sessionsCsv(listOf(drive, charge)), ProfileExport.marksCsv(marks), listOf(2L to b2, 3L to b3),
            ProfileExport.cellsCsv(cells), listOf(photo), listOf(voice))
    }

    private fun read(zip: File, sink: FakeSink = FakeSink(File(dir, "out"))) = runBlocking { BackupReader.read(zip, sink, tmp) } to sink

    @Test fun roundTrip_allRowsAndFiles() {
        val (result, sink) = read(backup())
        assertEquals(RestoreResult.Ok(50, 2), result)
        assertEquals("LSHTEST0000000001", sink.profile!!.vin); assertEquals(57509.9, sink.profile!!.lastOdoKm!!, 0.0)
        assertEquals(1_700_000_000_000, sink.profile!!.createdMs); assertEquals(160f, sink.capacity)
        val d = sink.sessions[0]; val c = sink.sessions[1]
        assertEquals(drive.copy(id = 0, profileId = 50), d.copy(rawLogPath = null, marksPath = null).copy(id = 0))
        assertEquals(charge.copy(id = 0, profileId = 50), c.copy(rawLogPath = null, marksPath = null).copy(id = 0))
        assertNull(d.rawLogPath); assertNull(d.marksPath)
        assertArrayEquals(rawBytes, File(c.rawLogPath!!).readBytes())
        assertEquals("(1.0) MARK x\n", File(c.marksPath!!).readText())
        assertEquals(samples(101, 3) + samples(102, 2), sink.samples)
        assertEquals(listOf(75_000L, 80_000L), sink.marks.map { it.tsMs })
        assertEquals(listOf<Long?>(102L, null), sink.marks.map { it.sessionId })
        assertEquals("dash, \"range\"", sink.marks[0].text)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), File(sink.marks[0].photoPath!!).readBytes())
        assertNull(sink.marks[1].photoPath)
        assertNull(sink.marks[0].audioPath)
        assertArrayEquals(byteArrayOf(7, 7, 7), File(sink.marks[1].audioPath!!).readBytes())
        assertEquals(listOf(5_000L, 15_000L), sink.cells.map { it.tsMs })
        assertEquals(listOf(true, false), sink.cells.map { it.charging })
        assertEquals(3300 + 103, CellBlob.unpack(sink.cells[0].mv)[103]); assertEquals(3400, CellBlob.unpack(sink.cells[1].mv)[0])
        assertTrue(tmp.listFiles()!!.isEmpty())
    }

    @Test fun chargerNameWithComma_survives() {
        val (_, sink) = read(backup())
        assertEquals("Ionity, A7", sink.sessions[1].chargerName)
    }

    @Test fun schema1_restoresWithEmptyVanFields() {
        val schema1 = "{\n  \"schema\": 1,\n  \"appVersion\": \"0.4.0\",\n  \"profileName\": \"ET\",\n  \"exportedMs\": 5,\n  \"sessions\": 2\n}\n"
        val (result, sink) = read(backup(schemaJson = schema1))
        assertTrue(result is RestoreResult.Ok)
        assertEquals("ET", sink.profile!!.name); assertNull(sink.profile!!.vin); assertNull(sink.profile!!.lastOdoKm); assertNull(sink.capacity)
        assertEquals(2, sink.sessions.size)
    }

    @Test fun newerSchema_refused_sinkUntouched() {
        val (result, sink) = read(backup(schemaJson = "{\"schema\": 3, \"profileName\": \"ET\"}"))
        assertEquals(RestoreResult.Failed(RestoreError.NEWER_SCHEMA, null), result)
        assertNull(sink.profile); assertTrue(sink.sessions.isEmpty())
    }

    @Test fun notAZip_orNoProfileJson_notABackup() {
        val junk = File(dir, "junk.zip").apply { writeText("hello") }
        assertEquals(RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null), read(junk).first)
        val other = File(dir, "other.zip")
        ZipOutputStream(other.outputStream()).use { it.putNextEntry(ZipEntry("readme.txt")); it.write(1); it.closeEntry() }
        val (result, sink) = read(other)
        assertEquals(RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null), result)
        assertNull(sink.profile)
    }

    @Test fun samples_arriveInBatchesOf1000() {
        val (_, sink) = read(backup(sampleCount = 2_500))
        assertEquals(listOf(1000, 1000, 500, 2), sink.sampleBatches)
    }

    @Test fun corruptBundle_failedWithProfileId() {
        val good = backup()
        val broken = File(dir, "broken.zip")
        ZipFile(good).use { z ->
            ZipOutputStream(broken.outputStream()).use { out ->
                for (e in z.entries()) {
                    out.putNextEntry(ZipEntry(e.name))
                    val bytes = z.getInputStream(e).readBytes()
                    out.write(if (e.name.startsWith("sessions/3_")) bytes.copyOf(bytes.size / 2) else bytes)   // second bundle cut in half
                    out.closeEntry()
                }
            }
        }
        val (result, _) = read(broken)
        assertEquals(RestoreResult.Failed(RestoreError.CORRUPT, 50), result)
    }

    @Test fun nameOverride_usedForTheNewVan() {
        val sink = FakeSink(File(dir, "out"))
        runBlocking { BackupReader.read(backup(), sink, tmp, nameOverride = "ET (2)") }
        assertEquals("ET (2)", sink.profile!!.name)
    }

    @Test fun peekName_readsOnlyTheName() {
        assertEquals("ET", BackupReader.peekName(backup()))
        assertNull(BackupReader.peekName(File(dir, "junk.zip").apply { writeText("x") }))
        // a blank name restores as "EV80": the question before the restore must name the same
        assertEquals("EV80", BackupReader.peekName(backup(schemaJson = "{\"schema\": 2, \"profileName\": \"\"}")))
        assertFalse(tmp.listFiles()!!.isNotEmpty())
    }

    /** Review #2: a cancelled restore (activity gone, app stopping) must not be reported as a damaged backup and cleaned up halfway. */
    @Test fun cancellation_isPassedOn_notTurnedIntoCorrupt() {
        val sink = object : RestoreSink by FakeSink(File(dir, "out")) {
            override suspend fun samples(batch: List<SampleEntity>) = throw kotlinx.coroutines.CancellationException("activity gone")
        }
        var thrown: Throwable? = null
        try { runBlocking { BackupReader.read(backup(), sink, tmp) } } catch (e: Throwable) { thrown = e }
        assertTrue("got $thrown", thrown is kotlinx.coroutines.CancellationException)
    }
}
