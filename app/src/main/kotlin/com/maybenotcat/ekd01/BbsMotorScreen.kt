package com.maybenotcat.ekd01

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.BbsMotorEditor
import com.maybenotcat.ekd01.protocol.*

@Composable
fun BbsMotorScreen(editor: BbsMotorEditor, connected: Boolean, preferencesReady: Boolean, preferenceError: String?,
                   onRange: (Int) -> Unit, onMode: (Boolean) -> Unit, onClose: () -> Unit) {
    val state by editor.state.collectAsStateWithLifecycle()
    var pageName by rememberSaveable { mutableStateOf(BbsPage.GENERAL.name) }
    val page = BbsPage.valueOf(pageName)
    var selectedLevel by rememberSaveable { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf(false) }
    var number by remember { mutableStateOf<NumberEdit?>(null) }
    var choice by remember { mutableStateOf<BbsParameter?>(null) }
    var rangeChoice by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    val snapshot = state.configuration
    val tools = state.tools
    val editable = connected && !state.busy && snapshot?.editable == true
    val toolsEditable = connected && !state.busy && tools?.firmware != null
    LaunchedEffect(editor) { editor.read() }
    DisposableEffect(editor, page) {
        val polling = if (page == BbsPage.TOOLS || page == BbsPage.INFORMATION) editor.watchTools() else null
        onDispose { polling?.cancel() }
    }
    BackHandler(selectedLevel != null) { selectedLevel = null }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("BBS-FW", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { if (selectedLevel != null) selectedLevel = null else onClose() }) { Text(stringResource(R.string.close)) }
        }
        Box {
            TextButton(enabled = !state.busy, onClick = { menu = true }) { Text(stringResource(page.label)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                BbsPage.entries.forEach { destination -> DropdownMenuItem(text = { Text(stringResource(destination.label)) }, onClick = {
                    pageName = destination.name; selectedLevel = null; menu = false
                }) }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        preferenceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (snapshot?.restartRequired == true || tools?.restartRequired == true) Text(stringResource(R.string.bbs_restart))
        TextButton(enabled = connected && !state.busy, onClick = { editor.read() }) { Text(stringResource(R.string.reload)) }
        LazyColumn {
            if (page == BbsPage.TOOLS) {
                item { ListItem(headlineContent = { Text(stringResource(R.string.bbs_logging)) }, trailingContent = {
                    Switch(checked = tools?.logging == true, enabled = toolsEditable && tools.logging != null,
                        onCheckedChange = { editor.tool(BbsTool.LOGGING, if (it) 1 else 0) })
                }) }
                item { TextButton(enabled = toolsEditable, onClick = {
                    number = NumberEdit(R.string.bbs_calibrate, tools?.calibration ?: 5200, 100, 100..10000) { editor.tool(BbsTool.CALIBRATE_VOLTAGE, it) }
                }) { Text(stringResource(R.string.bbs_calibrate)) } }
                item { TextButton(enabled = toolsEditable, onClick = { reset = true }) { Text(stringResource(R.string.bbs_reset)) } }
                item { TextButton(enabled = toolsEditable && preferencesReady, onClick = { rangeChoice = true }) { Text(stringResource(R.string.setting_range_mode)) } }
                item { ListItem(headlineContent = { Text(stringResource(R.string.bbs_sport)) }, trailingContent = {
                    Switch(checked = tools?.powerMode?.let { it != 0 } ?: false, enabled = toolsEditable && preferencesReady, onCheckedChange = onMode)
                }) }
            } else if (page == BbsPage.INFORMATION) {
                item { BbsInfo(R.string.firmware_build, tools?.firmware?.let { "${it.major}.${it.minor}.${it.patch}" }) }
                item { BbsInfo(R.string.bbs_schema, tools?.firmware?.schema?.toString()) }
                item { BbsInfo(R.string.bbs_controller, tools?.firmware?.controller?.toString()) }
                item { BbsInfo(R.string.bbs_event_count, tools?.eventCount?.toString()) }
                item { BbsInfo(R.string.bbs_event, tools?.event?.let { "${it.code}${it.value?.let { value -> ": $value" } ?: ""}" }) }
                item { BbsInfo(R.string.bbs_range, tools?.rangeRaw?.takeIf { connected }?.toString()) }
                item { BbsInfo(R.string.bbs_calibrate, tools?.calibration?.let { "${it / 100.0} V" }) }
            } else if ((page == BbsPage.STANDARD || page == BbsPage.SPORT) && selectedLevel == null) {
                items(10) { level -> TextButton(enabled = connected && !state.busy, onClick = {
                    selectedLevel = level
                    editor.read(if (page == BbsPage.SPORT) 1 else 0, level, refresh = false)
                }) { Text(stringResource(R.string.motor_level, level)) } }
            } else {
                val parameters = snapshot?.parameters.orEmpty().filter {
                    if (page == BbsPage.STANDARD || page == BbsPage.SPORT) it.field.id >= 30 else it.field.id < 30 && it.field.page() == page
                }
                if (selectedLevel != null) item { Text(stringResource(R.string.motor_level, selectedLevel!!), style = MaterialTheme.typography.titleMedium) }
                items(parameters.size) { index ->
                    val parameter = parameters[index]
                    val options = bbsChoices(parameter.field)
                    val boolean = parameter.minimum == 0 && parameter.maximum == 1 && parameter.field != BbsField.UNITS
                    ListItem(headlineContent = { Text(stringResource(parameter.field.label())) },
                        supportingContent = { if (!boolean) Text(bbsValue(parameter)) }, trailingContent = {
                            if (boolean) Switch(checked = parameter.value != 0, enabled = editable,
                                onCheckedChange = { editor.write(mapOf(parameter.field to if (it) 1 else 0)) })
                            else TextButton(enabled = editable, onClick = {
                                if (options != null) choice = parameter
                                else {
                                    val factor = if (parameter.field == BbsField.PAS_STOP) 10 else 1
                                    number = NumberEdit(parameter.field.label(), parameter.value * factor, parameter.field.scale(),
                                        parameter.minimum * factor..parameter.maximum * factor, step = factor) {
                                        editor.write(mapOf(parameter.field to it / factor))
                                    }
                                }
                            }) { Text(stringResource(R.string.change)) }
                        })
                }
            }
        }
    }
    number?.let { NumberEditDialog(it, connected && !state.busy) { number = null } }
    choice?.let { parameter ->
        val options = bbsChoices(parameter.field).orEmpty()
        AlertDialog(onDismissRequest = { choice = null }, title = { Text(stringResource(parameter.field.label())) }, text = {
            LazyColumn {
                items(options.size) { value ->
                    if (value in parameter.minimum..parameter.maximum) {
                        TextButton(enabled = editable, onClick = {
                            editor.write(mapOf(parameter.field to value)); choice = null
                        }) { Text(options[value]) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { choice = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    if (rangeChoice) {
        val options = androidx.compose.ui.res.stringArrayResource(R.array.bbs_range_options)
        AlertDialog(onDismissRequest = { rangeChoice = false }, title = { Text(stringResource(R.string.setting_range_mode)) }, text = {
            Column {
                options.forEachIndexed { index, text ->
                    TextButton(enabled = toolsEditable && preferencesReady, onClick = {
                        onRange(index); rangeChoice = false
                    }) { Text(text) }
                }
            }
        }, confirmButton = { TextButton(onClick = { rangeChoice = false }) { Text(stringResource(android.R.string.cancel)) } })
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text(stringResource(R.string.bbs_reset)) },
        text = { Text(stringResource(R.string.confirm_action)) }, confirmButton = {
            TextButton(enabled = toolsEditable, onClick = { editor.tool(BbsTool.RESET, 1); reset = false }) { Text(stringResource(android.R.string.ok)) }
        }, dismissButton = { TextButton(onClick = { reset = false }) { Text(stringResource(android.R.string.cancel)) } })
}
@Composable
private fun BbsInfo(label: Int, value: String?) { ListItem(headlineContent = { Text(stringResource(label)) }, supportingContent = { Text(value ?: "—") }) }
