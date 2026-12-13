package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StockEditorState(
    val group: StockGroup = StockGroup.BASIC,
    val snapshot: StockBafang? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val identity: String? = null,
)

/** One instance per connected profile and navigation session. Only polls may repeat. */
class BafangUartMotorEditor(private val operations: MotorOperations, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(StockEditorState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    fun invalidate() {
        job?.cancel()
        mutable.value = StockEditorState()
    }

    fun read(group: StockGroup) = submit(group) {
        if (group == StockGroup.BASIC && state.value.identity == null) {
            val identity = transfer(StockGroup.ID)
            mutable.value = mutable.value.copy(identity = identity.values.map { it.toChar() }.joinToString(""))
        }
        transfer(group)
    }

    fun write(before: StockBafang, field: Int, value: Int) {
        if (before !== state.value.snapshot || before.values[field] == value) return
        val packet = before.write(field, value)
        submit(before.group) {
            val after = transfer(before.group, packet)
            check(after.status == StockStatus.VERIFIED && after.revision != before.revision)
            check(after.values == before.values.toMutableList().apply { set(field, value) })
            after
        }
    }

    fun calibrate(before: StockBafang, action: StockCalibration) {
        if (before !== state.value.snapshot) return
        val packet = before.calibrate(action)
        submit(before.group) {
            val after = transfer(before.group, packet)
            check(after.revision != before.revision)
            val current = before.values[1]
            when (action) {
                StockCalibration.SAVE -> check(after.status == StockStatus.VERIFIED && after.values == listOf(current, current))
                StockCalibration.INCREASE -> check(after.values[1] == current + 1)
                StockCalibration.DECREASE -> check(after.values[1] == current - 1)
            }
            after
        }
    }

    private suspend fun transfer(group: StockGroup, write: ByteArray? = null): StockBafang {
        val op = if (write == null) Opcode.MOTOR_READ else Opcode.MOTOR_WRITE
        val pending = StockBafang.decode(group, operations.request(op, write ?: group.read(true)))
        check(pending.status == StockStatus.PENDING)
        while (true) {
            delay(200)
            val result = StockBafang.decode(group, operations.request(Opcode.MOTOR_READ, group.read(false)))
            currentCoroutineContext().ensureActive()
            if (result.status == StockStatus.PENDING) continue
            check(result.ready && result.revision != pending.revision)
            return result
        }
    }

    private fun submit(group: StockGroup, operation: suspend () -> StockBafang) {
        if (state.value.busy) return
        mutable.value = StockEditorState(group, busy = true, identity = state.value.identity)
        job = scope.launch {
            val result = try {
                withTimeoutOrNull(20_000) { operation() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            ensureActive()
            mutable.value = state.value.copy(snapshot = result, busy = false, failed = result == null)
        }
    }
}
