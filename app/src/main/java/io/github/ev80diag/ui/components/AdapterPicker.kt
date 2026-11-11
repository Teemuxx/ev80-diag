package io.github.ev80diag.ui.components

import android.hardware.usb.UsbDevice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ev80diag.R
import io.github.ev80diag.ui.screen.BtDevice

/** The two adapter cards (OBDLink over Bluetooth, USB-CAN over OTG), shared by the Connect screen and the first-start flow. */
@Composable
fun AdapterPicker(
    useUsb: Boolean, enabled: Boolean, btAllowed: Boolean, paired: List<BtDevice>, address: String?, usbAdapters: List<UsbDevice>,
    onUseBluetooth: () -> Unit, onUseUsb: () -> Unit, onPickDevice: (String) -> Unit, onRequestBluetooth: () -> Unit,
) {
        AdapterCard(selected = !useUsb, enabled = enabled, onSelect = onUseBluetooth,
            title = stringResource(R.string.adapter_obdlink), subtitle = stringResource(R.string.adapter_full_logging)) {
            if (!btAllowed) {
                Text(stringResource(R.string.bt_permission_needed), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onRequestBluetooth) { Text(stringResource(R.string.btn_allow_bluetooth)) }
            }
            else if (paired.isEmpty()) Text(stringResource(R.string.adapter_no_paired), style = MaterialTheme.typography.bodySmall)
            else paired.forEach { d ->
                Row(Modifier.fillMaxWidth().selectable(address == d.address, enabled = enabled, role = Role.RadioButton) { onPickDevice(d.address) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(address == d.address, onClick = null, modifier = Modifier.padding(end = 8.dp))
                    Text(d.name)
                }
            }
        }
        AdapterCard(selected = useUsb, enabled = enabled, onSelect = onUseUsb,
            title = stringResource(R.string.adapter_usb), subtitle = stringResource(R.string.adapter_full_logging)) {
            Text(usbAdapters.firstOrNull()?.let { stringResource(R.string.adapter_usb_found, it.productName ?: it.deviceName) }
                ?: stringResource(R.string.adapter_usb_none), style = MaterialTheme.typography.bodySmall)
        }

}

@Composable
fun AdapterCard(selected: Boolean, enabled: Boolean, onSelect: () -> Unit, title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        border = BorderStroke(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

