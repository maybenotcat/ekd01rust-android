package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class CanMotorSettingsTest {
    @Test fun fiveLevelMappingUsesTheOriginalNativeTableSlots() {
        val bytes = ByteArray(74); bytes[0] = 1; bytes[2] = 1; bytes[3] = 2; bytes[4] = 7; bytes[8] = 1; bytes[9] = 5
        for (index in 0..63) bytes[10 + index] = index.toByte()
        val block = CanMotorSettings.decode(bytes)
        assertEquals(41, block.parameter(0, 1))
        assertEquals(48, block.parameter(0, 5))
        assertEquals(57, block.parameter(1, 5))
        assertArrayEquals(byteArrayOf(0, 1, 7, 0, 0, 0, 5, 1, 3, 70), block.writeParameter(1, 3, 70))
        bytes[3] = 3
        assertFalse(CanMotorSettings.decode(bytes).editable)
        assertThrows(IllegalArgumentException::class.java) { block.writeParameter(0, 1, 101) }
    }
}
