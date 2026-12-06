package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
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
    val themeOptions = listOf(SettingOption(0, stringResource(R.string.theme_standard)), SettingOption(1, stringResource(R.string.theme_classic)), SettingOption(2, "DZ50"))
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
    val groups = listOf(
        R.string.settings_appearance to listOf(DisplaySetting.THEME, DisplaySetting.BRIGHTNESS, DisplaySetting.FLIP_SCREEN,
            DisplaySetting.IMPERIAL, DisplaySetting.LANGUAGE, DisplaySetting.AUTO_OFF_MINUTES),
        R.string.settings_ride to listOf(DisplaySetting.ASSIST_LEVELS, DisplaySetting.BATTERY_SOURCE,
            DisplaySetting.MOTOR_PROTOCOL, DisplaySetting.POWER_MODE, DisplaySetting.BBS_RANGE_MODE),
        R.string.settings_connection to listOf(DisplaySetting.BLUETOOTH),
        R.string.settings_maintenance to listOf(DisplaySetting.SERVICE_INTERVAL_KM),
    )
    fun visible(field: DisplaySetting): Boolean = when (field) {
        DisplaySetting.MOTOR_PROTOCOL -> hardware == "UART"
        DisplaySetting.ASSIST_LEVELS -> activeProtocol != 1
        DisplaySetting.POWER_MODE -> activeProtocol == 0 || activeProtocol == 3
        DisplaySetting.BBS_RANGE_MODE -> activeProtocol == 3 && settings?.values?.get(DisplaySetting.MOTOR_PROTOCOL) == 3
        else -> true
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        ScreenHeader(stringResource(R.string.display_settings), onClose)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SettingsCard {
                    if (activeProtocol != null && activeProtocol in 0..3) {
                        NavigationRow(stringResource(R.string.motor_settings),
                            subtitle = when (activeProtocol) { 0 -> "Bafang CAN"; 1 -> "Tongsheng UART"; 2 -> "Bafang UART"; else -> "BBS-FW" },
                            enabled = !busy, onClick = onMotor)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    NavigationRow(stringResource(R.string.firmware_update), onClick = onFirmware)
                }
            }
            if (settings == null) item {
                Spacer(Modifier.height(16.dp))
                MessageCard(stringResource(R.string.settings_not_loaded))
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp)) }
            groups.forEach { (title, fields) ->
                val available = fields.filter { visible(it) && settings?.values?.containsKey(it) == true }
                if (available.isNotEmpty() || title == R.string.settings_connection || title == R.string.settings_maintenance) {
                    item(key = title) {
                        SectionTitle(stringResource(title))
                        SettingsCard {
                            available.forEachIndexed { index, field ->
                                val current = settings!!.values.getValue(field)
                                val boolean = field in listOf(DisplaySetting.IMPERIAL, DisplaySetting.BLUETOOTH, DisplaySetting.FLIP_SCREEN)
                                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                if (boolean) ListItem(headlineContent = { Text(stringResource(settingLabel(field))) },
                                    trailingContent = { Switch(checked = current != 0, enabled = !busy,
                                        onCheckedChange = { onWrite(field, if (it) 1 else 0) }) })
                                else NavigationRow(stringResource(settingLabel(field)),
                                    options(field).firstOrNull { it.value == current }?.name ?: "$current", !busy) { editing = field }
                            }
                            if (title == R.string.settings_connection) {
                                if (available.isNotEmpty()) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                NavigationRow(stringResource(R.string.remembered_clients), enabled = !busy, onClick = onClients)
                            }
                            if (title == R.string.settings_maintenance) {
                                if (available.isNotEmpty()) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                NavigationRow(stringResource(R.string.set_clock), enabled = !busy && settings != null) {
                                    val clock = java.time.LocalTime.now()
                                    android.app.TimePickerDialog(context, { _, hour, minute ->
                                        onAction(DisplayAction.SET_CLOCK, hour, minute)
                                    }, clock.hour, clock.minute, true).show()
                                }
                                DisplayAction.entries.filter { it != DisplayAction.SET_CLOCK }.forEach { action ->
                                    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    NavigationRow(stringResource(actionLabel(action)), enabled = !busy && settings != null) { confirmation = action }
                                }
                            }
                        }
                    }
                }
            }
            item {
                TextButton(enabled = !busy, onClick = onReload,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.reload)) }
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
                ListItem(headlineContent = { Text(option.name) },
                    leadingContent = { RadioButton(selected = settings?.values?.get(field) == option.value, onClick = null) },
                    modifier = Modifier.clickable(enabled = !busy) { onWrite(field, option.value); editing = null })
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

@androidx.compose.ui.tooling.preview.Preview(name = "Settings EN", locale = "en", widthDp = 360, heightDp = 800)
@androidx.compose.ui.tooling.preview.Preview(name = "Settings RU large text", locale = "ru", fontScale = 1.3f, widthDp = 360, heightDp = 800)
@Composable
private fun SettingsPreview() = com.maybenotcat.ekd01.ui.theme.EKD01Theme(darkTheme = false) {
    Surface(color = MaterialTheme.colorScheme.background) {
        SettingsScreen(DisplaySettings(1, mapOf(DisplaySetting.THEME to 0, DisplaySetting.BRIGHTNESS to 4,
            DisplaySetting.FLIP_SCREEN to 0, DisplaySetting.IMPERIAL to 0, DisplaySetting.LANGUAGE to 0,
            DisplaySetting.AUTO_OFF_MINUTES to 5, DisplaySetting.ASSIST_LEVELS to 5,
            DisplaySetting.BATTERY_SOURCE to 0, DisplaySetting.BLUETOOTH to 1,
            DisplaySetting.POWER_MODE to 0, DisplaySetting.SERVICE_INTERVAL_KM to 500)),
            "CAN", 0, false, { _, _ -> }, { _, _, _ -> }, {}, {}, {}, {}, {})
    }
}
