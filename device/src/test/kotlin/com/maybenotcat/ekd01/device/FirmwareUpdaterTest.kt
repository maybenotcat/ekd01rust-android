package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FirmwareUpdaterTest {
    private fun candidate(): FirmwarePackage {
        val image = ByteArray(8192) { 0x55 }
        val words = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        byteArrayOf(0x4d, 0x4d, 0x4d, 1).copyInto(image)
        "FILE_INFO".toByteArray().copyInto(image, 8)
        byteArrayOf(0, 1, 7, 0).copyInto(image, 24)
        listOf(28 to 0x10050000, 32 to image.size, 40 to 0x520, 44 to 0, 48 to 0x520)
            .forEach { (at, value) -> words.putInt(at, value) }
        repeat(8) { vector ->
            words.putInt(0x520 + vector * 4, 0xe59ff018.toInt())
            words.putInt(0x540 + vector * 4, 0x10050570)
        }
        "EKAP".toByteArray().copyInto(image, 0x560)
        byteArrayOf(1, 1, 1, 0).copyInto(image, 0x564)
        "newbuild".toByteArray().copyInto(image, 0x568)
        val header = ByteArray(64)
        "EKOT".toByteArray().copyInto(header)
        byteArrayOf(1, 0, 1, 1).copyInto(header, 4)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(8, image.size)
        "newbuild".toByteArray().copyInto(header, 12)
        MessageDigest.getInstance("SHA-256").digest(image).copyInto(header, 20)
        return FirmwarePackage.parse(header + image, FirmwarePackage.Hardware.UART)
    }

    private class Link(val file: FirmwarePackage, val scope: CoroutineScope) : UpdateConnection {
        var online = true
        var build = "old"
        var phase = UpdatePhase.IDLE
        var offset = 0
        var chunks = 0
        var activations = 0
        var interrupted = false
        var cancelledWhileOffline = false
        var begins = 0
        var corruptReply = false
        var reportDifferentBuild = false
        override fun ready() = online
        override fun buildId() = build
        private fun progress(): ByteArray {
            val result = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
                .put(1).put(phase.ordinal.toByte()).putShort(0)
                .putInt(offset).putInt(if (phase >= UpdatePhase.VERIFYING) offset else 0)
                .putInt(if (phase == UpdatePhase.READY || phase == UpdatePhase.ACTIVATED) offset else 0)
                .putInt(if (phase == UpdatePhase.IDLE) 0 else file.size)
                .put(if (phase == UpdatePhase.IDLE) ByteArray(32) else file.imageHash())
                .put(if (phase == UpdatePhase.IDLE) ByteArray(8) else file.manifest().copyOfRange(12, 20))
                .putInt(0).array()
            if (corruptReply && phase != UpdatePhase.IDLE) result[20] = (result[20].toInt() xor 1).toByte()
            return result
        }
        override suspend fun request(opcode: Int, payload: ByteArray): ByteArray = when (opcode) {
            Opcode.UPDATE_CAPABILITIES -> ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .put(1).put(0).put(1).put(1).putInt(FirmwarePackage.SLOT_BYTES)
                .putShort(1024).putShort(4).putInt(65536).array()
            Opcode.UPDATE_STATUS -> {
                if (phase == UpdatePhase.VERIFYING) phase = UpdatePhase.READY
                progress()
            }
            Opcode.UPDATE_BEGIN -> { begins++; phase = UpdatePhase.RECEIVING; progress() }
            Opcode.UPDATE_CHUNK -> {
                val at = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getInt(33)
                check(at == offset)
                chunks++
                if (interrupted && chunks == 2) {
                    online = false; offset = 0 // Simulate device power loss before its first checkpoint.
                    if (cancelledWhileOffline) phase = UpdatePhase.IDLE
                    scope.launch { delay(1000); online = true }
                    error("GATT disconnected")
                }
                offset += payload.size - 37
                progress()
            }
            Opcode.UPDATE_FINISH -> { check(offset == file.size); phase = UpdatePhase.VERIFYING; progress() }
            Opcode.UPDATE_CANCEL -> { phase = UpdatePhase.IDLE; offset = 0; progress() }
            Opcode.UPDATE_ACTIVATE -> {
                activations++; phase = UpdatePhase.ACTIVATED
                scope.launch {
                    delay(500); online = false
                    delay(1500); build = if (reportDifferentBuild) "old" else file.buildId; online = true
                }
                progress()
            }
            else -> error("Unexpected operation")
        }
    }

    @Test fun resumesAfterPowerLossAndRequiresExplicitActivationAndObservedBuild() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.interrupted = true }
        val updater = FirmwareUpdater(link, this); updater.select(file); updater.upload()
        advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertEquals(0, link.activations)
        assertEquals(10, link.chunks) // First chunk + lost second request, then the whole image.
        updater.activate(); advanceUntilIdle()
        assertEquals(FirmwareStage.COMPLETE, updater.state.value.stage)
        assertEquals(1, link.activations)
        assertFalse(updater.state.value.busy)
    }

    @Test fun malformedIdentityAndRollbackNeverBecomeSuccessfulUpdates() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.corruptReply = true }
        val updater = FirmwareUpdater(link, this); updater.select(file); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.FAILED, updater.state.value.stage)
        assertEquals(0, link.activations)
        link.corruptReply = false; link.phase = UpdatePhase.IDLE
        updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        link.reportDifferentBuild = true
        updater.activate(); advanceUntilIdle()
        assertEquals(FirmwareStage.FAILED, updater.state.value.stage)
        assertEquals(1, link.activations)
    }

    @Test fun profileInstancesCannotShareTransferStateOrActivation() = runTest {
        val file = candidate(); val a = Link(file, this); val b = Link(file, this)
        val first = FirmwareUpdater(a, this); val second = FirmwareUpdater(b, this)
        first.select(file); second.select(file); first.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, first.state.value.stage)
        assertEquals(FirmwareStage.SELECTED, second.state.value.stage)
        first.cancel(); advanceUntilIdle()
        assertEquals(FirmwareStage.SELECTED, first.state.value.stage)
        assertEquals(0, b.chunks); assertEquals(0, b.activations)
    }

    @Test fun aPhysicalCancellationIsNotAutomaticallyRestartedAfterReconnect() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.interrupted = true; it.cancelledWhileOffline = true }
        val updater = FirmwareUpdater(link, this); updater.select(file); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.FAILED, updater.state.value.stage)
        assertEquals(1, link.begins)
        assertEquals(2, link.chunks)
        updater.upload(); advanceUntilIdle() // A new explicit action may start again.
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertEquals(2, link.begins)
    }
}
