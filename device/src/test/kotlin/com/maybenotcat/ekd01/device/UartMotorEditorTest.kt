package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UartMotorEditorTest {
    private fun local(state: Int, persisted: Boolean, limit: Int) = byteArrayOf(
        1, 1, 0, state.toByte(), 7, 0, 0, 0, if (persisted) 3 else 1, 5,
        (limit * 100).toByte(), ((limit * 100) shr 8).toByte(), 4, 1, 0x1a, 8)
    @Test fun locallySavedUartConfigurationDoesNotRequireOrInventControllerVerification() = runTest {
        val queue = ArrayDeque(listOf(local(11, false, 25), local(3, true, 30), local(11, true, 30)))
        val requests = mutableListOf<Int>()
        val editor = UartMotorEditor(OriginalUartProtocol.TONGSHENG, MotorOperations { opcode, _ -> requests += opcode; queue.removeFirst() }, this)
        editor.read(); advanceUntilIdle()
        assertFalse(editor.state.value.snapshot!!.persisted)
        editor.write(30, 260); runCurrent()
        assertTrue(editor.state.value.busy)
        advanceUntilIdle()
        assertNull(editor.state.value.error)
        assertTrue(editor.state.value.snapshot!!.persisted)
        assertEquals(1, requests.count { it == Opcode.MOTOR_WRITE })
    }
}
