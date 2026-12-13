package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class UartMotorSettingsTest {
    @Test fun tongshengStockBoundsRemainSeparateFromBafang() {
        val data = byteArrayOf(1, 1, 0, 11, 7, 0, 0, 0, 3, 5,
            0xac.toByte(), 0x26, 0x54, 1, 0, 0)
        val tong = UartMotorSettings.decode(data)
        assertEquals(99, tong.speedLimit)
        assertEquals(340, tong.wheelX10)
        assertArrayEquals(byteArrayOf(1, 0, 7, 0, 0, 0, 0xac.toByte(), 0x26, 0x54, 1), tong.write(99, 340))
        assertThrows(IllegalArgumentException::class.java) { tong.write(10, 260) }
        assertThrows(IllegalArgumentException::class.java) { tong.write(25, 50) }
        assertThrows(IllegalArgumentException::class.java) { tong.write(25, 350) }
        assertThrows(IllegalArgumentException::class.java) { tong.write(25, 265) }
        data[1] = 2
        assertEquals(99, UartMotorSettings.decode(data).speedLimit)
        data[10] = 0x70; data[11] = 0x17 // 6000, 60 km/h
        data[12] = 0x5e; data[13] = 1 // 350, 35 inches
        val bafang = UartMotorSettings.decode(data)
        assertEquals(OriginalUartProtocol.BAFANG, bafang.protocol)
        assertEquals(60, bafang.speedLimit)
        bafang.write(10, 50)
        bafang.write(60, 350)
        bafang.write(25, 265) // Preserve the existing Bafang payload acceptance.
        bafang.write(99, 340)
        assertThrows(IllegalArgumentException::class.java) { bafang.write(100, 340) }
    }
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
