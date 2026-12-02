package io.github.ev80diag.backup

import android.content.Context
import io.github.ev80diag.calc.SocTracker
import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.data.store.SampleEntity
import io.github.ev80diag.data.store.SessionEntity
import java.io.File

/** Puts a restored van into Room and the app's files (session files beside the recordings, photos in filesDir/photos). */
class RoomRestoreSink(private val ctx: Context, private val db: Ev80Database) : RestoreSink {
    private var prefix = "restored"

    override suspend fun profile(p: ProfileEntity, capacityAh: Float?): Long {
        val id = db.profiles().insert(p.copy(id = 0, createdMs = p.createdMs.takeIf { it > 0 } ?: System.currentTimeMillis()))
        if (capacityAh != null) SocTracker.setCapacity(id, capacityAh)
        prefix = "restored_$id"
        // until the restore is complete: an app killed meanwhile removes this van on its next start
        io.github.ev80diag.settings.AppSettings(ctx).restoreInProgressVan = id
        return id
    }

    override suspend fun session(s: SessionEntity) = db.sessions().insert(s)
    override suspend fun samples(batch: List<SampleEntity>) = db.samples().insertAll(batch)
    override suspend fun mark(m: MarkEntity) { db.marks().insert(m) }
    override suspend fun cells(batch: List<CellSnapshotEntity>) = db.cellSnapshots().insertAll(batch)

    override fun file(name: String) = File(File(ctx.filesDir, "sessions").apply { mkdirs() }, "${prefix}_$name")
    override fun photoFile(name: String) = File(File(ctx.filesDir, "photos").apply { mkdirs() }, "${prefix}_$name")
    override fun audioFile(name: String) = File(File(ctx.filesDir, "audio").apply { mkdirs() }, "${prefix}_$name")
}
