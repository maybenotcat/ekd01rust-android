package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class BbsEditorState(
    val bank: Int = 0, val level: Int = 0,
    val configuration: BbsMotorSettings? = null, val tools: BbsTools? = null,
    val busy: Boolean = false, val error: String? = null,
)

/** One profile's BBS-FW transaction owner; never substitutes a read for a save acknowledgement. */
class BbsMotorEditor(private val operations: MotorOperations, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(BbsEditorState())
    val state = mutableState.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    fun invalidate() {
        generation++; job?.cancel(); job = null
        mutableState.value = BbsEditorState(bank = state.value.bank, level = state.value.level)
    }
    fun read(bank: Int = state.value.bank, level: Int = state.value.level, refresh: Boolean = true) {
        if (state.value.busy) return
        require(bank in 0..1 && level in 0..9)
        mutableState.update { it.copy(bank = bank, level = level) }
        run {
            receiveConfiguration(BbsMotorSettings.read(bank, level, refresh))
            pollConfiguration { it.editable }
        }
    }
    fun write(edits: Map<BbsField, Int>) {
        val before = state.value.configuration?.takeIf { it.editable && !state.value.busy } ?: return
        val changed = edits.filter { (field, value) -> before.parameters.singleOrNull { it.field == field }?.value != value }
        if (changed.isEmpty()) return
        val payload = before.write(changed)
        run {
            val accepted = receiveConfiguration(payload, Opcode.MOTOR_WRITE)
            check(accepted.state == BbsOperationState.WRITING || accepted.state == BbsOperationState.VERIFYING) { "Missing BBS write acknowledgement" }
            val nativeRevision = accepted.nativeRevision
            check(nativeRevision != before.nativeRevision) { "BBS write revision did not advance" }
            pollConfiguration { confirmed ->
                if (confirmed.editable && confirmed.verifiedRevision == nativeRevision) {
                    check(changed.all { (field, value) -> confirmed.parameters.any { it.field == field && it.value == value } }) { "BBS readback mismatch" }
                    true
                } else false
            }
        }
    }
    fun tool(tool: BbsTool, value: Int) {
        if (state.value.busy) return
        val before = state.value.tools ?: return
        val payload = before.write(tool, value)
        run {
            receiveTools(payload, Opcode.MOTOR_WRITE)
            while (true) {
                delay(250)
                val confirmed = receiveTools(BbsTools.read())
                terminal(confirmed.state)
                val done = when (tool) {
                    BbsTool.RESET -> confirmed.configKnown && confirmed.resetSerial != before.resetSerial && confirmed.state in readyStates
                    BbsTool.CALIBRATE_VOLTAGE -> confirmed.state == BbsOperationState.VERIFIED && confirmed.calibration == value
                    BbsTool.LOGGING -> confirmed.state in readyStates && confirmed.logging == (value != 0)
                }
                if (done) break
            }
            if (state.value.tools?.configKnown == true) receiveConfiguration(BbsMotorSettings.read(state.value.bank, state.value.level, false))
        }
    }
    suspend fun refreshTools() { receiveTools(BbsTools.read()) }
    fun watchTools(): Job = scope.launch {
        while (true) {
            try { receiveTools(BbsTools.read()) }
            catch (error: CancellationException) {
                if (!currentCoroutineContext().isActive) throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(error = error.message) }
            }
            delay(1000)
        }
    }
    private suspend fun receiveConfiguration(payload: ByteArray, opcode: Int = Opcode.MOTOR_READ): BbsMotorSettings {
        val snapshot = BbsMotorSettings.decode(operations.request(opcode, payload))
        currentCoroutineContext().ensureActive()
        check(snapshot.bank == state.value.bank && snapshot.level == state.value.level) { "BBS context mismatch" }
        mutableState.update { it.copy(configuration = snapshot) }
        return snapshot
    }
    private suspend fun receiveTools(payload: ByteArray, opcode: Int = Opcode.MOTOR_READ): BbsTools {
        val snapshot = BbsTools.decode(operations.request(opcode, payload))
        currentCoroutineContext().ensureActive()
        mutableState.update { it.copy(tools = snapshot) }
        return snapshot
    }
    private suspend fun pollConfiguration(complete: (BbsMotorSettings) -> Boolean) {
        while (true) {
            delay(250)
            val snapshot = receiveConfiguration(BbsMotorSettings.read(state.value.bank, state.value.level, false))
            terminal(snapshot.state)
            if (complete(snapshot)) return
        }
    }
    private fun terminal(state: BbsOperationState) {
        check(state !in setOf(BbsOperationState.TIMEOUT, BbsOperationState.REJECTED, BbsOperationState.MISMATCH,
            BbsOperationState.UNCONFIRMED, BbsOperationState.UNSUPPORTED, BbsOperationState.OFFLINE)) { "BBS operation failed: $state" }
    }
    private fun run(operation: suspend () -> Unit) {
        val token = ++generation
        mutableState.update { it.copy(busy = true, error = null, configuration = null) }
        job = scope.launch {
            try { withTimeout(20_000) { operation() } }
            catch (error: TimeoutCancellationException) {
                if (token == generation) mutableState.update { it.copy(configuration = null, error = "BBS response timeout") }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (token == generation) mutableState.update { it.copy(configuration = null, error = error.message) }
            } finally { if (token == generation) mutableState.update { it.copy(busy = false) } }
        }
    }
    private companion object {
        val readyStates = setOf(BbsOperationState.LOADED, BbsOperationState.VERIFIED)
    }
}
