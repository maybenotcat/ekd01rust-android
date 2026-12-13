package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.UartMotorEditor
import com.maybenotcat.ekd01.protocol.OriginalUartProtocol

@Composable
fun UartMotorScreen(editor: UartMotorEditor, connected: Boolean, onAdvanced: () -> Unit, onClose: () -> Unit) {
    val state by editor.state.collectAsStateWithLifecycle()
    val values = state.snapshot
    val editable = connected && !state.busy && values?.ready == true
    var editing by remember { mutableStateOf<NumberEdit?>(null) }
    LaunchedEffect(editor, connected) { if (connected) editor.read() }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader(if (editor.protocol == OriginalUartProtocol.TONGSHENG) "Tongsheng UART" else "Bafang UART", onClose)
        Text(stringResource(R.string.uart_local_settings))
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(enabled = connected && !state.busy, onClick = { editor.read() }) { Text(stringResource(R.string.reload)) }
        if (values != null) {
            ListItem(headlineContent = { Text(stringResource(R.string.motor_speed_limit)) },
                supportingContent = { Text("${values.speedLimit} km/h") }, trailingContent = {
                    TextButton(enabled = editable, onClick = {
                        editing = NumberEdit(R.string.motor_speed_limit, values.speedLimit, 1, editor.protocol.speedLimits) { editor.write(it, values.wheelX10) }
                    }) { Text(stringResource(R.string.change)) }
                })
            ListItem(headlineContent = { Text(stringResource(R.string.motor_wheel)) },
                supportingContent = { Text("${values.wheelX10 / 10.0} in") }, trailingContent = {
                    TextButton(enabled = editable, onClick = {
                        editing = NumberEdit(R.string.motor_wheel, values.wheelX10, 10, editor.protocol.wheelSizesX10) { editor.write(values.speedLimit, it) }
                    }) { Text(stringResource(R.string.change)) }
                })
            Text(stringResource(if (values.persisted) R.string.uart_settings_saved else R.string.uart_settings_unsaved))
            if (!values.persisted) TextButton(enabled = editable, onClick = { editor.write(values.speedLimit, values.wheelX10) }) { Text(stringResource(R.string.save_locally)) }
        }
        if (editor.protocol == OriginalUartProtocol.BAFANG) {
            Button(onClick = onAdvanced, enabled = connected && !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.stock_advanced))
            }
        }
    }
    editing?.let { NumberEditDialog(it, editable) { editing = null } }
}
