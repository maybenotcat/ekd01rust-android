package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maybenotcat.ekd01.device.DeviceSnapshot
import com.maybenotcat.ekd01.protocol.Diagnostics
import com.maybenotcat.ekd01.protocol.RideUnits
import com.maybenotcat.ekd01.device.ConnectionState
import java.util.Locale

@Composable
fun InformationScreen(data: Diagnostics?, device: DeviceSnapshot?, error: String? = null, onBattery: () -> Unit, onReload: () -> Unit, onClose: () -> Unit) {
    val units = RideUnits(device?.telemetry?.imperial ?: false)
    fun distance(value: Long) = String.format(Locale.getDefault(), "%.1f %s", units.odometer(value), units.distanceLabel)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.information), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        TextButton(enabled = device?.connection?.state == ConnectionState.READY, onClick = onReload) { Text(stringResource(R.string.reload)) }
        TextButton(onClick = onBattery) { Text(stringResource(R.string.battery)) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn {
            item { InformationRow(R.string.firmware_build, device?.buildId) }
            item { InformationRow(R.string.firmware_commit, device?.commitId) }
            if (device?.modifiedBuild == true) item { Text(stringResource(R.string.firmware_modified)) }
            item { InformationRow(R.string.hardware, device?.hardware) }
            if (data != null) {
                item { InformationRow(R.string.flash_jedec, data.jedec.toString(16).uppercase()) }
                item { InformationRow(R.string.clock, data.clockHour?.let { String.format(Locale.getDefault(), "%02d:%02d", it, data.clockMinute) }) }
                item { InformationRow(R.string.flash_writable, stringResource(if (data.flashWritable) R.string.value_yes else R.string.value_no)) }
                item { InformationRow(R.string.odometer, distance(data.odometerMetres)) }
                item { InformationRow(R.string.trip, distance(data.tripMetres)) }
                item { InformationRow(R.string.service_interval_distance, "${data.serviceIntervalKm} km") }
                item { InformationRow(R.string.motor_rx, data.motorRx.toString()) }
                item { InformationRow(R.string.motor_tx, data.motorTx.toString()) }
                item { InformationRow(R.string.mcu_rx, data.mcuRx.toString()) }
                item { InformationRow(R.string.adc_voltage, data.adcMillivolts?.let { "$it mV" }) }
                item { InformationRow(R.string.uart_errors, data.uartErrors.toString()) }
                item { InformationRow(R.string.malformed_frames, data.malformedFrames.toString()) }
                item { InformationRow(R.string.last_can_id, data.lastCanId.toString(16).uppercase()) }
                item { InformationRow(R.string.service_distance, distance(data.serviceMetres)) }
                item { Text(stringResource(R.string.error_history), style = MaterialTheme.typography.titleMedium) }
                if (data.errors.isEmpty()) item { Text("—") }
                items(data.errors.size) { index ->
                    val code = data.errors[index]
                    ListItem(headlineContent = { Text(stringResource(R.string.controller_error, code and 255)) },
                        supportingContent = { Text(stringResource(R.string.error_origin, (code shr 24).toInt() and 255,
                            (code shr 8).toInt() and 255, (code shr 16).toInt() and 255)) })
                }
            }
        }
    }
}
@Composable
private fun InformationRow(label: Int, value: String?) {
    ListItem(headlineContent = { Text(stringResource(label)) }, supportingContent = { Text(value ?: "—") })
}
