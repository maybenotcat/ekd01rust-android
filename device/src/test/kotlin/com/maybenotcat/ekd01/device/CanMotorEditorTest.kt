package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.test.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CanMotorEditorTest {
    private fun block(target: CanSettingsTarget): ByteArray = ByteArray(74) { 1 }.also {
        it[0] = 1; it[1] = 0; it[2] = target.id.toByte(); it[3] = 2; it[8] = 1; it[9] = 5
    }
    private fun basic(state: Int, revision: Int, speed: Int): ByteArray = ByteBuffer.allocate(16)
        .order(ByteOrder.LITTLE_ENDIAN).put(1.toByte()).put(0.toByte()).put(0.toByte()).put(state.toByte())
        .putInt(revision).put(1.toByte()).put(5.toByte()).putShort(speed.toShort()).putShort(260.toShort()).putShort(2074.toShort()).array()
    @Test fun writeRemainsBusyUntilMatchingReadbackAndNeverRetriesTheMutation() = runTest {
        val replies = ArrayDeque(listOf(basic(1, 1, 2500), basic(2, 1, 2500)))
        val requests = mutableListOf<Int>()
        val editor = CanMotorEditor(MotorOperations { opcode, _ -> requests += opcode; replies.removeFirst() }, this)
        editor.read(); advanceUntilIdle()
        assertTrue(editor.state.value.snapshot!!.editable)
        replies.addAll(listOf(basic(3, 1, 2500), basic(4, 1, 2500), basic(5, 2, 3000)))
        editor.writeBasic(CanBasicSettings(3000, 260, 2074)); runCurrent()
        assertTrue(editor.state.value.busy)
        advanceTimeBy(250); runCurrent()
        assertTrue(editor.state.value.busy)
        advanceUntilIdle()
        assertFalse(editor.state.value.busy)
        assertNull(editor.state.value.error)
        assertEquals(1, requests.count { it == Opcode.MOTOR_WRITE })
        editor.invalidate()
        assertNull(editor.state.value.snapshot)
    }
    @Test fun mismatchedReadbackRemovesEditableState() = runTest {
        val replies = ArrayDeque(listOf(basic(1, 1, 2500), basic(2, 1, 2500)))
        val editor = CanMotorEditor(MotorOperations { _, _ -> replies.removeFirst() }, this)
        editor.read(); advanceUntilIdle()
        replies.addAll(listOf(basic(3, 1, 2500), basic(5, 2, 2800)))
        editor.writeBasic(CanBasicSettings(3000, 260, 2074)); advanceUntilIdle()
        assertNotNull(editor.state.value.error)
        assertNull(editor.state.value.snapshot)
    }

    @Test fun repeatedTabChangesKeepSnapshotAndTargetConsistentAndRejectDisposedTabWrites() = runTest {
        var writes = 0
        val editor = CanMotorEditor(MotorOperations { opcode, payload ->
            if (opcode == Opcode.MOTOR_WRITE) writes++
            val target = CanSettingsTarget.entries.single { it.id == payload[1].toInt() }
            if (target == CanSettingsTarget.BASIC) basic(2, 1, 2500) else block(target)
        }, this)
        repeat(12) {
            CanSettingsTarget.entries.forEach { target ->
                editor.read(target)
                assertNull(editor.state.value.snapshot)
                advanceUntilIdle()
                val state = editor.state.value
                assertEquals(target, state.target)
                assertEquals(target, state.snapshot!!.target)
                assertTrue(state.snapshot.editable)
                assertFalse(state.busy)
                assertNull(state.error)
                if (target != CanSettingsTarget.BASIC) {
                    // Simulate a delayed callback retained from the basic tab.
                    editor.writeBasic(CanBasicSettings(3000, 260, 2074))
                    val other = if (target == CanSettingsTarget.START_RESPONSE) CanSettingsTarget.ASSIST_LIMITS else CanSettingsTarget.START_RESPONSE
                    editor.writeParameter(other, 0, 1, 2)
                }
            }
        }
        assertEquals(0, writes)
    }
}
