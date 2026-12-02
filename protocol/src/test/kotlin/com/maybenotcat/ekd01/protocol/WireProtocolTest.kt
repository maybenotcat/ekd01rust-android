package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class WireProtocolTest {
    @Test fun fullFramesReassembleWithBothMandatoryAndNegotiatedMtu() {
        val frame = WireProtocol.encode(Frame(FrameKind.REQUEST, 1, Opcode.UPDATE_CHUNK,
            ByteArray(WireProtocol.MAX_PAYLOAD) { it.toByte() }))
        for (size in listOf(20, 244)) {
            val receiver = Reassembler()
            var complete: ByteArray? = null
            for (fragment in WireProtocol.fragment(frame, 65535, size)) {
                assertTrue(fragment.size <= size)
                complete = receiver.push(fragment)
            }
            assertArrayEquals(frame, complete)
        }
    }
    // Same exact fixture as ekd01rust/app-protocol/src/lib.rs.
    private val golden = byteArrayOf(0x45, 0x4b, 2, 0, 0x78, 0x56, 0x34, 0x12, 4, 0, 3, 0, 1, 2, 3)

    @Test fun crossLanguageGoldenEnvelope() {
        val frame = Frame(FrameKind.REQUEST, 0x12345678, Opcode.SETTINGS_WRITE, byteArrayOf(1, 2, 3))
        assertArrayEquals(golden, WireProtocol.encode(frame))
        val decoded = WireProtocol.decode(golden)
        assertEquals(frame.requestId, decoded.requestId)
        assertEquals(frame.opcode, decoded.opcode)
        assertArrayEquals(frame.payload, decoded.payload)
        for (size in golden.indices) rejects { WireProtocol.decode(golden.copyOf(size)) }
        for ((index, value) in listOf(0 to 0, 2 to 1, 3 to 3, 10 to 4)) {
            rejects { WireProtocol.decode(golden.copyOf().also { it[index] = value.toByte() }) }
        }
    }

    @Test fun smallMtuDuplicatesAndConnectionIsolation() {
        val fragments = WireProtocol.fragment(golden, 1, 20)
        val a = Reassembler()
        val b = Reassembler()
        assertNull(a.push(fragments.first()))
        assertNull(a.push(fragments.first()))
        rejects { b.push(fragments.last()) }
        assertArrayEquals(golden, a.push(fragments.last()))
        assertArrayEquals(golden, a.push(fragments.last()))
        a.reset()
        rejects { a.push(fragments.last()) }
    }

    @Test fun gapsCrossStreamAndConflictsAreRejected() {
        val r = Reassembler()
        val fragments = WireProtocol.fragment(golden, 1, 13)
        r.push(fragments[0])
        rejects { r.push(WireProtocol.fragment(golden, 2, 13)[1]) }
        rejects { r.push(fragments[2]) }
        rejects { r.push(fragments[0].copyOf().also { it[6] = 0 }) }
    }

    private fun rejects(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
    }
}
