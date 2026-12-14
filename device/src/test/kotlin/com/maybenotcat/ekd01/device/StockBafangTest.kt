package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StockBafangTest {
    @Test fun firmwareVersionUsesDeclaredLength() {
        for (size in listOf(0, 7, 19, 255)) {
            val packet = ByteArray(maxOf(35, 11 + size))
            frame(2, 1).copyInto(packet)
            packet[2] = 0x50
            packet[10] = size.toByte()
            packet.fill(88, 11, 11 + size)
            assertEquals(List(size) { 88 }, StockBafang.decode(StockGroup.ID, packet).values)
        }
    }

    private fun frame(status: Int, revision: Int, speed: Int = 25) = ByteArray(35).apply {
        this[0] = 1; this[1] = 2; this[2] = 0x53; this[3] = status.toByte()
        this[4] = revision.toByte(); this[9] = -1
        if (status == 2 || status == 5) { this[10] = 11; this[13] = speed.toByte() }
    }

    @Test fun onlyOneWriteAndReadbackRequired() = runTest {
        val replies = ArrayDeque(listOf(frame(3, 0), frame(2, 1), frame(3, 1), frame(3, 1), frame(5, 2, 255)))
        val writes = mutableListOf<ByteArray>()
        val reads = mutableListOf<Int>()
        val editor = BafangUartMotorEditor(MotorOperations { op, data ->
            if (op == Opcode.MOTOR_WRITE) writes += data
            val group = data[1].toInt() and 255
            if (op == Opcode.MOTOR_READ && data[2].toInt() == 1) reads += group
            if (group == StockGroup.GENERAL.id) {
                val start = data[2].toInt() == 1
                frame(if (start) 3 else 2, if (start) 0 else 1).apply {
                    this[2] = 0x51
                    this[8] = 25
                    if (!start) {
                        this[10] = 16
                        "SZBFSW06225021".encodeToByteArray().copyInto(this, 11)
                        this[25] = 1
                        this[26] = 25
                    }
                }
            } else replies.removeFirst()
        }, this)
        editor.read(StockGroup.PAS)
        advanceUntilIdle()
        val initial = editor.state.value.snapshot!!
        assertEquals(listOf(0x51, 0x53), reads)
        assertEquals(1, editor.state.value.voltageClass)
        assertTrue(runCatching { initial.write(2, 99) }.isFailure)
        editor.write(initial, 2, 255)
        advanceUntilIdle()
        assertEquals(255, editor.state.value.snapshot!!.values[2])
        editor.write(initial, 2, 40)
        advanceUntilIdle()
        assertArrayEquals(byteArrayOf(2, 0x53, 1, 0, 0, 0, 2, -1), writes.single())
    }

    @Test fun unexpectedReadbackInvalidatesEditor() = runTest {
        val replies = ArrayDeque(listOf(frame(3, 0), frame(2, 1), frame(3, 1), frame(5, 2, 39)))
        val editor = BafangUartMotorEditor(MotorOperations { _, data ->
            check(data[1].toInt() == 0x53) { "Unsupported identification group" }
            replies.removeFirst()
        }, this)
        editor.read(StockGroup.PAS)
        advanceUntilIdle()
        editor.write(editor.state.value.snapshot!!, 2, 40)
        advanceUntilIdle()
        assertTrue(editor.state.value.failed)
        assertNull(editor.state.value.snapshot)
    }

    @Test fun timeoutStopsPolling() = runTest {
        val editor = BafangUartMotorEditor(MotorOperations { _, _ -> frame(3, 0) }, this)
        editor.read(StockGroup.PAS)
        advanceUntilIdle()
        assertTrue(editor.state.value.failed)
        assertFalse(editor.state.value.busy)
    }

    @Test fun signedCalibrationAndBackendIsolation() {
        val packet = frame(2, 7).apply { this[2] = -2; this[10] = 2; this[12] = -32 }
        val calibration = StockBafang.decode(StockGroup.CALIBRATION, packet)
        assertEquals(-32, calibration.values[1])
        assertTrue(runCatching { calibration.calibrate(StockCalibration.DECREASE) }.isFailure)
        assertArrayEquals(byteArrayOf(2, -2, 7, 0, 0, 0, 4), calibration.calibrate(StockCalibration.SAVE))
        packet[1] = 3
        assertTrue(runCatching { StockBafang.decode(StockGroup.CALIBRATION, packet) }.isFailure)
    }
}
