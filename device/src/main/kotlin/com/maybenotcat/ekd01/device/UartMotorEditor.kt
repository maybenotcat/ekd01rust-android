package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UartEditorState(val snapshot: UartMotorSettings? = null, val busy: Boolean = false, val error: String? = null)
/** Local display persistence is not an acknowledgement from either original UART motor. */
class UartMotorEditor(val protocol: OriginalUartProtocol, private val operations: MotorOperations, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(UartEditorState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var generation = 0L
    fun invalidate() { generation++; job?.cancel(); job = null; mutableState.value = UartEditorState() }
    fun read() {
        if (state.value.busy) return
        run {
            receive(Opcode.MOTOR_READ, UartMotorSettings.read(protocol, true))
            awaitReady()
        }
    }
    fun write(speedLimit: Int, wheelX10: Int) {
        val before = state.value.snapshot?.takeIf { it.ready && !state.value.busy } ?: return
        if (before.speedLimit == speedLimit && before.wheelX10 == wheelX10 && before.persisted) return
        val payload = before.write(speedLimit, wheelX10)
        run {
            receive(Opcode.MOTOR_WRITE, payload)
            awaitReady()
            val saved = state.value.snapshot!!
            check(saved.persisted && saved.speedLimit == speedLimit && saved.wheelX10 == wheelX10) { "Local settings were not saved" }
        }
    }
    private suspend fun receive(opcode: Int, payload: ByteArray): UartMotorSettings {
        val snapshot = UartMotorSettings.decode(operations.request(opcode, payload))
        currentCoroutineContext().ensureActive()
        check(snapshot.protocol == protocol) { "UART backend changed; reopen settings" }
        mutableState.value = mutableState.value.copy(snapshot = snapshot)
        return snapshot
    }
    private suspend fun awaitReady() {
        while (state.value.snapshot?.ready != true) {
            delay(250)
            receive(Opcode.MOTOR_READ, UartMotorSettings.read(protocol, false))
        }
    }
    private fun run(operation: suspend () -> Unit) {
        val token = ++generation
        mutableState.value = UartEditorState(busy = true)
        job = scope.launch {
            try { withTimeout(20_000) { operation() } }
            catch (error: TimeoutCancellationException) {
                if (token == generation) mutableState.value = UartEditorState(error = "UART settings timeout")
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (token == generation) mutableState.value = UartEditorState(error = error.message)
            } finally { if (token == generation) mutableState.value = mutableState.value.copy(busy = false) }
        }
    }
}
