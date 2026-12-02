package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** An unsigned display-only OTA package. A digest is not a publisher signature. */
class FirmwarePackage private constructor(
    val hardware: Hardware,
    val buildId: String,
    private val payload: ByteArray,
    private val envelope: ByteArray,
) {
    enum class Hardware { CAN, UART }

    val size: Int get() = payload.size
    fun manifest(): ByteArray = envelope.copyOf()
    fun imageHash(): ByteArray = envelope.copyOfRange(20, 52)

    /** Chunks stay within one erase sector; callers send the returned length. */
    fun chunk(offset: Int, maximum: Int = MAX_CHUNK): ByteArray {
        require(offset in 0 until size && offset % 4 == 0)
        require(maximum in 4..MAX_CHUNK && maximum % 4 == 0)
        val length = minOf(maximum, size - offset, SECTOR_BYTES - offset % SECTOR_BYTES)
        return payload.copyOfRange(offset, offset + length)
    }

    companion object {
        const val HEADER_BYTES = 64
        const val SLOT_BYTES = 0x200000
        const val MAX_FILE_BYTES = HEADER_BYTES + SLOT_BYTES
        const val MAX_CHUNK = 1024
        const val SECTOR_BYTES = 4096
        const val CHECKPOINT_BYTES = 65536
        private const val APP_HEADER_BYTES = 0x520
        private const val DESCRIPTOR_OFFSET = APP_HEADER_BYTES + 64
        private const val APP_ADDRESS = 0x10050000

        fun parse(bytes: ByteArray, expected: Hardware): FirmwarePackage {
            require(bytes.size in (HEADER_BYTES + DESCRIPTOR_OFFSET + 16)..MAX_FILE_BYTES) {
                "Invalid OTA package length"
            }
            val header = bytes.copyOfRange(0, HEADER_BYTES)
            require(header.copyOfRange(0, 4).contentEquals("EKOT".toByteArray(Charsets.US_ASCII)))
            require(header[4] == 1.toByte() && header[5] == 0.toByte() && header[7] == 1.toByte()) {
                "Unsupported OTA target or layout"
            }
            require(header.copyOfRange(52, 64).all { it == 0.toByte() })
            val hardware = when (header[6].toInt()) {
                0 -> Hardware.CAN
                1 -> Hardware.UART
                else -> error("Unknown OTA hardware")
            }
            require(hardware == expected) { "Firmware belongs to a different display variant" }
            val size = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
            require(size in (DESCRIPTOR_OFFSET + 16)..SLOT_BYTES && size % 4 == 0)
            require(bytes.size == HEADER_BYTES + size) { "Truncated or trailing OTA data" }
            val payload = bytes.copyOfRange(HEADER_BYTES, bytes.size)
            require(MessageDigest.getInstance("SHA-256").digest(payload)
                .contentEquals(header.copyOfRange(20, 52))) { "Firmware digest mismatch" }
            val descriptor = payload.copyOfRange(DESCRIPTOR_OFFSET, DESCRIPTOR_OFFSET + 16)
            require(descriptor.copyOfRange(0, 4).contentEquals("EKAP".toByteArray(Charsets.US_ASCII)))
            require(descriptor[4] == 1.toByte() && descriptor[5] == header[6]
                && descriptor[6] == 1.toByte() && descriptor[7] == 0.toByte())
            require(descriptor.copyOfRange(8, 16).contentEquals(header.copyOfRange(12, 20))) {
                "Image and package identities differ"
            }
            validateGfh(payload)
            val id = header.copyOfRange(12, 20).joinToString("") { "%02x".format(it.toInt() and 255) }
            return FirmwarePackage(hardware, id, payload, header)
        }

        private fun validateGfh(image: ByteArray) {
            val words = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
            require(image.copyOfRange(0, 4).contentEquals(byteArrayOf(0x4d, 0x4d, 0x4d, 1)))
            require(image.copyOfRange(8, 17).contentEquals("FILE_INFO".toByteArray(Charsets.US_ASCII)))
            require(image.copyOfRange(24, 28).contentEquals(byteArrayOf(0, 1, 7, 0)))
            require(words.getInt(28) == APP_ADDRESS && words.getInt(32) == image.size)
            require(words.getInt(40) == APP_HEADER_BYTES && words.getInt(44) == 0
                && words.getInt(48) == APP_HEADER_BYTES)
            repeat(8) { vector ->
                val offset = APP_HEADER_BYTES + vector * 4
                val target = words.getInt(offset + 32)
                require(words.getInt(offset) == 0xe59ff018.toInt())
                require(target % 4 == 0 && target >= APP_ADDRESS + APP_HEADER_BYTES + 64
                    && target < APP_ADDRESS + image.size)
            }
        }
    }
}
