package io.github.ev80diag.profile

import io.github.ev80diag.data.store.ProfileEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstStartTest {
    private val name = "My EV80"
    private val names = setOf("My EV80", "Mein EV80")
    private fun van(id: Long, n: String = name) = ProfileEntity(id = id, name = n, createdMs = 1)

    @Test fun freshInstall_needed() = assertTrue(FirstStart.needed(done = false, vans = listOf(van(1)), sessionCount = 0, defaultNames = names))

    @Test fun existingSessions_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1)), 12, names))

    @Test fun renamedVan_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1, "Lytee")), 0, names))

    @Test fun twoVans_noFirstStart() = assertFalse(FirstStart.needed(false, listOf(van(1), van(2, "ET")), 0, names))

    @Test fun done_noFirstStart() = assertFalse(FirstStart.needed(true, listOf(van(1)), 0, names))

    @Test fun noVanYet_notDecidedAsNeeded() = assertFalse(FirstStart.needed(false, emptyList(), 0, names))

    /** Review #5: the van was made as "Mein EV80" on a German phone; the owner then picks English in step 1. */
    @Test fun languageSwitched_stillNeeded() = assertTrue(FirstStart.needed(false, listOf(van(1, "Mein EV80")), 0, names))
}
