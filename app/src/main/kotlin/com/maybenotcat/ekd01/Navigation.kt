package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.Column
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
    val close = { if (backStack.size > 1) backStack.removeLastOrNull(); Unit }
    fun ready(id: ProfileId) = state.snapshots[id]?.connection?.state == ConnectionState.READY
    NavDisplay(backStack = backStack, onBack = close,
        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
        popTransitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()), entryProvider = entryProvider {
        entry<Main> {
            DisplayScreen(model, onSettings = { backStack.add(DisplaySettingsRoute(it.value)) },
                onInformation = { backStack.add(InformationRoute(it.value)) })
        }
        entry<DisplaySettingsRoute> { route ->
            val id = ProfileId(route.profile)
            LaunchedEffect(id, ready(id)) { if (ready(id)) model.readSettings(id) }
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
            LaunchedEffect(id, ready(id)) { if (ready(id)) model.readDiagnostics(id) }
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
            val batteries by model.batteries.collectAsStateWithLifecycle()
            androidx.lifecycle.compose.LifecycleStartEffect(id, ready(id)) {
                val polling = if (ready(id)) model.watchBattery(id) else null
                onStopOrDispose { polling?.cancel() }
            }
            BatteryScreen(batteries[id], ready(id), onClose = close)
        }
        entry<ClientsRoute> { route ->
            val id = ProfileId(route.profile)
            LaunchedEffect(id, ready(id)) { if (ready(id)) model.readBonds(id) }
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
            UartMotorScreen(editor, ready(id) && state.snapshots[id]?.motorProtocol == route.protocol,
                onAdvanced = { backStack.add(StockBafangRoute(id.value)) }, onClose = close)
        }
        entry<StockBafangRoute> { route ->
            val id = ProfileId(route.profile)
            val snapshot = state.snapshots[id]
            val scope = rememberCoroutineScope()
            val editor = remember(id, snapshot?.sessionGeneration) { model.stockEditor(id, scope) }
            StockBafangScreen(editor, ready(id) && snapshot?.motorProtocol == OriginalUartProtocol.BAFANG.id, close)
        }
        entry<BbsMotorRoute> { route ->
            val id = ProfileId(route.profile)
            val editor = remember(id) { model.bbsEditor(id) }
            LaunchedEffect(id, ready(id)) { if (ready(id)) model.readSettings(id) }
            BbsMotorScreen(editor, ready(id) && state.snapshots[id]?.motorProtocol == 3,
                settings[id] != null && id !in writing, errors[id],
                onRange = { model.writeSetting(id, DisplaySetting.BBS_RANGE_MODE, it) },
                onMode = { model.writeSetting(id, DisplaySetting.POWER_MODE, if (it) 1 else 0) }, onClose = close)
        }
    })
}
