package io.github.ev80diag.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ev80diag.R
import io.github.ev80diag.battery.TempBand
import io.github.ev80diag.ui.screen.ChargingUi
import io.github.ev80diag.warnings.Level

/** Box colour and the text colour that reads on it, per band. */
private fun TempBand.colors(): Pair<Color, Color> = when (this) {
    TempBand.FREEZING -> Color(0xFF1A2E80) to Color.White
    TempBand.COLD -> Color(0xFF2F6FD0) to Color.White
    TempBand.LIMITED -> Color(0xFF8CC8F2) to Color(0xFF10233A)
    TempBand.NORMAL -> Color(0xFFB9D3B0) to Color(0xFF1C2B18)
    TempBand.WARM -> Color(0xFFF2B33D) to Color(0xFF2E2005)
    TempBand.HOT -> Color(0xFFD6453D) to Color.White
}

private fun TempBand.legend(): String = when (this) {
    TempBand.FREEZING -> "≤0"
    TempBand.COLD -> "1–5"
    TempBand.LIMITED -> "6–7"
    TempBand.NORMAL -> "8–30"
    TempBand.WARM -> "31–40"
    TempBand.HOT -> ">40"
}

/**
 * Battery temperature: average, min/max, all 18 sensors with their value, coloured in bands that follow what the BMS
 * does with the charge current ([TempBand]), and the winter hints. [dc]: a DC charge is shown.
 */
@Composable
fun TemperaturePanel(ui: ChargingUi, dc: Boolean, modifier: Modifier = Modifier) {
    if (ui.tempAvg == null && ui.temps == null) return
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(stringResource(R.string.charge_battery_temp), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        Text(ui.tempAvg?.let { "%.0f °C".format(it) } ?: "–", fontSize = 24.sp, style = MaterialTheme.typography.titleLarge)
                        if (ui.tempMin != null && ui.tempMax != null) Text(
                            "  " + stringResource(R.string.charge_temp_minmax, "%.0f".format(ui.tempMin), "%.0f".format(ui.tempMax)),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                StatusChip(ui.coldLevel, okRes = R.string.charge_temp_ok, warnRes = R.string.charge_temp_cold, cold = true)
            }
            ui.temps?.takeIf { it.isNotEmpty() }?.let { temps ->
                temps.toList().chunked((temps.size + 1) / 2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { Sensor(it) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.charge_sensors, temps.size), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    TempBand.entries.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.padding(end = 2.dp).size(8.dp).clip(RoundedCornerShape(2.dp)).background(b.colors().first))
                            Text(b.legend(), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(stringResource(R.string.charge_sensors_hint), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val min = ui.tempMin
            if (dc && !ui.finished && min != null && min < TempBand.FULL_CURRENT_FROM_C)
                Text(stringResource(R.string.charge_temp_dc_limit), fontSize = 12.sp)
            if (ui.coldLevel != Level.OK) Text(stringResource(R.string.charge_temp_cold_hint), fontSize = 12.sp)
        }
    }
}

@Composable
private fun RowScope.Sensor(celsius: Int) {
    val (bg, fg) = TempBand.of(celsius).colors()
    Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(3.dp)).background(bg), contentAlignment = Alignment.Center) {
        Text("$celsius", fontSize = 11.sp, color = fg, maxLines = 1, softWrap = false)
    }
}
