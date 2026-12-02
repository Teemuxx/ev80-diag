package io.github.ev80diag.backup

import android.content.Context
import android.net.Uri
import io.github.ev80diag.DebugLog
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.profile.VanAdmin
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
                          renameVan: suspend (Long, String) -> Unit, deleteFiles: suspend (Long) -> Unit): RestoreResult {
        when (result) {
            is RestoreResult.Failed -> result.profileId?.let { deleteVan(it); deleteFiles(it) }   // files the database never got to know
            is RestoreResult.Ok -> if (replace != null) { deleteVan(replace.id); renameVan(result.profileId, replace.name) }
        }
        return result
    }

    /** Files a restore copied for van [profileId] ([RoomRestoreSink] names them `restored_<id>_…`). */
    fun restoredFiles(dirs: List<File>, profileId: Long): List<File> =
        dirs.flatMap { d -> d.listFiles()?.filter { it.name.startsWith("restored_${profileId}_") }.orEmpty() }

    /** On app start: a restore that was killed left [marker] (its van id, -1 for none). Removes that van and its files. */
    suspend fun recoverOnStart(marker: Long, deleteVan: suspend (Long) -> Unit, deleteFiles: suspend (Long) -> Unit): Boolean {
        if (marker < 0) return false
        deleteVan(marker); deleteFiles(marker)
        return true
    }

    sealed interface Status {
        data object Idle : Status
        data object Running : Status
        data class Done(val result: RestoreResult, val vanName: String?) : Status
    }

    /** Restores run here, not in a screen's scope: rebuilding the screen (theme, font size, language) must not cut one off. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    fun start(ctx: Context, zip: File, replace: ProfileEntity?) {
        if (_status.value is Status.Running) return
        _status.value = Status.Running
        val app = ctx.applicationContext
        scope.launch {
            val r = run(app, zip, replace)
            val name = (r as? RestoreResult.Ok)?.let { Ev80Database.get(app).profiles().byId(it.profileId)?.name }
            _status.value = Status.Done(r, name)
        }
    }

    private fun deleteRestoredFiles(app: Context, id: Long) =
        restoredFiles(listOf(File(app.filesDir, "sessions"), File(app.filesDir, "photos"), File(app.filesDir, "audio")), id).forEach { it.delete() }

    /** From app start (never while a restore runs in this process): removes what a killed restore left behind. */
    suspend fun recoverAtStart(ctx: Context) = withContext(Dispatchers.IO) {
        if (_status.value is Status.Running) return@withContext
        val app = ctx.applicationContext
        val settings = io.github.ev80diag.settings.AppSettings(app)
        if (recoverOnStart(settings.restoreInProgressVan, { VanAdmin.delete(app, it) }, { deleteRestoredFiles(app, it) }))
            DebugLog.log("restore: removed van ${settings.restoreInProgressVan} left by an interrupted restore")
        settings.restoreInProgressVan = -1
        zipFile(app).delete(); File(app.cacheDir, "restore_tmp").deleteRecursively()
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
        val settings = io.github.ev80diag.settings.AppSettings(app)
        val tmp = File(app.cacheDir, "restore_tmp")
        try {
            val vans = db.profiles().list()
            val name = BackupReader.peekName(zip) ?: return@withContext RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null)
            val wasActive = replace != null && ActiveProfile.flow(app).value?.id == replace.id
            val result = try {
                BackupReader.read(zip, RoomRestoreSink(app, db), tmp, nameOverride = if (replace == null) uniqueName(vans, name) else name)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // cut off: the half van goes now, or (if the process dies first) on the next start through the marker
                withContext(NonCancellable) {
                    settings.restoreInProgressVan.takeIf { it >= 0 }?.let { VanAdmin.delete(app, it); deleteRestoredFiles(app, it) }
                    settings.restoreInProgressVan = -1
                }
                throw e
            }
            if (result is RestoreResult.Ok) settings.restoreInProgressVan = -1     // complete: never remove it from here on
            val done = withContext(NonCancellable) {
                afterRead(result, replace, { id -> VanAdmin.delete(app, id) },
                    { id, n -> db.profiles().byId(id)?.let { db.profiles().update(it.copy(name = n)) } }, { id -> deleteRestoredFiles(app, id) })
                    .also { settings.restoreInProgressVan = -1 }
            }
            if (done is RestoreResult.Ok && wasActive) ActiveProfile.set(app, done.profileId)
            DebugLog.log("restore: $done")
            done
        } finally {
            zip.delete(); tmp.deleteRecursively()
        }
    }
}
