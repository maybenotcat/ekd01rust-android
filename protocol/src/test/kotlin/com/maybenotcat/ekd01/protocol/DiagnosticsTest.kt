package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test fun missingAdcAndClockRemainUnavailableAndCountersAreUnsigned() {
        val bytes = ByteArray(96)
        bytes[0] = 1
        for (index in 12..15) bytes[index] = 255.toByte()
        val decoded = Diagnostics.decode(bytes)
        assertNull(decoded.adcMillivolts)
        assertNull(decoded.clockHour)
        assertEquals(0xffff_ffffL, decoded.motorRx)
        assertTrue(decoded.errors.isEmpty())
        bytes[3] = 6
        bytes[1] = 24
        assertThrows(IllegalArgumentException::class.java) { Diagnostics.decode(bytes) }
    }
}
