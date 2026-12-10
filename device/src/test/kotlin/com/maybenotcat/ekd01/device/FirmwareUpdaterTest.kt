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
    private fun candidate(noisy: Boolean = false): FirmwarePackage {
        val image = ByteArray(8192) { 0x55 }
        if (noisy) {
            var seed = 123
            image.indices.forEach { index -> seed = seed * 1664525 + 1013904223; image[index] = (seed ushr 24).toByte() }
        }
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
        byteArrayOf(1, 1, 2, 0).copyInto(image, 0x564)
        "newbuild".toByteArray().copyInto(image, 0x568)
        val header = ByteArray(64)
        "EKOT".toByteArray().copyInto(header)
        byteArrayOf(1, 0, 1, 2).copyInto(header, 4)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(8, image.size)
        "newbuild".toByteArray().copyInto(header, 12)
        MessageDigest.getInstance("SHA-256").digest(image).copyInto(header, 20)
        return FirmwarePackage.parse(header + image, FirmwarePackage.Hardware.UART)
    }

    @Test fun gzipStreamUsesBoundedWindowsRetriesLostTailAndRestoresConnectionPriority() = runTest {
        val raw = candidate(true)
        val compressed = raw.gzip()
        var phase = UpdatePhase.IDLE
        var offset = 0
        var windows = 0
        val modes = mutableListOf<Boolean>()
        val bytes = ByteArray(compressed.size)
        val link = object : UpdateConnection {
            override fun ready() = true
            override fun sessionGeneration() = 1L
            override fun buildId() = "old"
            override fun bulk(active: Boolean) { modes += active }
            fun status(): ByteArray {
                val value = ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN)
                value.put(2).put(phase.ordinal.toByte()).putShort(0)
                    .putInt(offset).putInt(0).putInt(if (phase == UpdatePhase.READY) raw.size else 0)
                    .putInt(compressed.size).put(raw.imageHash()).put(raw.manifest().copyOfRange(12, 20))
                    .putInt(raw.size).putInt(7).put(8).put(1).put(if (phase == UpdatePhase.VERIFYING) 1 else 0).put(0)
                return value.array()
            }
            override suspend fun request(opcode: Int, payload: ByteArray): ByteArray = when (opcode) {
                Opcode.UPDATE_CAPABILITIES -> ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                    .put(2).put(0).put(1).put(1).putInt(FirmwarePackage.SLOT_BYTES)
                    .putShort(1024).putShort(4).putInt(65536).putInt(FirmwarePackage.MAX_COMPRESSED_BYTES)
                    .putShort(8).put(1).put(1).array()
                Opcode.UPDATE_BEGIN -> { assertArrayEquals(compressed.manifest(), payload); phase = UpdatePhase.RECEIVING; status() }
                Opcode.UPDATE_STATUS -> {
                    if (phase == UpdatePhase.IDLE) ByteArray(64).also { it[0] = 1 }
                    else { if (phase == UpdatePhase.VERIFYING) phase = UpdatePhase.READY; status() }
                }
                Opcode.UPDATE_FINISH -> { assertEquals(compressed.size, offset); phase = UpdatePhase.VERIFYING; status() }
                else -> error("Unexpected operation $opcode")
            }
            override suspend fun stream(token: Long, at: Int, data: ByteArray, packets: Int): Int {
                assertEquals(7, token.toInt()); assertEquals(offset, at); assertEquals(8, packets)
                assertTrue(data.size <= 8 * 236)
                assertArrayEquals(compressed.streamChunk(at, data.size), data)
                windows++
                val accepted = if (windows == 1) data.size / 2 else data.size
                data.copyInto(bytes, offset, 0, accepted)
                offset += accepted
                return data.size
            }
        }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler))
        updater.select(compressed); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertFalse(updater.state.value.busy)
        assertTrue(windows >= 5)
        assertTrue(modes.first()); assertFalse(modes.last())
        var expected = byteArrayOf()
        while (expected.size < compressed.size) expected += compressed.streamChunk(expected.size, 1888)
        assertArrayEquals(expected, bytes)
    }

    private class Link(val file: FirmwarePackage, val scope: CoroutineScope) : UpdateConnection {
        var online = true
        var session = 1L
        var confirmed = true
        var reconnectImmediately = false
        var supportsReceipt = true
        var dropBeforeBegin = false
        override fun sessionGeneration() = session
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
        var cancelledGattWait = false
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
            Opcode.UPDATE_CAPABILITIES -> if (payload.size == 2) throw RemoteOperationException(ResponseStatus.UNSUPPORTED)
                else ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .put(1).put(0).put(if (session == 1L || confirmed) 1 else 0).put(1).putInt(FirmwarePackage.SLOT_BYTES)
                .putShort(1024).putShort(4).putInt(65536).array()
            Opcode.UPDATE_STATUS -> {
                if (payload.size == 33) {
                    if (!supportsReceipt) throw RemoteOperationException(ResponseStatus.INVALID)
                    assertArrayEquals(UpdateProgress.identify(file), payload)
                    byteArrayOf(if (confirmed) 1 else 0)
                } else {
                    if (phase == UpdatePhase.VERIFYING) phase = UpdatePhase.READY
                    progress()
                }
            }
            Opcode.UPDATE_BEGIN -> {
                if (dropBeforeBegin) {
                    dropBeforeBegin = false
                    online = false
                    scope.launch { delay(1000); online = true; session++ }
                    error("Lost before begin")
                }
                begins++; phase = UpdatePhase.RECEIVING; progress()
            }
            Opcode.UPDATE_CHUNK -> {
                val at = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getInt(33)
                check(at == offset)
                chunks++
                if (interrupted && chunks == 2) {
                    online = false; offset = 0 // Simulate device power loss before its first checkpoint.
                    if (cancelledWhileOffline) phase = UpdatePhase.IDLE
                    scope.launch { delay(1000); online = true }
                    if (cancelledGattWait) throw CancellationException("GATT wait closed")
                    error("GATT disconnected")
                }
                offset += payload.size - 37
                progress()
            }
            Opcode.UPDATE_FINISH -> { check(offset == file.size); phase = UpdatePhase.VERIFYING; progress() }
            Opcode.UPDATE_CANCEL -> { phase = UpdatePhase.IDLE; offset = 0; progress() }
            Opcode.UPDATE_ACTIVATE -> {
                activations++; phase = UpdatePhase.ACTIVATED
                val reply = progress()
                fun reboot() {
                    build = if (reportDifferentBuild) "old" else file.buildId
                    phase = UpdatePhase.IDLE; offset = 0; session++; online = true
                }
                if (reconnectImmediately) reboot() else scope.launch {
                    delay(500); online = false
                    delay(1500); reboot()
                }
                reply
            }
            else -> error("Unexpected operation")
        }
    }

    @Test fun resumesAfterPowerLossAndRequiresExplicitActivationAndObservedBuild() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.interrupted = true }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler)); updater.select(file); updater.upload()
        advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertEquals(0, link.activations)
        assertEquals(10, link.chunks) // First chunk + lost second request, then the whole image.
        updater.activate(); advanceUntilIdle()
        assertEquals(FirmwareStage.COMPLETE, updater.state.value.stage)
        assertEquals(1, link.activations)
        assertFalse(updater.state.value.busy)
    }
    @Test fun aCancelledGattWaitIsNotAUserCancellation() = runTest {
        val file = candidate()
        val link = Link(file, this).also { it.interrupted = true; it.cancelledGattWait = true }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler))
        updater.select(file); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertFalse(updater.state.value.busy)
    }

    @Test fun alreadyReconnectedDisplayCanConfirmWithEitherProtocol() = runTest {
        for (receipt in listOf(true, false)) {
            val file = candidate()
            val link = Link(file, this).also { it.reconnectImmediately = true; it.supportsReceipt = receipt }
            val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler))
            updater.select(file); updater.upload(); advanceUntilIdle()
            updater.activate(); advanceUntilIdle()
            assertEquals(FirmwareStage.COMPLETE, updater.state.value.stage)
            assertEquals(1, link.activations)
        }
    }

    @Test fun disconnectBeforeBeginCanRestartAndAnUnconfirmedBuildCannotComplete() = runTest {
        val file = candidate()
        val link = Link(file, this).also { it.dropBeforeBegin = true }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler))
        updater.select(file); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        link.confirmed = false
        updater.activate(); advanceUntilIdle()
        assertEquals(FirmwareStage.FAILED, updater.state.value.stage)
        assertFalse(updater.state.value.busy)
        assertEquals(1, link.activations)
    }

    @Test fun malformedIdentityAndRollbackNeverBecomeSuccessfulUpdates() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.corruptReply = true }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler)); updater.select(file); updater.upload(); advanceUntilIdle()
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
        val first = FirmwareUpdater(a, this, StandardTestDispatcher(testScheduler)); val second = FirmwareUpdater(b, this, StandardTestDispatcher(testScheduler))
        first.select(file); second.select(file); first.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.READY, first.state.value.stage)
        assertEquals(FirmwareStage.SELECTED, second.state.value.stage)
        first.cancel(); advanceUntilIdle()
        assertEquals(FirmwareStage.SELECTED, first.state.value.stage)
        assertEquals(0, b.chunks); assertEquals(0, b.activations)
    }

    @Test fun aPhysicalCancellationIsNotAutomaticallyRestartedAfterReconnect() = runTest {
        val file = candidate(); val link = Link(file, this).also { it.interrupted = true; it.cancelledWhileOffline = true }
        val updater = FirmwareUpdater(link, this, StandardTestDispatcher(testScheduler)); updater.select(file); updater.upload(); advanceUntilIdle()
        assertEquals(FirmwareStage.FAILED, updater.state.value.stage)
        assertEquals(1, link.begins)
        assertEquals(2, link.chunks)
        updater.upload(); advanceUntilIdle() // A new explicit action may start again.
        assertEquals(FirmwareStage.READY, updater.state.value.stage)
        assertEquals(2, link.begins)
    }
}
