package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class BbsMotorSettingsTest {
    private fun config(): ByteArray {
        val bytes = ByteArray(34)
        bytes[0] = 1; bytes[1] = 3; bytes[2] = 3; bytes[3] = 2; bytes[4] = 7
        bytes[8] = 17; bytes[9] = 1; bytes[10] = 9; bytes[11] = 5; bytes[12] = 1; bytes[13] = 1; bytes[14] = 5
        bytes[16] = 1; bytes[18] = 4; bytes[22] = 4
        bytes[26] = 1; bytes[28] = 30; bytes[30] = 5; bytes[32] = 38
        return bytes
    }
    @Test fun controllerBoundsAndNativeVerificationRevisionArePreserved() {
        val snapshot = BbsMotorSettings.decode(config())
        assertTrue(snapshot.editable)
        assertEquals(38, snapshot.parameters.single().maximum)
        assertEquals(4L, snapshot.verifiedRevision)
        assertArrayEquals(byteArrayOf(3, 3, 7, 0, 0, 0, 1, 9, 1, 1, 38, 0), snapshot.write(mapOf(BbsField.MAX_CURRENT to 38)))
        assertThrows(IllegalArgumentException::class.java) { snapshot.write(mapOf(BbsField.MAX_CURRENT to 39)) }
        val unconfirmed = config().also { it[3] = 11 }
        assertFalse(BbsMotorSettings.decode(unconfirmed).editable)
        val wrongScope = config().also { it[27] = 1 }
        assertThrows(IllegalArgumentException::class.java) { BbsMotorSettings.decode(wrongScope) }
    }
    @Test fun toolsKeepSignedEventDataAndValidZeroRangeSeparateFromMissing() {
        val bytes = ByteArray(44)
        bytes[0] = 1; bytes[1] = 3; bytes[2] = 4; bytes[3] = 2; bytes[4] = 7
        bytes[8] = 255.toByte(); bytes[9] = 1; bytes[10] = 5; bytes[12] = 5; bytes[13] = 1
        bytes[14] = 4; bytes[15] = 1; bytes[42] = 1; bytes[43] = 1
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putShort(16, (-1234).toShort()).putShort(18, 5200.toShort()).putInt(20, 10)
        val tools = BbsTools.decode(bytes)
        assertEquals(-1234, tools.event!!.value)
        assertEquals(0, tools.rangeRaw)
        assertEquals(5200, tools.calibration)
        assertEquals(true, tools.logging)
        assertArrayEquals(byteArrayOf(3, 4, 7, 0, 0, 0, 2, 1, 0), tools.write(BbsTool.LOGGING, 1))
        bytes[8] = 0
        assertNull(BbsTools.decode(bytes).rangeRaw)
        assertNull(BbsTools.decode(bytes).event)
    }
}
