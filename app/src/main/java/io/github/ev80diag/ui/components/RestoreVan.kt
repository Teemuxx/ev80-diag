package io.github.ev80diag.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ev80diag.R
import io.github.ev80diag.backup.BackupReader
import io.github.ev80diag.backup.RestoreError
import io.github.ev80diag.backup.RestoreResult
import io.github.ev80diag.backup.VanRestore
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.pipeline.LinkStatus
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.service.Recorder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface RestoreUi {
    data object Idle : RestoreUi
    data class Asking(val zip: File, val name: String, val existing: ProfileEntity) : RestoreUi
    data object Running : RestoreUi
    data class Message(val res: Int, val arg: String? = null, val count: Int = 0, val error: Boolean = false) : RestoreUi
}

/** "Restore van from backup": pick the zip, ask what to do when the name is taken, run it with a progress dialog, say how it went. */
@Composable
fun RestoreVanSection(modifier: Modifier = Modifier, onRestored: (RestoreResult.Ok) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<RestoreUi>(RestoreUi.Idle) }
    val link = Recorder.state.collectAsState().value.link
    val recording = link != LinkStatus.DISCONNECTED && link != LinkStatus.REFUSED

    fun start(zip: File, name: String, replace: ProfileEntity?) {
        ui = RestoreUi.Running
        scope.launch {
            val r = VanRestore.run(ctx, zip, replace)
            ui = when (r) {
                is RestoreResult.Ok -> {
                    onRestored(r)
                    // the van may have been renamed ("Lytee (2)"): say its real name
                    val shown = withContext(Dispatchers.IO) { Ev80Database.get(ctx).profiles().byId(r.profileId)?.name } ?: name
                    RestoreUi.Message(R.string.restore_ok, shown, r.sessions)
                }
                is RestoreResult.Failed -> RestoreUi.Message(when (r.reason) {
                    RestoreError.NOT_A_BACKUP -> R.string.restore_err_not_backup
                    RestoreError.NEWER_SCHEMA -> R.string.restore_err_newer
                    RestoreError.CORRUPT -> R.string.restore_err_corrupt
                    RestoreError.NO_SPACE -> R.string.restore_err_space
                }, error = true)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        ui = RestoreUi.Running
        scope.launch {
            val zip = VanRestore.stage(ctx, uri)
            val name = zip?.let { z -> withContext(Dispatchers.IO) { BackupReader.peekName(z) } }
            if (zip == null || name == null) { VanRestore.discard(ctx); ui = RestoreUi.Message(R.string.restore_err_not_backup, error = true); return@launch }
            val existing = withContext(Dispatchers.IO) { VanRestore.conflict(Ev80Database.get(ctx).profiles().list(), name) }
            if (existing == null) start(zip, name, null) else ui = RestoreUi.Asking(zip, name, existing)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({ ui = RestoreUi.Idle; picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, enabled = ui !is RestoreUi.Running) {
            Text(stringResource(R.string.restore_button))
        }
        (ui as? RestoreUi.Message)?.let { m ->
            Text(if (m.arg != null) stringResource(m.res, m.arg, m.count) else stringResource(m.res),
                style = MaterialTheme.typography.bodySmall, color = if (m.error) io.github.ev80diag.ui.theme.StatusCritical else MaterialTheme.colorScheme.onSurface)
        }
    }

    (ui as? RestoreUi.Asking)?.let { a ->
        val activeId = ActiveProfile.flow(ctx).value?.id
        val replaceBlocked = recording && activeId == a.existing.id
        AlertDialog(onDismissRequest = { VanRestore.discard(ctx); ui = RestoreUi.Idle },
            title = { Text(stringResource(R.string.restore_conflict_title, a.name)) },
            text = { if (replaceBlocked) Text(stringResource(R.string.restore_disconnect_first)) },
            confirmButton = {
                Column {
                    TextButton({ start(a.zip, a.name, a.existing) }, enabled = !replaceBlocked) { Text(stringResource(R.string.restore_replace)) }
                    TextButton({ start(a.zip, a.name, null) }) { Text(stringResource(R.string.restore_add_new)) }
                    TextButton({ VanRestore.discard(ctx); ui = RestoreUi.Idle }) { Text(stringResource(android.R.string.cancel)) }
                }
            })
    }
    if (ui is RestoreUi.Running) {
        // a restore can take minutes: the screen stays on, and the dialog can't be dismissed by accident
        val view = LocalView.current
        DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text(stringResource(R.string.restore_busy)) }, text = { CircularProgressIndicator() })
    }
}
