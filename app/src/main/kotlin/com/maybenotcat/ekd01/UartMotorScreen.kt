package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.UartMotorEditor
import com.maybenotcat.ekd01.protocol.OriginalUartProtocol

@Composable
fun UartMotorScreen(editor: UartMotorEditor, connected: Boolean, onClose: () -> Unit) {
    val state by editor.state.collectAsStateWithLifecycle()
    val values = state.snapshot
    val editable = connected && !state.busy && values?.ready == true
    var editing by remember { mutableStateOf<NumberEdit?>(null) }
    LaunchedEffect(editor) { editor.read() }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (editor.protocol == OriginalUartProtocol.TONGSHENG) "Tongsheng UART" else "Bafang UART", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Text(stringResource(R.string.uart_local_settings))
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(enabled = connected && !state.busy, onClick = { editor.read() }) { Text(stringResource(R.string.reload)) }
        if (values != null) {
            ListItem(headlineContent = { Text(stringResource(R.string.motor_speed_limit)) },
                supportingContent = { Text("${values.speedLimit} km/h") }, trailingContent = {
                    TextButton(enabled = editable, onClick = {
                        editing = NumberEdit(R.string.motor_speed_limit, values.speedLimit, 1, 10..60) { editor.write(it, values.wheelX10) }
                    }) { Text(stringResource(R.string.change)) }
                })
            ListItem(headlineContent = { Text(stringResource(R.string.motor_wheel)) },
                supportingContent = { Text("${values.wheelX10 / 10.0} in") }, trailingContent = {
                    TextButton(enabled = editable, onClick = {
                        editing = NumberEdit(R.string.motor_wheel, values.wheelX10, 10, 50..350) { editor.write(values.speedLimit, it) }
                    }) { Text(stringResource(R.string.change)) }
                })
            Text(stringResource(if (values.persisted) R.string.uart_settings_saved else R.string.uart_settings_unsaved))
            if (!values.persisted) TextButton(enabled = editable, onClick = { editor.write(values.speedLimit, values.wheelX10) }) { Text(stringResource(R.string.save_locally)) }
        }
    }
    editing?.let { NumberEditDialog(it, editable) { editing = null } }
}
