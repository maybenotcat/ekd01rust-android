package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.maybenotcat.ekd01.protocol.DisplaySetting
import com.maybenotcat.ekd01.protocol.DisplaySettings
import com.maybenotcat.ekd01.protocol.DisplayAction

private data class SettingOption(val value: Int, val name: String)

/** Display preferences only; backend-specific motor editors are separate screens. */
@Composable
fun SettingsScreen(settings: DisplaySettings?, hardware: String?, activeProtocol: Int?, busy: Boolean,
                   onWrite: (DisplaySetting, Int) -> Unit,
                   onAction: (DisplayAction, Int, Int) -> Unit,
                   onClients: () -> Unit,
                   onMotor: () -> Unit,
                   onFirmware: () -> Unit,
                   onReload: () -> Unit, onClose: () -> Unit) {
    var editing by remember { mutableStateOf<DisplaySetting?>(null) }
    var confirmation by remember { mutableStateOf<DisplayAction?>(null) }
    val context = LocalContext.current
    val rangeNames = stringArrayResource(R.array.bbs_range_options)
    val themeOptions = listOf(SettingOption(0, stringResource(R.string.theme_standard)), SettingOption(1, stringResource(R.string.theme_classic)))
    val bbsModes = listOf(SettingOption(0, stringResource(R.string.mode_standard)), SettingOption(1, stringResource(R.string.mode_sport)))
    val canModes = (0..3).map { SettingOption(it, stringResource(R.string.power_mode_number, it + 1)) }
    fun options(field: DisplaySetting): List<SettingOption> = when (field) {
        DisplaySetting.THEME -> themeOptions
        DisplaySetting.ASSIST_LEVELS -> listOf(3, 5, 9).map { SettingOption(it, "$it") }
        DisplaySetting.LANGUAGE -> listOf(SettingOption(0, "English"), SettingOption(1, "Русский"), SettingOption(2, "Español"))
        DisplaySetting.BATTERY_SOURCE -> listOf("CAN", "48 V", "52 V", "15S", "16S").mapIndexed { index, text -> SettingOption(index, text) }
        DisplaySetting.MOTOR_PROTOCOL -> (if (hardware == "CAN") listOf(SettingOption(0, "Bafang CAN")) else
            listOf(SettingOption(1, "Tongsheng UART"), SettingOption(2, "Bafang UART"), SettingOption(3, "BBS-FW")))
        DisplaySetting.BRIGHTNESS -> (1..5).map { SettingOption(it, "$it") }
        DisplaySetting.AUTO_OFF_MINUTES -> (0..10).map { SettingOption(it, "$it") }
        DisplaySetting.POWER_MODE -> if (activeProtocol == 3) bbsModes else canModes
        DisplaySetting.BBS_RANGE_MODE -> rangeNames.mapIndexed { index, text -> SettingOption(index, text) }
        DisplaySetting.SERVICE_INTERVAL_KM -> (0..10000 step 500).map { SettingOption(it, "$it km") }
        else -> emptyList()
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.display_settings), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        TextButton(enabled = !busy, onClick = onReload) { Text(stringResource(R.string.reload)) }
        TextButton(enabled = !busy, onClick = onClients) { Text(stringResource(R.string.remembered_clients)) }
        TextButton(onClick = onFirmware) { Text(stringResource(R.string.firmware_update)) }
        if (activeProtocol != null && activeProtocol in 0..3) TextButton(enabled = !busy, onClick = onMotor) { Text(stringResource(R.string.motor_settings)) }
        if (settings == null) Text(stringResource(R.string.settings_not_loaded))
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(DisplaySetting.entries.size) { index ->
                val field = DisplaySetting.entries[index]
                val current = settings.values[field]
                val visible = when (field) {
                    DisplaySetting.MOTOR_PROTOCOL -> hardware == "UART"
                    DisplaySetting.ASSIST_LEVELS -> activeProtocol != 1
                    DisplaySetting.POWER_MODE -> activeProtocol == 0 || activeProtocol == 3
                    DisplaySetting.BBS_RANGE_MODE -> activeProtocol == 3 && settings.values[DisplaySetting.MOTOR_PROTOCOL] == 3
                    else -> true
                }
                if (current != null && visible) {
                    val boolean = field in listOf(DisplaySetting.IMPERIAL, DisplaySetting.BLUETOOTH, DisplaySetting.FLIP_SCREEN)
                    ListItem(headlineContent = { Text(stringResource(settingLabel(field))) },
                        supportingContent = { if (!boolean) Text(options(field).firstOrNull { it.value == current }?.name ?: "$current") },
                        trailingContent = {
                            if (boolean) Switch(checked = current != 0, enabled = !busy, onCheckedChange = { onWrite(field, if (it) 1 else 0) })
                            else TextButton(enabled = !busy, onClick = { editing = field }) { Text(stringResource(R.string.change)) }
                        })
                }
            }
            item {
                HorizontalDivider()
                TextButton(enabled = !busy, onClick = {
                    val clock = java.time.LocalTime.now()
                    android.app.TimePickerDialog(context, { _, hour, minute ->
                        onAction(DisplayAction.SET_CLOCK, hour, minute)
                    }, clock.hour, clock.minute, true).show()
                }) { Text(stringResource(R.string.set_clock)) }
            }
            items(4) { index ->
                val action = DisplayAction.entries[index]
                TextButton(enabled = !busy, onClick = { confirmation = action }) {
                    Text(stringResource(actionLabel(action)))
                }
            }
        }
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(stringResource(actionLabel(action))) },
            text = { Text(stringResource(R.string.confirm_action)) },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                onAction(action, 0, 0); confirmation = null
            }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    editing?.let { field ->
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(stringResource(settingLabel(field))) },
            text = { LazyColumn { items(options(field).size) { index ->
                val option = options(field)[index]
                TextButton(enabled = !busy, onClick = { onWrite(field, option.value); editing = null }) { Text(option.name) }
            } } }, confirmButton = { TextButton(onClick = { editing = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

private fun actionLabel(action: DisplayAction): Int = when (action) {
    DisplayAction.RESET_TRIP -> R.string.reset_trip
    DisplayAction.RESET_SERVICE -> R.string.reset_service
    DisplayAction.CLEAR_ERROR_HISTORY -> R.string.clear_errors
    DisplayAction.RESET_DISPLAY_SETTINGS -> R.string.reset_display_settings
    DisplayAction.SET_CLOCK -> R.string.set_clock
}

private fun settingLabel(field: DisplaySetting): Int = when (field) {
    DisplaySetting.THEME -> R.string.setting_theme
    DisplaySetting.BRIGHTNESS -> R.string.setting_brightness
    DisplaySetting.IMPERIAL -> R.string.setting_imperial
    DisplaySetting.ASSIST_LEVELS -> R.string.setting_levels
    DisplaySetting.AUTO_OFF_MINUTES -> R.string.setting_auto_off
    DisplaySetting.BLUETOOTH -> R.string.setting_bluetooth
    DisplaySetting.LANGUAGE -> R.string.setting_language
    DisplaySetting.FLIP_SCREEN -> R.string.setting_flip
    DisplaySetting.BATTERY_SOURCE -> R.string.setting_battery_source
    DisplaySetting.MOTOR_PROTOCOL -> R.string.setting_motor_protocol
    DisplaySetting.POWER_MODE -> R.string.setting_power_mode
    DisplaySetting.SERVICE_INTERVAL_KM -> R.string.setting_service_interval
    DisplaySetting.BBS_RANGE_MODE -> R.string.setting_range_mode
}
