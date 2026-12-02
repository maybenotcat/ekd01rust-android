package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class UartMotorSettingsTest {
    @Test fun localSettingsDoNotDecodeCanVerifiedOrBbsStatesAsUartSuccess() {
        val data = byteArrayOf(1, 1, 0, 11, 7, 0, 0, 0, 3, 5, 0xc4.toByte(), 9, 4, 1, 0x1a, 8)
        val local = UartMotorSettings.decode(data)
        assertTrue(local.ready); assertTrue(local.persisted); assertEquals(25, local.speedLimit)
        assertArrayEquals(byteArrayOf(1, 0, 7, 0, 0, 0, 0xb8.toByte(), 11, 4, 1), local.write(30, 260))
        data[3] = 5
        assertThrows(IllegalArgumentException::class.java) { UartMotorSettings.decode(data) }
        data[3] = 11; data[1] = 3
        assertThrows(IllegalArgumentException::class.java) { UartMotorSettings.decode(data) }
    }
}
