package io.github.ev80diag.profile

import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.SessionEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAdminTest {
    private fun s(id: Long = 1, endMs: Long? = 5, raw: String? = null, marks: String? = null) =
        SessionEntity(id = id, profileId = 1, type = "DRIVE", startMs = 1, endMs = endMs, rawLogPath = raw, marksPath = marks, adapterKind = "STN_BT")

    @Test fun openSession_cannotBeDeleted() = assertFalse(SessionAdmin.canDelete(s(id = 7, endMs = null), openSessionId = 7))

    @Test fun finishedSession_canBeDeleted() = assertTrue(SessionAdmin.canDelete(s(id = 7), openSessionId = 8))

    @Test fun session_withoutEnd_butNotTheRecordingOne_canBeDeleted() =
        assertTrue("left open by a killed app", SessionAdmin.canDelete(s(id = 7, endMs = null), openSessionId = null))

    @Test fun filesOf_rawMarksAndPhotos() {
        val marks = listOf(MarkEntity(1, 1, 1, 10, "a", photoPath = "/p/1.jpg"), MarkEntity(2, 1, 1, 11, "b", photoPath = "/p/2.jpg"),
            MarkEntity(3, 1, 1, 12, "c"))
        assertEquals(listOf("/r.log.gz", "/m.marks", "/p/1.jpg", "/p/2.jpg").map(::File), SessionAdmin.filesOf(s(raw = "/r.log.gz", marks = "/m.marks"), marks))
        assertEquals(emptyList<File>(), SessionAdmin.filesOf(s(), emptyList()))
    }
}
