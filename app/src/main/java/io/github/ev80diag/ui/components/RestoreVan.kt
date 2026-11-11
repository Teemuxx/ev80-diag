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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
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
    data object Staging : RestoreUi
    data class Message(val res: Int) : RestoreUi
}

private fun errorRes(e: RestoreError) = when (e) {
    RestoreError.NOT_A_BACKUP -> R.string.restore_err_not_backup
    RestoreError.NEWER_SCHEMA -> R.string.restore_err_newer
    RestoreError.CORRUPT -> R.string.restore_err_corrupt
    RestoreError.NO_SPACE -> R.string.restore_err_space
}

/**
 * "Restore van from backup": pick the zip, ask what to do when the name is taken, run it with a progress dialog, say how it went.
 * The restore itself runs in [VanRestore]'s own scope, so a rebuilt screen picks up where it was.
 */
@Composable
fun RestoreVanSection(modifier: Modifier = Modifier, onRestored: (RestoreResult.Ok) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<RestoreUi>(RestoreUi.Idle) }
    var startedHere by rememberSaveable { mutableStateOf(false) }
    val status by VanRestore.status.collectAsState()
    val link = Recorder.state.collectAsState().value.link
    val recording = link != LinkStatus.DISCONNECTED && link != LinkStatus.REFUSED

    fun start(zip: File, replace: ProfileEntity?) { ui = RestoreUi.Idle; startedHere = true; VanRestore.start(ctx, zip, replace) }

    LaunchedEffect(status) {
        val done = status as? VanRestore.Status.Done ?: return@LaunchedEffect
        val ok = done.result as? RestoreResult.Ok
        if (startedHere && ok != null) { startedHere = false; onRestored(ok) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        ui = RestoreUi.Staging
        scope.launch {
            val zip = VanRestore.stage(ctx, uri)
            val name = zip?.let { z -> withContext(Dispatchers.IO) { BackupReader.peekName(z) } }
            if (zip == null || name == null) { VanRestore.discard(ctx); ui = RestoreUi.Message(R.string.restore_err_not_backup); return@launch }
            val existing = withContext(Dispatchers.IO) { VanRestore.conflict(Ev80Database.get(ctx).profiles().list(), name) }
            if (existing == null) start(zip, null) else ui = RestoreUi.Asking(zip, name, existing)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val running = status is VanRestore.Status.Running || ui is RestoreUi.Staging
        TextButton({ ui = RestoreUi.Idle; picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, enabled = !running) {
            Text(stringResource(R.string.restore_button))
        }
        val small = MaterialTheme.typography.bodySmall
        when {
            ui is RestoreUi.Message -> Text(stringResource((ui as RestoreUi.Message).res), style = small, color = io.github.ev80diag.ui.theme.StatusCritical)
            status is VanRestore.Status.Done -> when (val r = (status as VanRestore.Status.Done).result) {
                is RestoreResult.Ok -> Text(stringResource(R.string.restore_ok, (status as VanRestore.Status.Done).vanName ?: "", r.sessions), style = small)
                is RestoreResult.Failed -> Text(stringResource(errorRes(r.reason)), style = small, color = io.github.ev80diag.ui.theme.StatusCritical)
            }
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
                    TextButton({ start(a.zip, a.existing) }, enabled = !replaceBlocked) { Text(stringResource(R.string.restore_replace)) }
                    TextButton({ start(a.zip, null) }) { Text(stringResource(R.string.restore_add_new)) }
                    TextButton({ VanRestore.discard(ctx); ui = RestoreUi.Idle }) { Text(stringResource(android.R.string.cancel)) }
                }
            })
    }
    if (status is VanRestore.Status.Running || ui is RestoreUi.Staging) {
        // a restore can take minutes: the screen stays on, and the dialog can't be dismissed by accident
        val view = LocalView.current
        DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text(stringResource(R.string.restore_busy)) }, text = { CircularProgressIndicator() })
    }
}
