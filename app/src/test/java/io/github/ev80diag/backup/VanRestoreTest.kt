package io.github.ev80diag.backup

import io.github.ev80diag.data.store.ProfileEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VanRestoreTest {
    private fun van(id: Long, name: String) = ProfileEntity(id = id, name = name, createdMs = 1)

    @Test fun conflict_matchesNameIgnoringCase() {
        val vans = listOf(van(1, "Lytee"), van(2, "ET"))
        assertEquals(2L, VanRestore.conflict(vans, "  et ")?.id)
    }

    @Test fun conflict_none() = assertNull(VanRestore.conflict(listOf(van(1, "Lytee")), "ET"))

    @Test fun uniqueName_countsUp() {
        val vans = listOf(van(1, "ET"), van(2, "ET (2)"))
        assertEquals("ET (3)", VanRestore.uniqueName(vans, "ET"))
        assertEquals("Lytee", VanRestore.uniqueName(vans, "Lytee"))
    }

    private class Calls { val deleted = ArrayList<Long>(); val renamed = ArrayList<Pair<Long, String>>(); val filesOf = ArrayList<Long>() }

    private fun after(result: RestoreResult, replace: ProfileEntity?, c: Calls) = runBlocking {
        VanRestore.afterRead(result, replace, { c.deleted.add(it) }, { id, name -> c.renamed.add(id to name) }, { c.filesOf.add(it) })
    }

    @Test fun corruptBundle_partialVanRemoved_oldKept() {
        val c = Calls()
        val r = after(RestoreResult.Failed(RestoreError.CORRUPT, 50), van(2, "ET"), c)
        assertEquals(RestoreResult.Failed(RestoreError.CORRUPT, 50), r)
        assertEquals(listOf(50L), c.deleted)         // only the half-restored van, never the one to be replaced
        assertEquals("its half-copied files too (review #3)", listOf(50L), c.filesOf)
        assertEquals(emptyList<Pair<Long, String>>(), c.renamed)
    }

    @Test fun failedBeforeAnyVan_deletesNothing() {
        val c = Calls()
        after(RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null), null, c)
        assertEquals(emptyList<Long>(), c.deleted)
    }

    @Test fun ok_withReplace_oldDeletedAndNewTakesItsName() {
        val c = Calls()
        val r = after(RestoreResult.Ok(50, 7), van(2, "ET"), c)
        assertEquals(RestoreResult.Ok(50, 7), r)
        assertEquals(listOf(2L), c.deleted)
        assertEquals(listOf(50L to "ET"), c.renamed)
    }

    @Test fun ok_withoutReplace_touchesNothing() {
        val c = Calls()
        after(RestoreResult.Ok(50, 7), null, c)
        assertEquals(emptyList<Long>(), c.deleted); assertEquals(emptyList<Pair<Long, String>>(), c.renamed)
    }

    /** Review #3: files copied for a van that never finished are found by their prefix, and only those. */
    @Test fun restoredFiles_onlyThatVansPrefix() {
        val d1 = java.nio.file.Files.createTempDirectory("sessions").toFile(); val d2 = java.nio.file.Files.createTempDirectory("photos").toFile()
        val mine = listOf(java.io.File(d1, "restored_5_s3_can.log.gz"), java.io.File(d2, "restored_5_m_1.jpg"))
        val others = listOf(java.io.File(d1, "restored_50_s3_can.log.gz"), java.io.File(d1, "ev80_20261109_1143_charge_attempt_14.log.gz"))
        (mine + others).forEach { it.writeText("x") }
        assertEquals(mine.toSet(), VanRestore.restoredFiles(listOf(d1, d2), 5).toSet())
    }

    /** Review #2: the app was killed during a restore: on the next start that van and its files go, nothing else. */
    @Test fun recoverOnStart_removesTheUnfinishedVan() = runBlocking {
        val c = Calls()
        assertEquals(false, VanRestore.recoverOnStart(-1, { c.deleted.add(it) }, { c.filesOf.add(it) }))
        assertEquals(true, VanRestore.recoverOnStart(7, { c.deleted.add(it) }, { c.filesOf.add(it) }))
        assertEquals(listOf(7L), c.deleted); assertEquals(listOf(7L), c.filesOf)
    }
}
