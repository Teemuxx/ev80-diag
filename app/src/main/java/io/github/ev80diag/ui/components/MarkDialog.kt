package io.github.ev80diag.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import io.github.ev80diag.export.PhotoScaler
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ev80diag.R
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.service.Recorder
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** "Mark a moment": a note saved with the exact time into the open session (spec §5.9), plus the van's last marks. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun MarkDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    // the camera app writes into a temp file; the shrunk copy is what the mark keeps
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val photo = MarkPhoto(photoPath, busy)
    var pendingTmp by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val tmp = pendingTmp?.let(::File) ?: return@rememberLauncherForActivityResult
        pendingTmp = null
        busy = true
        scope.launch {
            val made = withContext(Dispatchers.IO) {
                val dst = PhotoCapture.finalFile(ctx, System.currentTimeMillis())
                val shot = PhotoCapture.decide(ok, tmp)
                // a full disk or an odd file must not take the app down
                val good = shot != null && runCatching { PhotoScaler.shrink(shot, dst) }.getOrDefault(false)
                tmp.delete()
                if (good) dst.path else { dst.delete(); null }
            }
            val (next, old) = MarkPhoto(photoPath, true).shrunk(made)
            old?.let { File(it).delete() }
            photoPath = next.path; busy = next.busy
        }
    }
    fun dismiss() { if (!photo.canFinish) return; photoPath?.let { File(it).delete() }; onDismiss() }   // cancelled: no orphan photo stays behind
    val recent by remember {
        ActiveProfile.flow(ctx).flatMapLatest { p -> if (p == null) flowOf(emptyList()) else Ev80Database.get(ctx).marks().recent(p.id, 5) }
    }.collectAsState(emptyList())
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text(stringResource(R.string.mark_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, placeholder = { Text(stringResource(R.string.mark_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                photoPath?.let { path ->
                    val thumb by produceState<ImageBitmap?>(null, path) {
                        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        thumb?.let { Image(it, null, Modifier.height(72.dp)) }
                        TextButton({ val (n, old) = photo.removed(); old?.let { File(it).delete() }; photoPath = n.path }, enabled = photo.canFinish) { Text(stringResource(R.string.mark_photo_remove)) }
                    }
                }
                TextButton({
                    val tmp = PhotoCapture.tempFile(ctx, System.currentTimeMillis())
                    pendingTmp = tmp.path
                    camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", tmp))
                }, enabled = photo.canFinish) { Text(stringResource(if (photoPath == null) R.string.mark_photo_add else R.string.mark_photo_retake)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (recent.isNotEmpty()) {
                    Text(stringResource(R.string.mark_recent), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    recent.forEach { m -> Text("${time.format(Date(m.tsMs))}  ${m.text}" + if (m.photoPath != null) "  \uD83D\uDCF7" else "", style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton({ Recorder.mark(ctx, text.trim(), photoPath); onDismiss() }, enabled = text.isNotBlank() && photo.canFinish) { Text(stringResource(R.string.btn_save)) } },
        dismissButton = { TextButton(::dismiss, enabled = photo.canFinish) { Text(stringResource(android.R.string.cancel)) } },
    )
}
