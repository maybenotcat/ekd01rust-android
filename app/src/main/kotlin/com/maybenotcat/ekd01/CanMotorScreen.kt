package com.maybenotcat.ekd01

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.CanMotorEditor
import com.maybenotcat.ekd01.protocol.*

@Composable
fun CanMotorScreen(editor: CanMotorEditor, connected: Boolean, onClose: () -> Unit) {
    val collected = editor.state.collectAsStateWithLifecycle()
    // Capture one immutable value. Deferred lazy-list code must never combine
    // a previous snapshot with a newer target read through a State delegate.
    val state = collected.value
    val snapshot = state.snapshot?.takeIf { it.target == state.target }
    val editable = connected && !state.busy && snapshot?.editable == true
    var editing by remember { mutableStateOf<NumberEdit?>(null) }
    LaunchedEffect(editor, connected) { if (connected) editor.read() }
    LaunchedEffect(state.target) { editing = null }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        ScreenHeader("Bafang CAN", onClose)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CanSettingsTarget.entries.forEach { target ->
                FilterChip(selected = state.target == target, enabled = connected && !state.busy,
                    onClick = { editing = null; editor.read(target) }, label = { Text(stringResource(targetLabel(target))) })
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { MessageCard(it, error = true) }
        TextButton(enabled = connected && !state.busy, onClick = { editor.read() }) { Text(stringResource(R.string.reload)) }
        if (snapshot != null && snapshot.valid) key(snapshot.target) {
            CanSettingsList(snapshot, editable, editor) { editing = it }
        }
    }
    editing?.let { NumberEditDialog(it, editable) { editing = null } }
}

@Composable
private fun CanSettingsList(snapshot: CanMotorSettings, editable: Boolean, editor: CanMotorEditor,
                            onEdit: (NumberEdit) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (snapshot.target) {
            CanSettingsTarget.BASIC -> {
                val basic = snapshot.basic ?: return@LazyColumn
                item(key = "speed") { CanValueRow(R.string.motor_speed_limit, "${basic.speedLimitX100 / 100.0} km/h", editable) {
                    onEdit(NumberEdit(R.string.motor_speed_limit, basic.speedLimitX100, 100, 100..9900) {
                        editor.writeBasic(basic.copy(speedLimitX100 = it))
                    })
                } }
                item(key = "wheel") { CanValueRow(R.string.motor_wheel, "${basic.wheelX10 / 10.0} in", editable) {
                    onEdit(NumberEdit(R.string.motor_wheel, basic.wheelX10, 10, 60..340) {
                        editor.writeBasic(basic.copy(wheelX10 = it, circumferenceMm = (it.toLong() * 7_979_645 / 1_000_000).toInt()))
                    })
                } }
                item(key = "circumference") { CanValueRow(R.string.motor_circumference, "${basic.circumferenceMm} mm", editable) {
                    onEdit(NumberEdit(R.string.motor_circumference, basic.circumferenceMm, 1, 400..3000) {
                        editor.writeBasic(basic.copy(circumferenceMm = it))
                    })
                } }
            }
            CanSettingsTarget.ASSIST_LIMITS, CanSettingsTarget.START_RESPONSE -> {
                val limits = snapshot.target == CanSettingsTarget.ASSIST_LIMITS
                items(snapshot.levels, key = { "${snapshot.target.name}:$it" }) { index ->
                    val level = index + 1
                    Text(stringResource(R.string.motor_level, level), style = MaterialTheme.typography.titleMedium)
                    repeat(if (limits) 2 else 1) { parameter ->
                        val label = if (!limits) R.string.motor_start_response
                            else if (parameter == 0) R.string.motor_current_limit else R.string.motor_speed_percent
                        val value = snapshot.parameter(parameter, level)
                        CanValueRow(label, "$value${if (limits) " %" else ""}", editable) {
                            onEdit(NumberEdit(label, value, 1, 1..(if (limits) 100 else 8)) {
                                editor.writeParameter(snapshot.target, parameter, level, it)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CanValueRow(label: Int, value: String, editable: Boolean, onEdit: () -> Unit) {
    SettingsCard { NavigationRow(stringResource(label), value, editable, onEdit) }
}
private fun targetLabel(target: CanSettingsTarget): Int = when (target) {
    CanSettingsTarget.BASIC -> R.string.motor_basic
    CanSettingsTarget.ASSIST_LIMITS -> R.string.motor_assist
    CanSettingsTarget.START_RESPONSE -> R.string.motor_start
}
