package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class UpdateCapabilities(val available: Boolean, val hardware: FirmwarePackage.Hardware,
    val slotBytes: Int, val chunkBytes: Int, val alignment: Int, val checkpointBytes: Int,
    val gzipStream: Boolean = false, val windowPackets: Int = 0) {
    companion object {
        fun decode(bytes: ByteArray): UpdateCapabilities {
            val streaming = bytes.size == 24 && bytes[0] == 2.toByte()
            require((streaming || bytes.size == 16 && bytes[0] == 1.toByte()) && bytes[1] == 0.toByte())
            require(bytes[2].toInt() in 0..1)
            val hardware = FirmwarePackage.Hardware.entries.getOrNull(bytes[3].toInt())
                ?: error("Unknown update hardware")
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val slot = input.getInt(4)
            val chunk = input.getShort(8).toInt() and 65535
            val alignment = input.getShort(10).toInt() and 65535
            val checkpoint = input.getInt(12)
            require(slot == FirmwarePackage.SLOT_BYTES) { "Incompatible flash layout; install the matching firmware and bootloader over USB" }
            require(chunk in 4..FirmwarePackage.MAX_CHUNK
                && chunk % 4 == 0 && alignment == 4 && checkpoint == FirmwarePackage.CHECKPOINT_BYTES)
            val window = if (streaming) input.getShort(20).toInt() and 65535 else 0
            if (streaming) require(input.getInt(16) == FirmwarePackage.MAX_COMPRESSED_BYTES && window in 1..8
                && bytes[22] == 1.toByte() && bytes[23] == 1.toByte())
            return UpdateCapabilities(bytes[2] == 1.toByte(), hardware, slot, chunk, alignment, checkpoint, streaming, window)
        }
    }
}

enum class UpdatePhase { IDLE, RECEIVING, VERIFYING, READY, ACTIVATED, FAILED }

data class UpdateProgress(val phase: UpdatePhase, val error: ResponseStatus,
    val received: Int, val committed: Int, val verified: Int, val size: Int,
    val hash: ByteArray, val buildId: String, val imageSize: Int = size,
    val token: Long = 0, val windowPackets: Int = 0, val processing: Int = 0) {
    fun matches(file: FirmwarePackage): Boolean = imageSize == file.imageSize && hash.contentEquals(file.imageHash()) && buildId == file.buildId

    companion object {
        fun decode(bytes: ByteArray): UpdateProgress {
            val streaming = bytes.size == 72 && bytes[0] == 2.toByte()
            require(streaming || bytes.size == 64 && bytes[0] == 1.toByte() && bytes.copyOfRange(60, 64).all { it == 0.toByte() })
            val phase = UpdatePhase.entries.getOrNull(bytes[1].toInt()) ?: error("Unknown update state")
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val error = ResponseStatus.entries.singleOrNull { it.id == (input.getShort(2).toInt() and 65535) }
                ?: error("Unknown update error")
            val received = input.getInt(4); val committed = input.getInt(8)
            val verified = input.getInt(12); val size = input.getInt(16)
            val imageSize = if (streaming) input.getInt(60) else size
            require(size in 0..(if (streaming) FirmwarePackage.MAX_COMPRESSED_BYTES else FirmwarePackage.SLOT_BYTES)
                && received in 0..size && committed in 0..received && verified in 0..imageSize)
            if (streaming) {
                require(imageSize in 1..FirmwarePackage.SLOT_BYTES && imageSize % 4 == 0 && committed == 0
                    && bytes[69] == 1.toByte() && bytes[70].toInt() in 0..2 && bytes[71] == 0.toByte())
                require((bytes[68].toInt() and 255) in 1..8)
            } else {
                require(listOf(received, committed, verified, size).all { it % 4 == 0 })
                require(committed == size || committed % FirmwarePackage.CHECKPOINT_BYTES == 0)
            }
            require(phase == UpdatePhase.IDLE || size > 0)
            if (phase == UpdatePhase.READY || phase == UpdatePhase.ACTIVATED) require(received == size)
            val id = bytes.copyOfRange(52, 60).joinToString("") { "%02x".format(it.toInt() and 255) }
            return UpdateProgress(phase, error, received, committed, verified, size, bytes.copyOfRange(20, 52), id,
                imageSize, if (streaming) input.getInt(64).toLong() and 0xffff_ffffL else 0,
                if (streaming) bytes[68].toInt() and 255 else 0, if (streaming) bytes[70].toInt() else 0)
        }
        fun chunk(file: FirmwarePackage, offset: Int, maximum: Int): ByteArray {
            val data = file.chunk(offset, maximum)
            return ByteBuffer.allocate(37 + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(0).put(file.imageHash()).putInt(offset).put(data).array()
        }
        fun identify(file: FirmwarePackage): ByteArray = byteArrayOf(0) + file.imageHash()
    }
}
