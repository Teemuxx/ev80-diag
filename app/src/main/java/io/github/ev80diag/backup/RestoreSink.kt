package io.github.ev80diag.backup

import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.data.store.SampleEntity
import io.github.ev80diag.data.store.SessionEntity
import java.io.File

/** Where [BackupReader] puts what it reads: Room and the app's files in the app, a recorder in tests. */
interface RestoreSink {
    /** Creates the van and returns its id. */
    suspend fun profile(p: ProfileEntity, capacityAh: Float?): Long
    /** Inserts the session (its profileId, rawLogPath and marksPath are already set) and returns its new id. */
    suspend fun session(s: SessionEntity): Long
    suspend fun samples(batch: List<SampleEntity>)
    suspend fun mark(m: MarkEntity)
    suspend fun cells(batch: List<CellSnapshotEntity>)
    /** Where a session file (raw log, marks file) called [name] goes; unique per restore. */
    fun file(name: String): File
    /** Where a mark photo called [name] goes. */
    fun photoFile(name: String): File
    /** Where a mark's voice note called [name] goes. */
    fun audioFile(name: String): File
}
