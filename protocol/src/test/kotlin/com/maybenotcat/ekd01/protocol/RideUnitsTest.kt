package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RideUnitsTest {
    @Test fun followsDisplayTruncationInBothUnitSystems() {
        val metric = RideUnits(false); val imperial = RideUnits(true)
        assertEquals(25.3, metric.speed(25.39)!!, 0.00001)
        assertEquals(15.7, imperial.speed(25.39)!!, 0.00001)
        assertEquals(12.34, metric.trip(12349), 0.00001)
        assertEquals(7.67, imperial.trip(12349), 0.00001)
        assertEquals(26.6, metric.range(2669)!!, 0.00001)
        assertEquals(16.5, imperial.range(2669)!!, 0.00001)
        assertEquals(2668768.1, imperial.odometer(0xffff_ffffL), 0.00001)
        assertNull(imperial.range(null)); assertNull(metric.speed(null))
    }
    @Test fun unitsComeFromLiveTelemetryAndServiceCounterUsesTheStoredMetricThreshold() {
        val bytes = ByteArray(56).also { it[0] = 1; it[3] = 1 }
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(48, 499_999).putInt(52, 500)
        val before = Telemetry.decode(bytes)
        assertTrue(before.imperial); assertFalse(RideUnits.serviceDue(before))
        assertTrue(RideUnits.serviceDue(before.copy(sinceServiceMetres = 500_000)))
        assertFalse(RideUnits.serviceDue(before.copy(serviceIntervalKm = 0)))
    }
}
