package com.maybenotcat.ekd01

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maybenotcat.ekd01.device.BafangUartMotorEditor
import com.maybenotcat.ekd01.protocol.*

private enum class Page(val group: StockGroup, val fields: List<Int>) {
    BASIC(StockGroup.BASIC, listOf(0, 1, 22, 23)),
    CURRENT(StockGroup.BASIC, (2..11).toList()),
    SPEED(StockGroup.BASIC, (12..21).toList()),
    PAS(StockGroup.PAS, (0..10).toList()),
    THROTTLE(StockGroup.THROTTLE, (0..5).toList()),
    CALIBRATION(StockGroup.CALIBRATION, emptyList()),
}

@Composable
fun StockBafangScreen(editor: BafangUartMotorEditor, connected: Boolean, onClose: () -> Unit) {
    val state by editor.state.collectAsStateWithLifecycle()
    var page by remember(editor) { mutableStateOf(Page.BASIC) }
    val titles = stringArrayResource(R.array.stock_groups)
    DisposableEffect(editor, connected) {
        if (connected) editor.read(page.group)
        onDispose { editor.invalidate() }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
        ScreenHeader(stringResource(R.string.stock_advanced), onClose)
        if (!connected) {
            Text(stringResource(R.string.stock_offline))
            return@Column
        }
        PrimaryScrollableTabRow(selectedTabIndex = page.ordinal, edgePadding = 0.dp) {
            Page.entries.forEach { target ->
                Tab(selected = target == page, enabled = !state.busy, text = { Text(titles[target.ordinal]) },
                    onClick = {
                        if (state.snapshot?.group != target.group) editor.read(target.group)
                        page = target
                    })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(state.identity.orEmpty(), style = MaterialTheme.typography.labelMedium)
            TextButton(enabled = !state.busy, onClick = { editor.read(page.group) }) { Text(stringResource(R.string.reload)) }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.failed) Text(stringResource(R.string.stock_failed), color = MaterialTheme.colorScheme.error)
        val data = state.snapshot?.takeIf { it.group == page.group } ?: return@Column
        if (data.status == StockStatus.VERIFIED) Text(stringResource(R.string.stock_verified), color = MaterialTheme.colorScheme.primary)
        key(page) {
            LazyColumn {
                if (page == Page.CALIBRATION) {
                    item { CalibrationControls(data, editor) }
                } else {
                    if (page == Page.PAS || page == Page.THROTTLE) item {
                        Text(stringResource(R.string.stock_speed_hint), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (page == Page.BASIC) item {
                        Text(stringResource(R.string.stock_hint), style = MaterialTheme.typography.bodySmall)
                        data.currentCap?.let { cap ->
                            Text(stringResource(R.string.stock_cap) + " · $cap A", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    items(page.fields.size) { i ->
                        val label = when (page) {
                            Page.BASIC -> stringArrayResource(R.array.stock_basic)[i]
                            Page.CURRENT -> stringResource(R.string.stock_current, i)
                            Page.SPEED -> stringResource(R.string.stock_speed, i)
                            Page.PAS -> stringArrayResource(R.array.stock_pas)[i]
                            Page.THROTTLE -> stringArrayResource(R.array.stock_throttle)[i]
                            Page.CALIBRATION -> return@items
                        }
                        val field = page.fields[i]
                        StockRow(label, data.field(field, state.voltageClass), data.fieldValue(field), page == Page.PAS && field == 6) {
                            editor.write(data, field, it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalibrationControls(data: StockBafang, editor: BafangUartMotorEditor) {
    val (saved, current) = data.values
    ListItem(headlineContent = { Text(stringResource(R.string.stock_saved)) }, trailingContent = { Text("$saved") })
    ListItem(headlineContent = { Text(stringResource(R.string.stock_live)) }, trailingContent = { Text("$current") })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        OutlinedButton(enabled = current > -32, onClick = { editor.calibrate(data, StockCalibration.DECREASE) }) { Text("−") }
        OutlinedButton(enabled = current < 32, onClick = { editor.calibrate(data, StockCalibration.INCREASE) }) { Text("+") }
    }
    Button(enabled = current != saved, modifier = Modifier.fillMaxWidth(),
        onClick = { editor.calibrate(data, StockCalibration.SAVE) }) { Text(stringResource(R.string.stock_save)) }
}

@Composable
private fun StockRow(label: String, field: StockField, value: Int, defaultMode: Boolean, save: (Int) -> Unit) {
    val auto = stringResource(if (defaultMode) R.string.stock_default_value else R.string.stock_automatic)
    fun format(n: Int) = n.toBigDecimal().divide(field.scale.toBigDecimal()).stripTrailingZeros().toPlainString()
    val automatic = field.automatic && value == 255
    var open by remember { mutableStateOf(false) }
    ListItem(modifier = Modifier.clickable { open = true }, headlineContent = { Text(label) },
        trailingContent = { Text(if (automatic) auto else format(value), color = MaterialTheme.colorScheme.primary) })
    if (!open) return
    var text by remember { mutableStateOf(if (automatic) "" else format(value)) }
    var useAuto by remember { mutableStateOf(automatic) }
    val result = if (useAuto) 255 else parseScaledNumber(text, field.scale, field.range)
    AlertDialog(onDismissRequest = { open = false }, title = { Text(label) },
        text = {
            Column {
                if (field.automatic) ListItem(headlineContent = { Text(auto) },
                    trailingContent = { Switch(useAuto, { useAuto = it }) })
                OutlinedTextField(text, { text = it }, enabled = !useAuto, singleLine = true,
                    supportingText = {
                        if (!useAuto && field.range == 15..40 && result == 40) {
                            Text(stringResource(R.string.stock_speed_hint))
                        } else {
                            Text(format(field.range.first) + " – " + format(field.range.last))
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = result == null)
            }
        },
        confirmButton = {
            TextButton(enabled = result != null && result != value, onClick = { result?.let(save); open = false }) {
                Text(stringResource(R.string.stock_save))
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } })
}
