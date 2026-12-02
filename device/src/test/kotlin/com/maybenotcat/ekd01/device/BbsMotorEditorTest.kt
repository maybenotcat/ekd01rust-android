package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.test.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BbsMotorEditorTest {
    private fun config(state: Int, revision: Int, native: Int, verified: Int, current: Int): ByteArray {
        val bytes = ByteArray(34)
        bytes[0] = 1; bytes[1] = 3; bytes[2] = 3; bytes[3] = state.toByte(); bytes[8] = 17
        bytes[11] = 5; bytes[12] = 1; bytes[13] = 1; bytes[14] = 5; bytes[16] = 1; bytes[26] = 1
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, revision).putInt(18, native).putInt(22, verified)
            .putShort(28, current.toShort()).putShort(30, 5.toShort()).putShort(32, 38.toShort())
        return bytes
    }
    @Test fun matchingReadbackRequiresTheActualSaveAcknowledgementRevision() = runTest {
        val queue = ArrayDeque(listOf(config(1, 7, 2, 2, 30), config(2, 7, 2, 2, 30)))
        val calls = mutableListOf<Int>()
        val editor = BbsMotorEditor(MotorOperations { opcode, _ -> calls += opcode; queue.removeFirst() }, this)
        editor.read(); advanceUntilIdle()
        queue.addAll(listOf(config(3, 8, 3, 2, 30), config(4, 8, 3, 2, 31), config(5, 9, 3, 3, 31)))
        editor.write(mapOf(BbsField.MAX_CURRENT to 31)); runCurrent()
        assertTrue(editor.state.value.busy)
        advanceTimeBy(250); runCurrent()
        assertTrue(editor.state.value.busy)
        advanceUntilIdle()
        assertNull(editor.state.value.error)
        assertEquals(3L, editor.state.value.configuration!!.verifiedRevision)
        assertEquals(1, calls.count { it == Opcode.MOTOR_WRITE })
    }
    @Test fun unconfirmedMatchingValuesNeverBecomeASuccessfulWrite() = runTest {
        val queue = ArrayDeque(listOf(config(1, 7, 2, 2, 30), config(2, 7, 2, 2, 30)))
        val editor = BbsMotorEditor(MotorOperations { _, _ -> queue.removeFirst() }, this)
        editor.read(); advanceUntilIdle()
        queue.addAll(listOf(config(3, 8, 3, 2, 30), config(11, 9, 3, 2, 31)))
        editor.write(mapOf(BbsField.MAX_CURRENT to 31)); advanceUntilIdle()
        assertNotNull(editor.state.value.error)
        assertNull(editor.state.value.configuration)
    }
}
