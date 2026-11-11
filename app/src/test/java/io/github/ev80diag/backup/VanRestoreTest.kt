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

    private class Calls { val deleted = ArrayList<Long>(); val renamed = ArrayList<Pair<Long, String>>() }

    private fun after(result: RestoreResult, replace: ProfileEntity?, c: Calls) = runBlocking {
        VanRestore.afterRead(result, replace, { c.deleted.add(it) }, { id, name -> c.renamed.add(id to name) })
    }

    @Test fun corruptBundle_partialVanRemoved_oldKept() {
        val c = Calls()
        val r = after(RestoreResult.Failed(RestoreError.CORRUPT, 50), van(2, "ET"), c)
        assertEquals(RestoreResult.Failed(RestoreError.CORRUPT, 50), r)
        assertEquals(listOf(50L), c.deleted)         // only the half-restored van, never the one to be replaced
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
}
