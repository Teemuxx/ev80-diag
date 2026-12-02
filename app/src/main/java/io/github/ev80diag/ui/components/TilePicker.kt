package io.github.ev80diag.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ev80diag.R
import io.github.ev80diag.signals.SignalGroup
import io.github.ev80diag.signals.SignalStatus
import io.github.ev80diag.signals.SignalTable
import io.github.ev80diag.ui.screen.groupRes
import io.github.ev80diag.ui.tiles.TileGroup
import io.github.ev80diag.ui.tiles.TileKind
import io.github.ev80diag.ui.tiles.TileLayout
import io.github.ev80diag.ui.tiles.TileSpec

/** A tile's title: "Consumption, last 15 min" carries its minutes, a signal tile is named after its signal. */
@Composable
fun tileTitle(spec: TileSpec): String =
    if (spec.kind == TileKind.CONS_LAST_MIN) stringResource(R.string.tile_cons_last_min_n, spec.minutes ?: TileLayout.DEFAULT_MINUTES)
    else stringResource(spec.labelRes())

/**
 * Long-press on a tile: choose what it shows. "Any value" and "last … min" ask one more question;
 * [onPick] gets the finished [TileSpec].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TilePicker(current: TileSpec, onPick: (TileSpec) -> Unit, onDismiss: () -> Unit) {
    var step by remember { mutableStateOf(0) }        // 0 kind, 1 signal, 2 minutes
    when (step) {
        0 -> ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.tiles_pick_title), style = MaterialTheme.typography.titleMedium)
                TileGroup.entries.forEach { g ->
                    Text(stringResource(g.labelRes), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    TileKind.entries.filter { it.group == g }.forEach { k ->
                        Row(Modifier.fillMaxWidth().clickable {
                            when (k) {
                                TileKind.CONS_LAST_MIN -> step = 2
                                TileKind.SIGNAL -> step = 1
                                else -> onPick(TileSpec(k))
                            }
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(k.labelRes), Modifier.weight(1f))
                            if (current.kind == k) Icon(Icons.Filled.Check, contentDescription = null)
                        }
                    }
                }
            }
        }
        1 -> ModalBottomSheet(onDismissRequest = onDismiss) {
            // every value Details shows, by group: the tile then follows that signal
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.tile_group_all_values), style = MaterialTheme.typography.titleMedium)
                SignalGroup.entries.forEach { g ->
                    val defs = SignalTable.all.filter { it.group == g && it.status != SignalStatus.UNKNOWN }
                    if (defs.isEmpty()) return@forEach
                    Text(stringResource(groupRes(g)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    defs.forEach { d ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(TileSpec(TileKind.SIGNAL, key = d.key)) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(d.nameRes), Modifier.weight(1f))
                            Text(d.sourceLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (current.key == d.key) Icon(Icons.Filled.Check, contentDescription = null)
                        }
                    }
                }
            }
        }
        else -> MinutesDialog(current.minutes ?: TileLayout.DEFAULT_MINUTES, onDone = { onPick(TileSpec(TileKind.CONS_LAST_MIN, minutes = it)) }, onDismiss)
    }
}

/** "Last how many minutes?" for the consumption tile: a number from 1 to 600. */
@Composable
private fun MinutesDialog(initial: Int, onDone: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    val value = text.trim().toIntOrNull()?.takeIf { it in TileLayout.MINUTES }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tiles_minutes_title)) },
        text = {
            OutlinedTextField(text, { text = it.filter(Char::isDigit).take(3) }, singleLine = true, isError = value == null,
                suffix = { Text("min") }, supportingText = { Text(stringResource(R.string.tiles_minutes_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        },
        confirmButton = { TextButton({ value?.let(onDone) }, enabled = value != null) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
