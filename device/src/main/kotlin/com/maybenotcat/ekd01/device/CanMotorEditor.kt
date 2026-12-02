package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

fun interface MotorOperations { suspend fun request(opcode: Int, payload: ByteArray): ByteArray }
data class CanEditorState(
    val target: CanSettingsTarget = CanSettingsTarget.BASIC,
    val snapshot: CanMotorSettings? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

/** One editor owns one profile's operations; UI selection never changes its transport. */
class CanMotorEditor(private val operations: MotorOperations, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(CanEditorState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    fun invalidate() {
        generation++
        job?.cancel(); job = null
        mutableState.value = CanEditorState(target = mutableState.value.target)
    }
    fun read(target: CanSettingsTarget = state.value.target) {
        if (state.value.busy) return
        run(target) {
            receive(Opcode.MOTOR_READ, CanMotorSettings.read(target, true))
            poll(target) { it.editable }
        }
    }
    fun writeBasic(values: CanBasicSettings) {
        val before = state.value.snapshot?.takeIf { it.target == CanSettingsTarget.BASIC && it.editable && !state.value.busy } ?: return
        if (before.basic == values) return
        val payload = before.writeBasic(values)
        write(before, payload) { it.basic == values }
    }
    fun writeParameter(target: CanSettingsTarget, parameter: Int, level: Int, value: Int) {
        // A callback from a disposed tab must not modify the newly selected block.
        val before = state.value.snapshot?.takeIf {
            target != CanSettingsTarget.BASIC && it.target == target && it.editable && !state.value.busy
        } ?: return
        if (before.parameter(parameter, level) == value) return
        val payload = before.writeParameter(parameter, level, value)
        write(before, payload) { it.parameter(parameter, level) == value }
    }
    private fun write(before: CanMotorSettings, payload: ByteArray, matches: (CanMotorSettings) -> Boolean) {
        run(before.target) {
            val accepted = receive(Opcode.MOTOR_WRITE, payload)
            check(accepted.state == MotorOperationState.WRITING || accepted.state == MotorOperationState.VERIFYING) { "Missing write acknowledgement" }
            poll(before.target) { snapshot ->
                if (snapshot.editable && snapshot.revision != before.revision) {
                    check(matches(snapshot)) { "Motor readback mismatch" }
                    true
                } else false
            }
        }
    }
    private suspend fun receive(opcode: Int, payload: ByteArray): CanMotorSettings {
        val snapshot = CanMotorSettings.decode(operations.request(opcode, payload))
        currentCoroutineContext().ensureActive()
        check(snapshot.target == mutableState.value.target) { "Motor response target mismatch" }
        mutableState.value = mutableState.value.copy(snapshot = snapshot)
        return snapshot
    }
    private suspend fun poll(target: CanSettingsTarget, complete: (CanMotorSettings) -> Boolean) {
        while (true) {
            delay(250)
            val snapshot = receive(Opcode.MOTOR_READ, CanMotorSettings.read(target, false))
            check(snapshot.state !in setOf(MotorOperationState.TIMEOUT, MotorOperationState.REJECTED,
                MotorOperationState.MISMATCH, MotorOperationState.OFFLINE)) { "Motor operation failed: ${snapshot.state}" }
            if (complete(snapshot)) return
        }
    }
    private fun run(target: CanSettingsTarget, operation: suspend () -> Unit) {
        val token = ++generation
        mutableState.value = CanEditorState(target = target, busy = true)
        job = scope.launch {
            try {
                withTimeout(20_000) { operation() }
            } catch (error: TimeoutCancellationException) {
                if (generation == token) mutableState.value = CanEditorState(target, error = "Motor response timeout")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation == token) mutableState.value = CanEditorState(target, error = error.message)
            } finally {
                if (generation == token) mutableState.value = mutableState.value.copy(busy = false)
            }
        }
    }
}
