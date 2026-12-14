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
    val voltageClass: Int? = null,
    val identificationAttempted: Boolean = false,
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
        if (group != StockGroup.CALIBRATION && !state.value.identificationAttempted) {
            val general = optionalIdentity(StockGroup.GENERAL)
            if (general != null) {
                val model = general.values.subList(4, 8).map(Int::toChar).joinToString("")
                val version = general.values.subList(10, 14).joinToString(".") {
                    if (it in 48..57) it.toChar().toString() else it.toString()
                }
                mutable.value = mutable.value.copy(
                    identity = "$model $version",
                    voltageClass = general.values[14],
                    identificationAttempted = true,
                )
            } else {
                val version = optionalIdentity(StockGroup.ID)?.values?.map(Int::toChar)?.joinToString("")
                mutable.value = mutable.value.copy(identity = version, identificationAttempted = true)
            }
        }
        transfer(group)
    }

    fun write(before: StockBafang, field: Int, value: Int) {
        if (before !== state.value.snapshot || before.fieldValue(field) == value) return
        val packet = before.write(field, value, state.value.voltageClass)
        submit(before.group) {
            val after = transfer(before.group, packet)
            check(after.status == StockStatus.VERIFIED && after.revision != before.revision)
            val stored = if (before.group == StockGroup.BASIC && field == 23) {
                (before.values[field] and 0xc0) or value
            } else value
            check(after.values == before.values.toMutableList().apply { set(field, stored) })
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

    private suspend fun optionalIdentity(group: StockGroup): StockBafang? = try {
        withTimeoutOrNull(5_000) { transfer(group) }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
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
        mutable.value = state.value.copy(group = group, snapshot = null, busy = true, failed = false)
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
