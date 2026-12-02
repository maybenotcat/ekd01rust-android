package com.maybenotcat.ekd01

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maybenotcat.ekd01.protocol.BatteryField
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun BatteryScreen(sample: BatterySample?, connected: Boolean, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = SystemClock.elapsedRealtime() } }
    // A sample can arrive between timer ticks; evaluate its age at render time.
    val readingTime = maxOf(now, SystemClock.elapsedRealtime())
    val fresh = connected && sample != null && readingTime - sample.receivedMillis in 0..3000
    val data = sample?.data
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.battery), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        if (data == null) Text(stringResource(R.string.battery_not_loaded))
        else LazyColumn {
            data.fields.forEach { (field, raw) ->
                item(key = field.name) {
                    val value = raw.takeIf { fresh }
                    val text = value?.let {
                        when (field) {
                            BatteryField.VOLTAGE_UV -> String.format(Locale.getDefault(), "%.2f V", it / 1_000_000.0)
                            BatteryField.CURRENT_MA -> String.format(Locale.getDefault(), "%.2f A", it / 1000.0)
                            BatteryField.TEMPERATURE_TENTHS_C -> String.format(Locale.getDefault(), "%.1f °C", it / 10.0)
                            BatteryField.CHARGE_PERCENT, BatteryField.ABSOLUTE_PERCENT -> "$it %"
                            BatteryField.REMAINING_MAH, BatteryField.FULL_MAH -> "$it mAh"
                            BatteryField.CYCLES -> "$it"
                        }
                    }
                    ListItem(headlineContent = { Text(stringResource(batteryLabel(field))) },
                        trailingContent = { Text(text ?: "—") })
                }
            }
            if (data.cellsSupported) {
                item { ListItem(headlineContent = { Text(stringResource(R.string.cell_count)) },
                    trailingContent = { Text(if (fresh && data.cellsFresh) "${data.cellsMillivolts.size}" else "—") }) }
                items(data.cellsMillivolts.size) { index ->
                    val voltage = data.cellsMillivolts[index]?.takeIf { fresh }
                    ListItem(headlineContent = { Text(stringResource(R.string.cell_number, index + 1)) },
                        trailingContent = { Text(voltage?.let { String.format(Locale.getDefault(), "%.3f V", it / 1000.0) } ?: "—") })
                }
            }
            if (data.versionsSupported) {
                item { ListItem(headlineContent = { Text(stringResource(R.string.battery_software)) }, supportingContent = { Text(data.software ?: "—") }) }
                item { ListItem(headlineContent = { Text(stringResource(R.string.hardware)) }, supportingContent = { Text(data.hardware ?: "—") }) }
            }
        }
    }
}
private fun batteryLabel(field: BatteryField): Int = when (field) {
    BatteryField.VOLTAGE_UV -> R.string.voltage
    BatteryField.CHARGE_PERCENT -> R.string.battery
    BatteryField.CURRENT_MA -> R.string.current
    BatteryField.TEMPERATURE_TENTHS_C -> R.string.battery_temperature
    BatteryField.REMAINING_MAH -> R.string.remaining_capacity
    BatteryField.FULL_MAH -> R.string.full_capacity
    BatteryField.ABSOLUTE_PERCENT -> R.string.absolute_charge
    BatteryField.CYCLES -> R.string.battery_cycles
}
