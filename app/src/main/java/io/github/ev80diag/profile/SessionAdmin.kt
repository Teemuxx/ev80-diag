package io.github.ev80diag.profile

import android.content.Context
import androidx.room.withTransaction
import io.github.ev80diag.DebugLog
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.SessionEntity
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deleting one session: its samples, marks (with photos), raw log and marks file. The van's cell history stays: it is
 * indexed by time, not by session.
 */
object SessionAdmin {
    /** Only the session being recorded right now is protected. */
    fun canDelete(s: SessionEntity, openSessionId: Long?): Boolean = s.id != openSessionId

    fun filesOf(s: SessionEntity, marks: List<MarkEntity>): List<File> =
        (listOfNotNull(s.rawLogPath, s.marksPath) + marks.mapNotNull { it.photoPath }).map(::File)

    /** False when [id] is the recording session (or gone); the rows go in one transaction, the files after it. */
    suspend fun delete(ctx: Context, id: Long, openSessionId: Long?): Boolean = withContext(Dispatchers.IO) {
        val db = Ev80Database.get(ctx)
        val s = db.sessions().byId(id) ?: return@withContext false
        if (!canDelete(s, openSessionId)) return@withContext false
        val files = filesOf(s, db.marks().forSession(id))
        db.withTransaction {
            db.samples().deleteForSession(id)
            db.marks().deleteForSession(id)
            db.sessions().delete(id)
        }
        files.forEach { it.delete() }
        DebugLog.log("session $id deleted")
        true
    }
}
