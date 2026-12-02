package io.github.ev80diag.ui.screen

import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import io.github.ev80diag.export.ManualRecordings
import io.github.ev80diag.export.SessionExporter
import io.github.ev80diag.ui.theme.StatusCritical
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ev80diag.R
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.pipeline.MonitorRow
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.service.Recorder
import io.github.ev80diag.signals.SignalFormat
import io.github.ev80diag.signals.SignalStatus
import io.github.ev80diag.ui.components.MarkDialog
import io.github.ev80diag.ui.theme.StatusWarning
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/** Experimental (spec §5.9): marks with photos, signals nobody has confirmed yet, and the raw bus. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun ExperimentalScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val state by Recorder.state.collectAsState()
    val connected = state.link == io.github.ev80diag.pipeline.LinkStatus.CONNECTED
    var marking by rememberSaveable { mutableStateOf(false) }
    var photoOf by remember { mutableStateOf<MarkEntity?>(null) }
    var monitorOn by rememberSaveable { mutableStateOf(false) }
    val marks by remember {
        ActiveProfile.flow(ctx).flatMapLatest { p -> if (p == null) flowOf(emptyList()) else Ev80Database.get(ctx).marks().recent(p.id, 10) }
    }.collectAsState(emptyList())
    val rows by Recorder.monitor.collectAsState()
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    // the raw monitor costs the recorder a little, so it only runs while this screen is in front and asks for it
    androidx.lifecycle.compose.LifecycleResumeEffect(monitorOn) {
        Recorder.setMonitorActive(monitorOn)
        onPauseOrDispose { Recorder.setMonitorActive(false); io.github.ev80diag.ui.components.VoicePlayer.stop() }
    }
    val settings = remember { io.github.ev80diag.settings.AppSettings(ctx) }
    var voiceOn by remember { mutableStateOf(settings.voiceMarks) }
    val playing by io.github.ev80diag.ui.components.VoicePlayer.playing.collectAsState()

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RawRecordingSection(connected)

        Heading(R.string.exp_marks)
        Button({ marking = true }, Modifier.fillMaxWidth(), enabled = connected) { Text(stringResource(R.string.exp_mark_button)) }
        if (!connected) Text(stringResource(R.string.exp_mark_needs_connection), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(voiceOn, { voiceOn = it; settings.voiceMarks = it })
            Text(stringResource(R.string.exp_voice_marks), Modifier.weight(1f))
        }
        Text(stringResource(R.string.exp_voice_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (marks.isEmpty()) Text(stringResource(R.string.exp_no_marks), style = MaterialTheme.typography.bodySmall)
        marks.forEach { m ->
            Row(Modifier.fillMaxWidth().then(if (m.photoPath != null) Modifier.clickable { photoOf = m } else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${time.format(Date(m.tsMs))}  ${m.text}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                if (m.photoPath != null) Text("📷 " + stringResource(R.string.exp_photo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                m.audioPath?.let { a ->
                    TextButton({ io.github.ev80diag.ui.components.VoicePlayer.toggle(a) }) {
                        Text("🎤 " + stringResource(if (playing == a) R.string.mark_voice_stop else R.string.mark_voice_play), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        Heading(R.string.exp_signals)
        Text(stringResource(R.string.exp_signals_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ExperimentalRows.build(state).forEach { r ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(r.def.nameRes), fontSize = 14.sp)
                    Text(r.def.sourceLabel() + (r.rawHex?.let { "  ·  $it" } ?: ""), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(r.value?.let { SignalFormat.plain(r.def.key, it) } ?: "–", fontFamily = FontFamily.Monospace)
                Text(stringResource(if (r.def.status == SignalStatus.UNKNOWN) R.string.status_unknown else R.string.status_probable),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }

        Heading(R.string.exp_monitor)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(monitorOn, { monitorOn = it }, enabled = connected || monitorOn)
            Text(stringResource(R.string.exp_monitor_on), Modifier.weight(1f))
            OutlinedButton({ Recorder.monitorBaseline(ctx) }, enabled = monitorOn) { Text(stringResource(R.string.exp_baseline)) }
        }
        Text(stringResource(R.string.exp_monitor_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEach { MonitorLine(it) }

        Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Text(stringResource(R.string.exp_coming_later), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }
    }

    if (marking) MarkDialog(onDismiss = { marking = false })
    photoOf?.let { m ->
        AlertDialog(onDismissRequest = { photoOf = null }, confirmButton = { TextButton({ photoOf = null }) { Text(stringResource(android.R.string.ok)) } },
            title = { Text(m.text) },
            text = {
                val img by produceState<ImageBitmap?>(null, m.photoPath) {
                    value = withContext(Dispatchers.IO) { m.photoPath?.let { p -> File(p).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } } }
                }
                img?.let { Image(it, null, Modifier.fillMaxWidth()) } ?: Text(stringResource(R.string.exp_photo_missing))
            })
    }
}

/** "Record all CAN traffic" while connected (whatever session runs), Stop, and the saved recordings to share or delete. */
@Composable
private fun RawRecordingSection(connected: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by Recorder.manual.collectAsState()
    var files by remember { mutableStateOf(emptyList<File>()) }
    var tick by remember { mutableStateOf(0) }
    var deleting by remember { mutableStateOf<File?>(null) }
    val clock = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    // the list (and the running file's size) every 2 s; a stop shows up at once
    LaunchedEffect(running) {
        while (true) {
            files = withContext(Dispatchers.IO) { ManualRecordings.list(ManualRecordings.dir(ctx)) }
            tick++
            delay(2_000)
        }
    }

    Heading(R.string.exp_raw_title)
    val r = running
    if (r != null) {
        val size = remember(tick) { Formatter.formatShortFileSize(ctx, r.logFile.length()) }
        Text(stringResource(R.string.exp_raw_running, clock.format(Date(r.startMs)), size), style = MaterialTheme.typography.bodyMedium,
            color = StatusCritical)
        Button({ Recorder.stopManualRecording(ctx) }, Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = StatusCritical)) { Text(stringResource(R.string.exp_raw_stop)) }
    } else {
        Button({ Recorder.startManualRecording(ctx) }, Modifier.fillMaxWidth(), enabled = connected) { Text(stringResource(R.string.exp_raw_start)) }
        Text(stringResource(if (connected) R.string.exp_raw_hint else R.string.exp_raw_needs_connection),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    files.filter { it != r?.logFile }.take(10).forEach { f ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(f.name.removePrefix("ev80_raw_").removeSuffix(".log.gz") + " · " + Formatter.formatShortFileSize(ctx, f.length()),
                Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            OutlinedButton({
                scope.launch {
                    val zip = withContext(Dispatchers.IO) {
                        runCatching { ManualRecordings.zip(f, File(File(ctx.cacheDir, "share"), f.name.removeSuffix(".log.gz") + ".zip")) }.getOrNull()
                    }
                    zip?.let { SessionExporter.share(ctx, it, R.string.share_title) }
                }
            }) { Text(stringResource(R.string.btn_share)) }
            IconButton({ deleting = f }) { Icon(Icons.Filled.Delete, stringResource(R.string.exp_raw_delete)) }
        }
    }
    deleting?.let { f ->
        AlertDialog(onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.exp_raw_delete_q, f.name)) },
            confirmButton = { TextButton({ deleting = null; scope.launch { withContext(Dispatchers.IO) { ManualRecordings.delete(f) }; files = files - f } }) {
                Text(stringResource(R.string.van_delete_confirm), color = StatusCritical) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

/** One bus ID: bytes in hex with the changed ones bold and underlined, a "NEW" tag for an ID the baseline did not have. */
@Composable
private fun MonitorLine(r: MonitorRow) {
    val changedStyle = SpanStyle(fontWeight = FontWeight.Bold, color = StatusWarning, textDecoration = TextDecoration.Underline)
    val text: AnnotatedString = buildAnnotatedString {
        append("%03X  ".format(r.id))
        r.data.forEachIndexed { i, b ->
            if (r.changed.getOrElse(i) { false }) withStyle(changedStyle) { append("%02X".format(b)) } else append("%02X".format(b))
            append(' ')
        }
        append(" %5.1f Hz".format(r.hz))
        if (r.isNew) withStyle(changedStyle) { append("  NEW") }
    }
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
}

@Composable
private fun Heading(res: Int) = Text(stringResource(res), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
