package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class BatterySnapshotTest {
    @Test fun missingSupportedValuesDifferFromUnsupportedAndRealZero() {
        val bytes = ByteArray(120)
        bytes[0] = 1; bytes[1] = 3; bytes[2] = 13; bytes[3] = 8; bytes[5] = 2
        val sample = BatterySnapshot.decode(bytes)
        assertTrue(sample.fields.containsKey(BatteryField.VOLTAGE_UV))
        assertNull(sample.fields[BatteryField.VOLTAGE_UV])
        assertFalse(sample.fields.containsKey(BatteryField.CYCLES))
        assertEquals(0L, sample.fields[BatteryField.TEMPERATURE_TENTHS_C])
        assertEquals(listOf(null, null), sample.cellsMillivolts)
        bytes[3] = 12
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16, -1500)
        assertEquals(-1500L, BatterySnapshot.decode(bytes).fields[BatteryField.CURRENT_MA])
    }
    @Test fun oversizedCellsAndMalformedVersionAreRejected() {
        val bytes = ByteArray(120); bytes[0] = 1; bytes[1] = 6; bytes[5] = 21
        assertThrows(IllegalArgumentException::class.java) { BatterySnapshot.decode(bytes) }
        bytes[5] = 0; bytes[6] = 1; bytes[80] = 10
        assertThrows(IllegalArgumentException::class.java) { BatterySnapshot.decode(bytes) }
    }
}
