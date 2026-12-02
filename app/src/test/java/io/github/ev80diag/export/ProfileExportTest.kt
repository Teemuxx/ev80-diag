package io.github.ev80diag.export

import io.github.ev80diag.data.store.CellBlob
import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.ProfileEntity
import org.json.JSONObject
import io.github.ev80diag.data.store.SessionEntity
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileExportTest {
    private val dir: File = Files.createTempDirectory("all").toFile()

    private val sessions = listOf(
        SessionEntity(id = 2, profileId = 1, type = "DRIVE", outcome = "ENDED", startMs = 1_000, endMs = 61_000,
            adapterKind = "STN_BT", adapterName = "OBDLink LX", framesTotal = 452_025, distanceKm = 3.6, driveKwh = 1.24),
        SessionEntity(id = 3, profileId = 1, type = "CHARGE_AC", outcome = "ENDED", startMs = 70_000, endMs = null,
            chargerName = "Home, \"wallbox\"", chargedKwh = 0.26, adapterKind = "STN_BT"),
    )

    @Test fun sessionsCsv_oneRowPerSession() {
        val rows = ProfileExport.sessionsCsv(sessions).toList()
        assertEquals(ProfileExport.SESSIONS_HEADER, rows[0])
        assertEquals(3, rows.size)
        assertEquals("2,DRIVE,ENDED,1000,61000,,,3.6,1.24,STN_BT,OBDLink LX,452025,0", rows[1])
        assertEquals("3,CHARGE_AC,ENDED,70000,,\"Home, \"\"wallbox\"\"\",0.26,,,STN_BT,,0,0", rows[2])
    }

    /** Two sessions starting in the same minute get the same bundle name (phone, 2026-11-04: duplicate-entry crash). */
    @Test fun zip_sameBundleNameTwice_bothKept() {
        val a = File(dir, "a").apply { mkdirs() }.resolve("ev80_ET_20260910_1812_charge_ac.ev80").apply { writeBytes(byteArrayOf(1)) }
        val b = File(dir, "b").apply { mkdirs() }.resolve("ev80_ET_20260910_1812_charge_ac.ev80").apply { writeBytes(byteArrayOf(2)) }
        val out = ProfileExport.write(File(dir, "dup.zip"), "{}", ProfileExport.sessionsCsv(emptyList()), ProfileExport.marksCsv(emptyList()),
            listOf(4L to a, 5L to b), emptySequence())
        ZipFile(out).use { z ->
            assertArrayEquals(byteArrayOf(1), z.getInputStream(z.getEntry("sessions/4_ev80_ET_20260910_1812_charge_ac.ev80")).readBytes())
            assertArrayEquals(byteArrayOf(2), z.getInputStream(z.getEntry("sessions/5_ev80_ET_20260910_1812_charge_ac.ev80")).readBytes())
        }
    }

    private fun van(name: String = "ET", vin: String? = null) = ProfileEntity(id = 4, name = name, createdMs = 1_700_000_000_000, vin = vin,
        lastOdoKm = 57509.9, lastChargeKwh = 13024.0, lastSeenMs = 1_790_000_000_000)

    @Test fun profileJson_quotesName() {
        val j = ProfileExport.profileJson(van("ET \"blue\""), 160f, "0.3.0-dev", 42, 3)
        assertTrue(j, j.contains("\"profileName\": \"ET \\\"blue\\\"\""))
        assertTrue(j, j.contains("\"sessions\": 3"))
    }

    @Test fun profileJson_schema2_hasVanFields() {
        val j = JSONObject(ProfileExport.profileJson(van(vin = "LSHTEST0000000001"), 160f, "0.5.0", 42, 3))
        assertEquals(2, j.getInt("schema"))
        assertEquals("LSHTEST0000000001", j.getString("vin"))
        assertEquals(57509.9, j.getDouble("lastOdoKm"), 0.001)
        assertEquals(13024.0, j.getDouble("lastChargeKwh"), 0.001)
        assertEquals(1_790_000_000_000, j.getLong("lastSeenMs"))
        assertEquals(1_700_000_000_000, j.getLong("createdMs"))
        assertEquals(160.0, j.getDouble("capacityAh"), 0.001)
        assertTrue(j.isNull("notes"))
        val noVin = JSONObject(ProfileExport.profileJson(van(), null, "0.5.0", 0, 0))
        assertTrue(noVin.isNull("vin")); assertTrue(noVin.isNull("capacityAh"))
    }

    @Test fun marksCsv_hasPhotoColumn() {
        val rows = ProfileExport.marksCsv(listOf(MarkEntity(1, 1, 2, 9_000, "dash", photoPath = "/x/photos/m_1.jpg"),
            MarkEntity(2, 1, null, 9_500, "none"), MarkEntity(3, 1, 2, 9_900, "said", audioPath = "/x/audio/m_3.m4a"))).toList()
        assertEquals("ts_ms,session_id,text,photo,audio", rows[0])
        assertEquals("9000,2,dash,m_1.jpg,", rows[1])
        assertEquals("9500,,none,,", rows[2])
        assertEquals("9900,2,said,,m_3.m4a", rows[3])
    }

    @Test fun write_includesPhotos() {
        val photo = File(dir, "m_1.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val out = ProfileExport.write(File(dir, "p.zip"), "{}", emptySequence(), emptySequence(), emptyList(), emptySequence(), listOf(photo))
        ZipFile(out).use { z -> assertArrayEquals(byteArrayOf(9, 8, 7), z.getInputStream(z.getEntry("photos/m_1.jpg")).readBytes()) }
    }

    @Test fun cellsCsv_104Columns() {
        val mv = IntArray(104) { 3300 + it }
        val rows = ProfileExport.cellsCsv(listOf(CellSnapshotEntity(1, 5_000, CellBlob.pack(mv), charging = true))).toList()
        val header = rows[0].split(',')
        assertEquals(listOf("ts_ms", "charging", "c1"), header.take(3))
        assertEquals("c104", header.last()); assertEquals(106, header.size)
        val row = rows[1].split(',')
        assertEquals("5000", row[0]); assertEquals("1", row[1]); assertEquals("3300", row[2]); assertEquals("3403", row[105])
    }

    @Test fun zip_holdsEverything() {
        val bundle = File(dir, "ev80_ET_20261103_1950_drive.ev80").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val out = ProfileExport.write(File(dir, "all.zip"), "{\"profileName\": \"ET\"}",
            ProfileExport.sessionsCsv(sessions), ProfileExport.marksCsv(listOf(MarkEntity(1, 1, 2, 9_000, "range dropped, 120 km"))),
            listOf(2L to bundle), sequenceOf(ProfileExport.CELLS_HEADER, "5000,0"))
        ZipFile(out).use { z ->
            val names = z.entries().toList().map { it.name }
            assertEquals(listOf("profile.json", "sessions.csv", "marks.csv", "sessions/2_ev80_ET_20261103_1950_drive.ev80", "cells.csv.gz"), names)
            assertEquals(listOf("ts_ms,session_id,text,photo,audio", "9000,2,\"range dropped, 120 km\",,"),
                z.getInputStream(z.getEntry("marks.csv")).reader().readLines())
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), z.getInputStream(z.getEntry("sessions/2_ev80_ET_20261103_1950_drive.ev80")).readBytes())
            assertTrue(z.getInputStream(z.getEntry("profile.json")).reader().readText().contains("\"ET\""))
            val cells = GZIPInputStream(z.getInputStream(z.getEntry("cells.csv.gz"))).reader().readLines()
            assertEquals(listOf(ProfileExport.CELLS_HEADER, "5000,0"), cells)
        }
    }
}
