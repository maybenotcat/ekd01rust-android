package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.CanMotorEditor
import com.maybenotcat.ekd01.protocol.*

private typealias CanNumberEdit = NumberEdit

@Composable
fun CanMotorScreen(editor: CanMotorEditor, connected: Boolean, onClose: () -> Unit) {
    val state by editor.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CanNumberEdit?>(null) }
    LaunchedEffect(editor) { editor.read() }
    val snapshot = state.snapshot
    val editable = connected && !state.busy && snapshot?.editable == true
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Bafang CAN", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CanSettingsTarget.entries.forEach { target ->
                FilterChip(selected = state.target == target, enabled = connected && !state.busy,
                    onClick = { editor.read(target) }, label = { Text(stringResource(targetLabel(target))) })
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(enabled = connected && !state.busy, onClick = { editor.read() }) { Text(stringResource(R.string.reload)) }
        if (snapshot != null && snapshot.valid) LazyColumn {
            if (state.target == CanSettingsTarget.BASIC) {
                val basic = snapshot.basic!!
                item { CanValueRow(R.string.motor_speed_limit, "${basic.speedLimitX100 / 100.0} km/h", editable) {
                    editing = CanNumberEdit(R.string.motor_speed_limit, basic.speedLimitX100, 100, 100..9900) { editor.writeBasic(basic.copy(speedLimitX100 = it)) }
                } }
                item { CanValueRow(R.string.motor_wheel, "${basic.wheelX10 / 10.0} in", editable) {
                    editing = CanNumberEdit(R.string.motor_wheel, basic.wheelX10, 10, 60..340) {
                        editor.writeBasic(basic.copy(wheelX10 = it, circumferenceMm = (it.toLong() * 7_979_645 / 1_000_000).toInt()))
                    }
                } }
                item { CanValueRow(R.string.motor_circumference, "${basic.circumferenceMm} mm", editable) {
                    editing = CanNumberEdit(R.string.motor_circumference, basic.circumferenceMm, 1, 400..3000) { editor.writeBasic(basic.copy(circumferenceMm = it)) }
                } }
            } else {
                items(snapshot.levels) { index ->
                    val level = index + 1
                    Text(stringResource(R.string.motor_level, level), style = MaterialTheme.typography.titleMedium)
                    val parameters = if (state.target == CanSettingsTarget.ASSIST_LIMITS) 2 else 1
                    repeat(parameters) { parameter ->
                        val label = if (state.target == CanSettingsTarget.START_RESPONSE) R.string.motor_start_response
                            else if (parameter == 0) R.string.motor_current_limit else R.string.motor_speed_percent
                        val value = snapshot.parameter(parameter, level)
                        CanValueRow(label, "$value${if (state.target == CanSettingsTarget.ASSIST_LIMITS) " %" else ""}", editable) {
                            editing = CanNumberEdit(label, value, 1, 1..(if (state.target == CanSettingsTarget.START_RESPONSE) 8 else 100)) {
                                editor.writeParameter(parameter, level, it)
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { field ->
        NumberEditDialog(field, editable) { editing = null }
    }
}
@Composable
private fun CanValueRow(label: Int, value: String, editable: Boolean, onEdit: () -> Unit) {
    ListItem(headlineContent = { Text(stringResource(label)) }, supportingContent = { Text(value) },
        trailingContent = { TextButton(enabled = editable, onClick = onEdit) { Text(stringResource(R.string.change)) } })
}
private fun targetLabel(target: CanSettingsTarget): Int = when (target) {
    CanSettingsTarget.BASIC -> R.string.motor_basic
    CanSettingsTarget.ASSIST_LIMITS -> R.string.motor_assist
    CanSettingsTarget.START_RESPONSE -> R.string.motor_start
}
