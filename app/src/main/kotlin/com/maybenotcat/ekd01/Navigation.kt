package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.maybenotcat.ekd01.device.ConnectionState
import com.maybenotcat.ekd01.device.ProfileId
import com.maybenotcat.ekd01.protocol.OriginalUartProtocol
import com.maybenotcat.ekd01.protocol.DisplaySetting

@Composable
fun MainNavigation(model: DisplayViewModel = viewModel()) {
    val backStack = rememberNavBackStack(Main)
    val state by model.state.collectAsStateWithLifecycle()
    val errors by model.errors.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val writing by model.writing.collectAsStateWithLifecycle()
    val diagnostics by model.diagnostics.collectAsStateWithLifecycle()
    val bonds by model.bonds.collectAsStateWithLifecycle()
    val batteries by model.batteries.collectAsStateWithLifecycle()
    val close = { if (backStack.size > 1) backStack.removeLastOrNull(); Unit }
    fun ready(id: ProfileId) = state.snapshots[id]?.connection?.state == ConnectionState.READY
    NavDisplay(backStack = backStack, onBack = close,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()), entryProvider = entryProvider {
        entry<Main> {
            DisplayScreen(model, onSettings = { backStack.add(DisplaySettingsRoute(it.value)) },
                onInformation = { backStack.add(InformationRoute(it.value)) })
        }
        entry<DisplaySettingsRoute> { route ->
            val id = ProfileId(route.profile)
            LaunchedEffect(id) { model.readSettings(id) }
            Column {
                errors[id]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                SettingsScreen(settings[id], state.snapshots[id]?.hardware, state.snapshots[id]?.motorProtocol,
                    id in writing || !ready(id),
                    onWrite = { field, value -> model.writeSetting(id, field, value) },
                    onAction = { action, hour, minute -> model.action(id, action, hour, minute) },
                    onClients = { backStack.add(ClientsRoute(id.value)) },
                    onFirmware = { backStack.add(FirmwareRoute(id.value)) },
                    onMotor = {
                        when (val protocol = state.snapshots[id]?.motorProtocol) {
                            0 -> backStack.add(CanMotorRoute(id.value))
                            1, 2 -> backStack.add(UartMotorRoute(id.value, protocol))
                            3 -> backStack.add(BbsMotorRoute(id.value))
                        }
                    },
                    onReload = { model.readSettings(id) }, onClose = close)
            }
        }
        entry<InformationRoute> { route ->
            val id = ProfileId(route.profile)
            val units = remember(model, id) { model.imperial(id) }
            val imperial by units.collectAsStateWithLifecycle(initialValue = false)
            LaunchedEffect(id) { model.readDiagnostics(id) }
            InformationScreen(diagnostics[id], state.snapshots[id],
                error = errors[id], imperial = imperial,
                onBattery = { backStack.add(BatteryRoute(id.value)) },
                onReload = { model.readDiagnostics(id) }, onClose = close)
        }
        entry<FirmwareRoute> { route ->
            val id = ProfileId(route.profile)
            FirmwareScreen(model.updater(id), state.snapshots[id], onClose = close)
        }
        entry<BatteryRoute> { route ->
            val id = ProfileId(route.profile)
            DisposableEffect(id) { val polling = model.watchBattery(id); onDispose { polling.cancel() } }
            BatteryScreen(batteries[id], ready(id), onClose = close)
        }
        entry<ClientsRoute> { route ->
            val id = ProfileId(route.profile)
            LaunchedEffect(id) { model.readBonds(id) }
            ClientsScreen(bonds[id], id in writing || !ready(id), errors[id],
                onReload = { model.readBonds(id) }, onRevoke = { model.revokeBond(id, it) }, onClose = close)
        }
        entry<CanMotorRoute> { route ->
            val id = ProfileId(route.profile)
            val editor = remember(id) { model.canEditor(id) }
            CanMotorScreen(editor, ready(id), onClose = close)
        }
        entry<UartMotorRoute> { route ->
            val id = ProfileId(route.profile)
            val protocol = OriginalUartProtocol.entries.single { it.id == route.protocol }
            val editor = remember(id, protocol) { model.uartEditor(id, protocol) }
            UartMotorScreen(editor, ready(id), onClose = close)
        }
        entry<BbsMotorRoute> { route ->
            val id = ProfileId(route.profile)
            val editor = remember(id) { model.bbsEditor(id) }
            LaunchedEffect(id) { model.readSettings(id) }
            BbsMotorScreen(editor, ready(id) && state.snapshots[id]?.motorProtocol == 3,
                settings[id] != null && id !in writing, errors[id],
                onRange = { model.writeSetting(id, DisplaySetting.BBS_RANGE_MODE, it) },
                onMode = { model.writeSetting(id, DisplaySetting.POWER_MODE, if (it) 1 else 0) }, onClose = close)
        }
    })
}
