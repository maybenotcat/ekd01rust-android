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
    private val image: ByteArray,
) {
    enum class Hardware { CAN, UART }

    val size: Int get() = payload.size
    val imageSize: Int get() = image.size
    val compressed: Boolean get() = envelope[4] == 2.toByte()
    fun manifest(): ByteArray = envelope.copyOf()
    fun imageHash(): ByteArray = envelope.copyOfRange(20, 52)
    fun streamChunk(offset: Int, maximum: Int): ByteArray {
        require(offset in 0 until size && maximum in 1..(8 * 236))
        return payload.copyOfRange(offset, minOf(size, offset + maximum))
    }
    fun uncompressed(): FirmwarePackage {
        if (!compressed) return this
        val header = envelope.copyOf(HEADER_BYTES)
        header[4] = 1; header.fill(0, 52, 64)
        return FirmwarePackage(hardware, buildId, image, header, image)
    }
    fun gzip(): FirmwarePackage {
        if (compressed) return this
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(output).use { it.write(image) }
        val data = output.toByteArray()
        val header = envelope.copyOf(GZIP_HEADER_BYTES)
        header[4] = 2
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(52, data.size)
        header[56] = 1
        MessageDigest.getInstance("SHA-256").digest(data).copyInto(header, 64)
        return FirmwarePackage(hardware, buildId, data, header, image)
    }

    /** Chunks stay within one erase sector; callers send the returned length. */
    fun chunk(offset: Int, maximum: Int = MAX_CHUNK): ByteArray {
        require(offset in 0 until size && offset % 4 == 0)
        require(maximum in 4..MAX_CHUNK && maximum % 4 == 0)
        val length = minOf(maximum, size - offset, SECTOR_BYTES - offset % SECTOR_BYTES)
        return payload.copyOfRange(offset, offset + length)
    }

    companion object {
        const val HEADER_BYTES = 64
        const val GZIP_HEADER_BYTES = 96
        const val SLOT_BYTES = 0x375000
        const val LAYOUT_VERSION = 2
        const val MAX_COMPRESSED_BYTES = SLOT_BYTES + 65536
        const val MAX_FILE_BYTES = GZIP_HEADER_BYTES + MAX_COMPRESSED_BYTES
        const val MAX_CHUNK = 1024
        const val SECTOR_BYTES = 4096
        const val CHECKPOINT_BYTES = 65536
        private const val APP_HEADER_BYTES = 0x520
        private const val DESCRIPTOR_OFFSET = APP_HEADER_BYTES + 64
        private const val APP_ADDRESS = 0x10050000

        fun parse(bytes: ByteArray, expected: Hardware): FirmwarePackage {
            require(bytes.size in (HEADER_BYTES + 1)..MAX_FILE_BYTES) {
                "Invalid OTA package length"
            }
            val version = bytes[4].toInt()
            require(version in 1..2) { "Unsupported OTA version" }
            val headerBytes = if (version == 2) GZIP_HEADER_BYTES else HEADER_BYTES
            require(bytes.size >= headerBytes + 1)
            val header = bytes.copyOfRange(0, headerBytes)
            require(header.copyOfRange(0, 4).contentEquals("EKOT".toByteArray(Charsets.US_ASCII)))
            require(header[5] == 0.toByte() && header[7] == LAYOUT_VERSION.toByte()) {
                "Unsupported OTA target or layout"
            }
            if (version == 1) require(header.copyOfRange(52, 64).all { it == 0.toByte() })
            else require(header[56] == 1.toByte() && header.copyOfRange(57, 64).all { it == 0.toByte() })
            val hardware = when (header[6].toInt()) {
                0 -> Hardware.CAN
                1 -> Hardware.UART
                else -> error("Unknown OTA hardware")
            }
            require(hardware == expected) { "Firmware belongs to a different display variant" }
            val size = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8)
            require(size in (DESCRIPTOR_OFFSET + 16)..SLOT_BYTES && size % 4 == 0)
            val transferSize = if (version == 2) ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(52) else size
            require(transferSize in (if (version == 2) 18 else size)..(if (version == 2) MAX_COMPRESSED_BYTES else size))
            require(bytes.size == headerBytes + transferSize) { "Truncated or trailing OTA data" }
            val payload = bytes.copyOfRange(headerBytes, bytes.size)
            val image = if (version == 2) {
                require(MessageDigest.getInstance("SHA-256").digest(payload).contentEquals(header.copyOfRange(64, 96)))
                require(payload.copyOfRange(0, 4).contentEquals(byteArrayOf(31, -117, 8, 0)))
                require(ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getInt(payload.size - 4) == size)
                val expanded = ByteArray(size)
                java.util.zip.GZIPInputStream(payload.inputStream()).use { input ->
                    var offset = 0
                    while (offset < size) {
                        val read = input.read(expanded, offset, size - offset)
                        require(read > 0) { "Truncated gzip image" }
                        offset += read
                    }
                    require(input.read() == -1) { "Gzip image exceeds its declared size" }
                }
                expanded
            } else payload
            require(MessageDigest.getInstance("SHA-256").digest(image)
                .contentEquals(header.copyOfRange(20, 52))) { "Firmware digest mismatch" }
            val descriptor = image.copyOfRange(DESCRIPTOR_OFFSET, DESCRIPTOR_OFFSET + 16)
            require(descriptor.copyOfRange(0, 4).contentEquals("EKAP".toByteArray(Charsets.US_ASCII)))
            require(descriptor[4] == 1.toByte() && descriptor[5] == header[6]
                && descriptor[6] == LAYOUT_VERSION.toByte() && descriptor[7] == 0.toByte())
            require(descriptor.copyOfRange(8, 16).contentEquals(header.copyOfRange(12, 20))) {
                "Image and package identities differ"
            }
            validateGfh(image)
            val id = header.copyOfRange(12, 20).joinToString("") { "%02x".format(it.toInt() and 255) }
            return FirmwarePackage(hardware, id, payload, header, image)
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
