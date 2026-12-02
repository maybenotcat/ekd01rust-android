package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.Frame
import com.maybenotcat.ekd01.protocol.FrameKind
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DisplaySessionTest {
    private class Transport : DisplayTransport {
        val sent = mutableListOf<Frame>()
        var closed = false
        override suspend fun send(frame: Frame) { sent += frame }
        override fun close() { closed = true }
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun identicalRequestIdsCannotCrossDeviceProfiles() = runTest {
        val aWire = Transport()
        val bWire = Transport()
        val a = DisplaySession(ProfileId("a"), aWire, backgroundScope)
        val b = DisplaySession(ProfileId("b"), bWire, backgroundScope)
        val registry = SessionRegistry()
        registry.attach(a); registry.attach(b)
        val aReply = async { a.request(1, byteArrayOf(11)) }
        val bReply = async { b.request(1, byteArrayOf(22)) }
        runCurrent()
        registry.select(b.profile)
        assertEquals(1L, aWire.sent.single().requestId)
        assertEquals(1L, bWire.sent.single().requestId)
        b.receive(Frame(FrameKind.RESPONSE, 1, 1, byteArrayOf(2)))
        runCurrent()
        assertFalse(aReply.isCompleted)
        assertArrayEquals(byteArrayOf(2), bReply.await().payload)
        a.receive(Frame(FrameKind.RESPONSE, 1, 1, byteArrayOf(1)))
        assertArrayEquals(byteArrayOf(1), aReply.await().payload)
        a.disconnect(); b.disconnect()
    }
}
