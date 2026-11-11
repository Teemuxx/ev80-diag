package io.github.ev80diag.profile

import io.github.ev80diag.data.store.ProfileEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstStartTest {
    private val name = "My EV80"
    private fun van(id: Long, n: String = name) = ProfileEntity(id = id, name = n, createdMs = 1)

    @Test fun freshInstall_needed() = assertTrue(FirstStart.needed(done = false, vans = listOf(van(1)), sessionCount = 0, defaultName = name))

    @Test fun existingSessions_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1)), 12, name))

    @Test fun renamedVan_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1, "Lytee")), 0, name))

    @Test fun twoVans_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1), van(2, "ET")), 0, name))

    @Test fun done_noFirstStart() = assertFalse(FirstStart.needed(true, listOf(van(1)), 0, name))

    @Test fun noVanYet_notDecidedAsNeeded() = assertFalse(FirstStart.needed(false, emptyList(), 0, name))
}
