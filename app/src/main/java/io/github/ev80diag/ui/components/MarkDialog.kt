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
import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ev80diag.settings.AppSettings
import io.github.ev80diag.ui.theme.StatusCritical
import kotlinx.coroutines.delay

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
    // voice note (Experimental switch): recorded here, kept only when the mark is saved
    val voiceOn = remember { AppSettings(ctx).voiceMarks }
    val voice: VoiceNoteModel = viewModel()
    val vs by voice.state.collectAsState()
    val recording = vs.recordingSinceMs != null
    var micDenied by remember { mutableStateOf(false) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micDenied = !granted
        if (granted) voice.start()
    }
    fun record() {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.start()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    // the microphone only records while the app is in front: keep the screen on meanwhile
    val view = LocalView.current
    DisposableEffect(recording) { view.keepScreenOn = recording; onDispose { view.keepScreenOn = false } }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(vs.recordingSinceMs) { while (vs.recordingSinceMs != null) { now = SystemClock.elapsedRealtime(); delay(500) } }
    val canFinish = photo.canFinish && !recording

    fun dismiss() {   // cancelled: no orphan photo or voice note stays behind
        if (!photo.canFinish) return
        photoPath?.let { File(it).delete() }
        voice.reset(keepFile = false)
        onDismiss()
    }
    val voiceDefault = stringResource(R.string.mark_voice_default)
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
                if (voiceOn) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val since = vs.recordingSinceMs
                    when {
                        since != null -> {
                            Text("● " + (now - since).coerceAtLeast(0).let { "%d:%02d".format(it / 60_000, it / 1000 % 60) },
                                color = StatusCritical, modifier = Modifier.weight(1f))
                            TextButton({ voice.stop() }) { Text(stringResource(R.string.mark_voice_stop)) }
                        }
                        vs.path != null -> {
                            Text("\uD83C\uDFA4 " + stringResource(R.string.mark_voice_recorded), Modifier.weight(1f))
                            TextButton({ voice.togglePlay() }) { Text(stringResource(if (vs.playing) R.string.mark_voice_stop else R.string.mark_voice_play)) }
                            TextButton({ voice.reset(keepFile = false) }) { Text(stringResource(R.string.mark_photo_remove)) }
                        }
                        else -> TextButton({ record() }, enabled = photo.canFinish) { Text(stringResource(R.string.mark_voice_record)) }
                    }
                }
                if (voiceOn && (micDenied || vs.failed)) Text(stringResource(if (micDenied) R.string.mark_voice_denied else R.string.mark_voice_failed),
                    style = MaterialTheme.typography.bodySmall)
                if (recent.isNotEmpty()) {
                    Text(stringResource(R.string.mark_recent), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    recent.forEach { m -> Text("${time.format(Date(m.tsMs))}  ${m.text}" + (if (m.photoPath != null) "  \uD83D\uDCF7" else "") +
                        (if (m.audioPath != null) "  \uD83C\uDFA4" else ""), style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            TextButton({
                Recorder.mark(ctx, text.trim().ifEmpty { voiceDefault }, photoPath, vs.path)
                voice.reset(keepFile = true)
                onDismiss()
            }, enabled = (text.isNotBlank() || vs.path != null) && canFinish) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(::dismiss, enabled = canFinish) { Text(stringResource(android.R.string.cancel)) } },
    )
}
