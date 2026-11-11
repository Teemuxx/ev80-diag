package io.github.ev80diag.backup

import android.content.Context
import android.net.Uri
import io.github.ev80diag.DebugLog
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.profile.VanAdmin
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Restoring a van from a backup zip: always into a new van first; "replace" swaps it for the old one only after it is complete. */
object VanRestore {
    private fun norm(s: String) = s.trim().lowercase()

    /** The van with the backup's name, if there is one. */
    fun conflict(existing: List<ProfileEntity>, backupName: String): ProfileEntity? = existing.firstOrNull { norm(it.name) == norm(backupName) }

    /** [name], or "name (2)", "name (3)"… when taken. */
    fun uniqueName(existing: List<ProfileEntity>, name: String): String {
        if (conflict(existing, name) == null) return name
        return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { conflict(existing, it) == null }
    }

    /**
     * What follows reading: a failed restore removes only the half-restored van; a complete one that replaces a van
     * deletes the old one and takes its name. The van to be replaced is never touched before the restore is complete.
     */
    suspend fun afterRead(result: RestoreResult, replace: ProfileEntity?, deleteVan: suspend (Long) -> Unit,
                          renameVan: suspend (Long, String) -> Unit): RestoreResult {
        when (result) {
            is RestoreResult.Failed -> result.profileId?.let { deleteVan(it) }
            is RestoreResult.Ok -> if (replace != null) { deleteVan(replace.id); renameVan(result.profileId, replace.name) }
        }
        return result
    }

    private fun zipFile(ctx: Context) = File(ctx.applicationContext.cacheDir, "restore.zip")

    /** Copies the chosen file into the cache once (backups can be large); null if it can't be read. Remove it with [discard]. */
    suspend fun stage(ctx: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
        val zip = zipFile(ctx)
        runCatching {
            ctx.applicationContext.contentResolver.openInputStream(uri)?.use { i -> zip.outputStream().use { i.copyTo(it) } }?.let { zip }
        }.onFailure { zip.delete() }.getOrNull()
    }

    fun discard(ctx: Context) { zipFile(ctx).delete() }

    /** Restores the staged [zip]. [replace]: the van to swap out, or null to add a new van (named uniquely). */
    suspend fun run(ctx: Context, zip: File, replace: ProfileEntity?): RestoreResult = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val db = Ev80Database.get(app)
        val tmp = File(app.cacheDir, "restore_tmp")
        try {
            val vans = db.profiles().list()
            val name = BackupReader.peekName(zip) ?: return@withContext RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null)
            val wasActive = replace != null && ActiveProfile.flow(app).value?.id == replace.id
            val result = BackupReader.read(zip, RoomRestoreSink(app, db), tmp, nameOverride = if (replace == null) uniqueName(vans, name) else name)
            val done = afterRead(result, replace, { id -> VanAdmin.delete(app, id) }, { id, n -> db.profiles().byId(id)?.let { db.profiles().update(it.copy(name = n)) } })
            if (done is RestoreResult.Ok && wasActive) ActiveProfile.set(app, done.profileId)
            DebugLog.log("restore: $done")
            done
        } finally {
            zip.delete(); tmp.deleteRecursively()
        }
    }
}
