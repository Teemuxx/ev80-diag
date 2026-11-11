package io.github.ev80diag.ui.screen

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ev80diag.R
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.profile.VanAdmin
import io.github.ev80diag.settings.AppSettings
import io.github.ev80diag.settings.LanguageChoice
import io.github.ev80diag.settings.LastSource
import io.github.ev80diag.ui.components.AdapterPicker
import io.github.ev80diag.ui.components.RestoreVanSection
import kotlinx.coroutines.launch

/** First start (spec §5.1): language, adapter, van name. Odometer and battery size are read on the first connection. */
@Composable
fun FirstStartScreen(onFinished: () -> Unit, modifier: Modifier = Modifier, vm: ConnectViewModel = viewModel()) {
    val ctx = LocalContext.current
    val settings = remember { AppSettings(ctx) }
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(0) }
    var language by remember { mutableStateOf(settings.language) }
    var useUsb by remember { mutableStateOf(settings.lastSource == LastSource.USB) }
    var address by remember { mutableStateOf(settings.lastBluetoothAddress) }
    var paired by remember { mutableStateOf(vm.pairedDevices()) }
    var usbAdapters by remember { mutableStateOf(vm.usbAdapters()) }
    fun btGranted() = Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var btAllowed by remember { mutableStateOf(btGranted()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> btAllowed = btGranted(); paired = vm.pairedDevices() }
    var name by rememberSaveable { mutableStateOf("") }

    fun finish(rename: Boolean) {
        scope.launch {
            val van = ActiveProfile.current(ctx)
            if (rename && name.isNotBlank()) VanAdmin.save(ctx, van.copy(name = name.trim()), null)
            settings.firstStartDone = true
            onFinished()
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.first_step, page + 1, 3), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        when (page) {
            0 -> {
                Text(stringResource(R.string.first_title_language), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.selectableGroup()) {
                    listOf(LanguageChoice.SYSTEM to R.string.lang_system, LanguageChoice.EN to R.string.lang_en, LanguageChoice.DE to R.string.lang_de).forEach { (c, res) ->
                        Row(Modifier.fillMaxWidth().selectable(language == c, role = Role.RadioButton) {
                            language = c; settings.language = c
                            AppCompatDelegate.setApplicationLocales(when (c) {
                                LanguageChoice.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                                LanguageChoice.EN -> LocaleListCompat.forLanguageTags("en")
                                LanguageChoice.DE -> LocaleListCompat.forLanguageTags("de")
                            })
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(language == c, onClick = null, modifier = Modifier.padding(end = 12.dp)); Text(stringResource(res))
                        }
                    }
                }
            }
            1 -> {
                Text(stringResource(R.string.first_title_adapter), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.first_adapter_hint), style = MaterialTheme.typography.bodyMedium)
                AdapterPicker(useUsb = useUsb, enabled = true, btAllowed = btAllowed, paired = paired, address = address, usbAdapters = usbAdapters,
                    onUseBluetooth = { useUsb = false; if (address != null) settings.lastSource = LastSource.BLUETOOTH },
                    onUseUsb = { useUsb = true; usbAdapters = vm.usbAdapters(); settings.lastSource = LastSource.USB },
                    onPickDevice = { address = it; useUsb = false; settings.lastBluetoothAddress = it; settings.lastSource = LastSource.BLUETOOTH },
                    onRequestBluetooth = { if (Build.VERSION.SDK_INT >= 31) permission.launch(Manifest.permission.BLUETOOTH_CONNECT) })
            }
            else -> {
                Text(stringResource(R.string.first_title_van), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.van_field_name)) },
                    placeholder = { Text(stringResource(R.string.default_van_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.first_van_hint), style = MaterialTheme.typography.bodySmall)
                RestoreVanSection(onRestored = { r ->
                    // the empty default van made at install is replaced by the restored one
                    scope.launch {
                        val db = Ev80Database.get(ctx)
                        val defaults = io.github.ev80diag.profile.FirstStart.defaultNames(ctx)
                        val empty = db.profiles().list().filter { it.id != r.profileId && it.name in defaults && db.sessions().listForProfile(it.id).isEmpty() }
                        ActiveProfile.set(ctx, r.profileId)
                        empty.forEach { VanAdmin.delete(ctx, it.id) }
                        settings.firstStartDone = true
                        onFinished()
                    }
                })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (page > 0) OutlinedButton({ page-- }, Modifier.weight(1f)) { Text(stringResource(R.string.btn_back)) }
            if (page < 2) Button({ page++ }, Modifier.weight(1f)) { Text(stringResource(R.string.btn_next)) }
            else Button({ finish(rename = true) }, Modifier.weight(1f)) { Text(stringResource(R.string.btn_start)) }
        }
        if (page < 2) OutlinedButton({ finish(rename = false) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.first_skip)) }
    }
}
