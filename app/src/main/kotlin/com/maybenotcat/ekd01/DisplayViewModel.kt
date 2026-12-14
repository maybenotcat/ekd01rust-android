package com.maybenotcat.ekd01

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maybenotcat.ekd01.device.*
import com.maybenotcat.ekd01.protocol.Opcode
import com.maybenotcat.ekd01.protocol.DisplaySetting
import com.maybenotcat.ekd01.protocol.DisplaySettings
import com.maybenotcat.ekd01.protocol.DisplayAction
import com.maybenotcat.ekd01.protocol.Diagnostics
import com.maybenotcat.ekd01.protocol.BondIdentity
import com.maybenotcat.ekd01.protocol.BondList
import com.maybenotcat.ekd01.protocol.BatterySnapshot
import com.maybenotcat.ekd01.protocol.OriginalUartProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

data class DisplayUiState(
    val profiles: List<DisplayProfile> = emptyList(),
    val selected: ProfileId? = null,
    val snapshots: Map<ProfileId, DeviceSnapshot> = emptyMap(),
    val error: String? = null,
)
data class BatterySample(val data: BatterySnapshot, val receivedMillis: Long)

/** Every operation captures its profile before suspension; selection is presentation only. */
class DisplayViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as Ekd01Application
    fun updater(id: ProfileId) = app.updater(id)
    val scanner = DisplayScanner(app, viewModelScope)
    private val operationError = MutableStateFlow<String?>(null)
    private val safeProfiles = app.profiles.profiles.catch { error -> report(null, error.message); emit(emptyList()) }
    private val safeSelected = app.profiles.selected.catch { error -> report(null, error.message); emit(null) }
    private val globalError = combine(operationError, app.devices.error) { operation, repository -> operation ?: repository }
    private val navigationDevices = app.devices.snapshots.navigationSnapshots()
    fun telemetry(id: ProfileId) = app.devices.snapshots.liveTelemetry(id) { android.os.SystemClock.elapsedRealtime() }
    fun imperial(id: ProfileId) = app.devices.snapshots.map { it[id]?.telemetry?.imperial ?: false }.distinctUntilChanged()
    private val profileErrors = MutableStateFlow<Map<ProfileId, String>>(emptyMap())
    val errors = profileErrors.asStateFlow()
    private val mutableSettings = MutableStateFlow<Map<ProfileId, DisplaySettings>>(emptyMap())
    val settings = mutableSettings.asStateFlow()
    private val mutableWriting = MutableStateFlow<Set<ProfileId>>(emptySet())
    val writing = mutableWriting.asStateFlow()
    private val mutableDiagnostics = MutableStateFlow<Map<ProfileId, Diagnostics>>(emptyMap())
    val diagnostics = mutableDiagnostics.asStateFlow()
    private val mutableBonds = MutableStateFlow<Map<ProfileId, BondList>>(emptyMap())
    val bonds = mutableBonds.asStateFlow()
    private val mutableBatteries = MutableStateFlow<Map<ProfileId, BatterySample>>(emptyMap())
    val batteries = mutableBatteries.asStateFlow()
    private val canEditors = mutableMapOf<ProfileId, CanMotorEditor>()
    private val bbsEditors = mutableMapOf<ProfileId, BbsMotorEditor>()
    fun stockEditor(id: ProfileId, scope: kotlinx.coroutines.CoroutineScope) =
        BafangUartMotorEditor(MotorOperations { opcode, payload -> app.devices.request(id, opcode, payload) }, scope)
    fun bbsEditor(id: ProfileId): BbsMotorEditor = bbsEditors.getOrPut(id) {
        BbsMotorEditor(MotorOperations { opcode, payload -> app.devices.request(id, opcode, payload) }, viewModelScope)
    }
    private val uartEditors = mutableMapOf<Pair<ProfileId, OriginalUartProtocol>, UartMotorEditor>()
    fun uartEditor(id: ProfileId, protocol: OriginalUartProtocol): UartMotorEditor = uartEditors.getOrPut(id to protocol) {
        UartMotorEditor(protocol, MotorOperations { opcode, payload -> app.devices.request(id, opcode, payload) }, viewModelScope)
    }
    fun canEditor(id: ProfileId): CanMotorEditor = canEditors.getOrPut(id) {
        CanMotorEditor(MotorOperations { opcode, payload -> app.devices.request(id, opcode, payload) }, viewModelScope)
    }
    init {
        viewModelScope.launch {
            var previouslyReady = emptySet<ProfileId>()
            app.devices.snapshots.map { snapshots ->
                snapshots.filterValues { it.connection.state == ConnectionState.READY }.keys.toSet()
            }.distinctUntilChanged().collect { ready ->
                mutableSettings.update { it.filterKeys { id -> id in ready } }
                mutableBonds.update { it.filterKeys { id -> id in ready } }
                mutableDiagnostics.update { it.filterKeys { id -> id in ready } }
                mutableBatteries.update { it.filterKeys { id -> id in ready } }
                canEditors.filterKeys { it in previouslyReady && it !in ready }.values.forEach { it.invalidate() }
                bbsEditors.filterKeys { it in previouslyReady && it !in ready }.values.forEach { it.invalidate() }
                uartEditors.filterKeys { it.first in previouslyReady && it.first !in ready }.values.forEach { it.invalidate() }
                previouslyReady = ready
            }
        }
    }
    fun watchBattery(id: ProfileId): Job = viewModelScope.launch {
        while (true) {
            try {
                val data = BatterySnapshot.decode(app.devices.request(id, Opcode.BATTERY))
                mutableBatteries.update { it + (id to BatterySample(data, android.os.SystemClock.elapsedRealtime())) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                report(id, error.message)
            }
            delay(1000)
        }
    }
    fun readBonds(id: ProfileId) = execute(id) {
        val result = BondList.decode(app.devices.request(id, Opcode.BONDS))
        mutableBonds.update { it + (id to result) }
    }
    fun revokeBond(id: ProfileId, client: BondIdentity) {
        if (id in mutableWriting.value) return
        val before = mutableBonds.value[id] ?: return
        report(id, null)
        mutableWriting.update { it + id }
        viewModelScope.launch {
            try {
                app.devices.request(id, Opcode.BONDS, before.revoke(client))
                // Revoking this phone may disconnect it before another read can finish.
                val next = before.copy(generation = (before.generation + 1) and 0xffff_ffffL,
                    clients = before.clients - client)
                mutableBonds.update { it + (id to next) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableBonds.update { it - id }
                report(id, error.message)
            } finally { mutableWriting.update { it - id } }
        }
    }
    fun readDiagnostics(id: ProfileId) {
        mutableDiagnostics.update { it - id }
        execute(id) {
            val result = Diagnostics.decode(app.devices.request(id, Opcode.DIAGNOSTICS))
            mutableDiagnostics.update { it + (id to result) }
        }
    }
    val state = combine(safeProfiles, safeSelected, navigationDevices, globalError, profileErrors) {
        profiles, selected, snapshots, error, errors -> DisplayUiState(profiles, selected, snapshots, selected?.let { errors[it] } ?: error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DisplayUiState())
    private var walk: Job? = null
    private var walkProfile: ProfileId? = null

    fun select(id: ProfileId) {
        stopWalk()
        execute { app.profiles.select(id) }
    }
    fun add(display: DiscoveredDisplay) = execute {
        scanner.stop()
        val existing = app.profiles.profiles.first().firstOrNull { it.address == display.address }
        val profile = existing?.copy(reconnect = true) ?: DisplayProfile(
            ProfileId(UUID.randomUUID().toString()), display.name, display.address, reconnect = true)
        app.profiles.put(profile)
        app.devices.retryNow(profile.id)
        app.profiles.select(profile.id)
        startService()
    }
    fun reconnect(id: ProfileId) = execute(id) {
        app.profiles.update(id) { it.copy(reconnect = true) }
        app.devices.retryNow(id)
        startService()
    }
    fun disconnect(id: ProfileId) = execute(id) {
        if (walkProfile == id) stopWalk()
        app.devices.disconnect(id)
    }
    fun reportForgetFailure(id: ProfileId) = report(id, app.getString(R.string.forget_bond_failed))
    fun forget(id: ProfileId) = execute(id) {
        if (walkProfile == id) stopWalk()
        app.forgetUpdater(id)
        app.profiles.remove(id)
    }
    fun rename(id: ProfileId, name: String) = execute(id) {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 64)
        app.profiles.update(id) { it.copy(name = trimmed) }
    }
    fun assist(id: ProfileId, level: Int) = control(id, 0, level)
    fun lights(id: ProfileId, enabled: Boolean) = control(id, 1, if (enabled) 1 else 0)
    fun shutdown(id: ProfileId) = control(id, 2, 1)
    fun readSettings(id: ProfileId) {
        mutableSettings.update { it - id }
        execute(id) {
            val result = DisplaySettings.decode(app.devices.request(id, Opcode.SETTINGS_READ))
            mutableSettings.update { it + (id to result) }
        }
    }
    fun writeSetting(id: ProfileId, field: DisplaySetting, value: Int) {
        if (id in mutableWriting.value) return
        val before = mutableSettings.value[id] ?: return
        report(id, null)
        mutableWriting.update { it + id }
        viewModelScope.launch {
            try {
                val response = app.devices.request(id, Opcode.SETTINGS_WRITE, before.write(field, value))
                require(response.size == 4)
                val revision = java.nio.ByteBuffer.wrap(response).order(java.nio.ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffff_ffffL
                val confirmed = if (field == DisplaySetting.BLUETOOTH && value == 0)
                    before.copy(revision = revision, values = before.values + (field to value))
                    else DisplaySettings.decode(app.devices.request(id, Opcode.SETTINGS_READ))
                mutableSettings.update { it + (id to confirmed) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                // Discard the stale revision. Re-entry explicitly reads it again.
                mutableSettings.update { it - id }
                report(id, error.message)
            } finally { mutableWriting.update { it - id } }
        }
    }
    fun startWalk(id: ProfileId) {
        stopWalk()
        report(id, null)
        walkProfile = id
        walk = viewModelScope.launch {
            try {
                while (true) {
                    app.devices.request(id, Opcode.CONTROLS, byteArrayOf(3, 1))
                    delay(350)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                report(id, error.message)
            }
        }
    }
    fun action(id: ProfileId, action: DisplayAction, hour: Int = 0, minute: Int = 0) {
        if (id in mutableWriting.value) return
        val before = mutableSettings.value[id] ?: return
        report(id, null)
        mutableWriting.update { it + id }
        viewModelScope.launch {
            try {
                app.devices.request(id, Opcode.ACTION, before.action(action, hour, minute))
                val confirmed = DisplaySettings.decode(app.devices.request(id, Opcode.SETTINGS_READ))
                mutableSettings.update { it + (id to confirmed) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableSettings.update { it - id }
                report(id, error.message)
            } finally { mutableWriting.update { it - id } }
        }
    }
    fun stopWalk() {
        walk?.cancel(); walk = null
        val id = walkProfile ?: return
        walkProfile = null
        // The firmware lease also expires if this best-effort release cannot arrive.
        control(id, 3, 0)
    }
    fun dismissError() { operationError.value = null; state.value.selected?.let { report(it, null) } }
    private fun control(id: ProfileId, command: Int, value: Int) = execute(id) {
        require(value in 0..255)
        app.devices.request(id, Opcode.CONTROLS, byteArrayOf(command.toByte(), value.toByte()))
    }
    private fun startService() {
        ContextCompat.startForegroundService(app, Intent(app, ConnectionService::class.java))
    }
    private fun report(id: ProfileId?, message: String?) {
        if (id == null) operationError.value = message
        else profileErrors.update { if (message == null) it - id else it + (id to message) }
    }
    private fun execute(id: ProfileId? = null, operation: suspend () -> Unit) {
        report(id, null)
        viewModelScope.launch {
            try { operation() } catch (error: Exception) {
                if (error is CancellationException) throw error
                report(id, error.message)
            }
        }
    }
    override fun onCleared() {
        scanner.stop()
        walk?.cancel()
        // A disappearing UI never leaves walk latched: renewal stops and the lease expires.
        super.onCleared()
    }
}
