package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeNotNull
import java.io.File

class FirmwarePackageTest {
    @Test fun gzipRoundtripPreservesRawImageAndRejectsDamage() {
        val original = FirmwarePackage.parse(fixture(), FirmwarePackage.Hardware.UART)
        val gzip = original.gzip()
        assertTrue(gzip.compressed)
        assertEquals(96, gzip.manifest().size)
        assertEquals(original.size, gzip.imageSize)
        var payload = byteArrayOf()
        while (payload.size < gzip.size) payload += gzip.streamChunk(payload.size, 1888)
        val packed = gzip.manifest() + payload
        val parsed = FirmwarePackage.parse(packed, FirmwarePackage.Hardware.UART)
        assertArrayEquals(original.manifest(), parsed.uncompressed().manifest())
        assertArrayEquals(original.chunk(0), parsed.uncompressed().chunk(0))
        for (at in listOf(56, 57, 64, packed.lastIndex, packed.size - 8)) {
            val damaged = packed.copyOf()
            damaged[at] = (damaged[at].toInt() xor 1).toByte()
            if (at >= 96) MessageDigest.getInstance("SHA-256").digest(damaged.copyOfRange(96, damaged.size)).copyInto(damaged, 64)
            assertThrows(Exception::class.java) { FirmwarePackage.parse(damaged, FirmwarePackage.Hardware.UART) }
        }
    }
    @Test fun acceptsActualRustPackerOutputWhenSupplied() {
        val first = System.getenv("EKD01_OTA_TEST_FILE")
        assumeNotNull(first)
        for (path in listOfNotNull(first, System.getenv("EKD01_OTA_TEST_SECOND_FILE"))) {
            val bytes = File(path).readBytes()
            val hardware = when (bytes[6].toInt()) {
                0 -> FirmwarePackage.Hardware.CAN
                1 -> FirmwarePackage.Hardware.UART
                else -> error("Unknown hardware in integration fixture")
            }
            val image = FirmwarePackage.parse(bytes, hardware)
            val headerSize = if (bytes[4] == 2.toByte()) 96 else 64
            assertEquals(bytes.size - headerSize, image.size)
            assertArrayEquals(bytes.copyOfRange(0, headerSize), image.manifest())
        }
    }

    private fun fixture(): ByteArray {
        val image = ByteArray(8192) { 0xff.toByte() }
        val words = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
        byteArrayOf(0x4d, 0x4d, 0x4d, 1).copyInto(image)
        "FILE_INFO".toByteArray().copyInto(image, 8)
        byteArrayOf(0, 1, 7, 0).copyInto(image, 24)
        listOf(28 to 0x10050000, 32 to image.size, 40 to 0x520, 44 to 0, 48 to 0x520)
            .forEach { (offset, value) -> words.putInt(offset, value) }
        repeat(8) { vector ->
            words.putInt(0x520 + vector * 4, 0xe59ff018.toInt())
            words.putInt(0x540 + vector * 4, 0x10050570)
        }
        "EKAP".toByteArray().copyInto(image, 0x560)
        byteArrayOf(1, 1, 1, 0).copyInto(image, 0x564)
        "12345678".toByteArray().copyInto(image, 0x568)
        val header = ByteArray(64)
        "EKOT".toByteArray().copyInto(header)
        byteArrayOf(1, 0, 1, 1).copyInto(header, 4)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(8, image.size)
        "12345678".toByteArray().copyInto(header, 12)
        MessageDigest.getInstance("SHA-256").digest(image).copyInto(header, 20)
        return header + image
    }

    @Test fun validatesDigestVariantAndExactPackageLength() {
        val bytes = fixture()
        val image = FirmwarePackage.parse(bytes, FirmwarePackage.Hardware.UART)
        assertEquals(8192, image.size)
        assertEquals("3132333435363738", image.buildId)
        assertEquals(4, image.chunk(4092).size)
        assertEquals(1024, image.chunk(4096).size)
        listOf(bytes + byteArrayOf(0), bytes.copyOf(bytes.size - 1),
            bytes.copyOf().also { it[it.lastIndex] = 0 },
            bytes.copyOf().also { it[52] = 1 },
            bytes.copyOf().also { it[5] = 1 }).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                FirmwarePackage.parse(invalid, FirmwarePackage.Hardware.UART)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            FirmwarePackage.parse(bytes, FirmwarePackage.Hardware.CAN)
        }
        assertThrows(IllegalArgumentException::class.java) { image.chunk(Int.MAX_VALUE) }
    }

    @Test fun rejectsInvalidGfhOrDescriptorEvenWhenDigestIsRecomputed() {
        for (offset in listOf(28, 32, 44, 0x520, 0x540, 0x565, 0x568)) {
            val bytes = fixture()
            if (offset == 0x540) {
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(64 + offset, 0)
            } else {
                bytes[64 + offset] = (bytes[64 + offset].toInt() xor 4).toByte()
            }
            MessageDigest.getInstance("SHA-256").digest(bytes.copyOfRange(64, bytes.size))
                .copyInto(bytes, 20)
            assertThrows(IllegalArgumentException::class.java) {
                FirmwarePackage.parse(bytes, FirmwarePackage.Hardware.UART)
            }
        }
    }
}
