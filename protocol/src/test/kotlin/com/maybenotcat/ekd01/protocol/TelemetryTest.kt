package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class TelemetryTest {
    @Test fun missingIsNotMeasuredZero() {
        val bytes = ByteArray(56).also { it[0] = 1 }
        val absent = Telemetry.decode(bytes)
        assertNull(absent.powerWatts)
        assertNull(absent.motorCelsius)
        assertNull(absent.cadenceRpm)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 0x1ff)
        val zero = Telemetry.decode(bytes)
        assertEquals(0, zero.powerWatts)
        assertEquals(0, zero.motorCelsius)
        assertEquals(0, zero.cadenceRpm)
        assertEquals(0.0, zero.voltageVolts!!, 0.0001)
    }

    @Test fun preserveSignedValuesAndUnsignedCounters() {
        val bytes = ByteArray(56).also { it[0] = 1 }
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(4, 0x1ff); putShort(12, 2534); putShort(18, -125)
            putInt(20, -65); putInt(24, 52_500); putInt(32, -1)
            putShort(40, -5); putShort(42, 0)
        }
        val t = Telemetry.decode(bytes)
        assertEquals(25.34, t.speedKmh!!, 0.0001)
        assertEquals(-1.25, t.currentAmps!!, 0.0001)
        assertEquals(-65, t.powerWatts)
        assertEquals(52.5, t.voltageVolts!!, 0.0001)
        assertEquals(0xffff_ffffL, t.odometerMetres)
        assertEquals(-5, t.motorCelsius)
        assertEquals(0, t.controllerCelsius)
    }
}
