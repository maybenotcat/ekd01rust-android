package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class OriginalUartProtocol(val id: Int, val speedLimits: IntRange, val wheelSizesX10: IntRange) {
    TONGSHENG(1, 11..99, 60..340),
    BAFANG(2, 10..60, 50..350);

    fun accepts(speedLimit: Int, wheelX10: Int): Boolean =
        speedLimit in speedLimits && wheelX10 in wheelSizesX10 &&
            (this != TONGSHENG || wheelX10 % 10 == 0)
}
data class UartMotorSettings(
    val protocol: OriginalUartProtocol, val revision: Long, val ready: Boolean,
    val persisted: Boolean, val levels: Int, val speedLimit: Int, val wheelX10: Int, val circumferenceMm: Int,
) {
    fun write(speedLimit: Int, wheelX10: Int): ByteArray {
        require(ready && protocol.accepts(speedLimit, wheelX10))
        return ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put(protocol.id.toByte()).put(0.toByte())
            .putInt(revision.toInt()).putShort((speedLimit * 100).toShort()).putShort(wheelX10.toShort()).array()
    }
    companion object {
        fun read(protocol: OriginalUartProtocol, refresh: Boolean): ByteArray = byteArrayOf(protocol.id.toByte(), 0, if (refresh) 1 else 0)
        fun decode(payload: ByteArray): UartMotorSettings {
            require(payload.size == 16 && payload[0] == 1.toByte() && payload[2] == 0.toByte())
            val protocol = requireNotNull(OriginalUartProtocol.entries.find { it.id == payload[1].toInt() })
            val state = payload[3].toInt(); require(state == 3 || state == 11)
            val flags = payload[8].toInt() and 255; require(flags in 1..3 && flags and 1 != 0)
            val levels = payload[9].toInt() and 255; require(levels in listOf(3, 5, 9))
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val limit = b.getShort(10).toInt() and 65535
            val wheel = b.getShort(12).toInt() and 65535
            require(limit % 100 == 0 && protocol.accepts(limit / 100, wheel))
            return UartMotorSettings(protocol, b.getInt(4).toLong() and 0xffff_ffffL, state == 11, flags and 2 != 0,
                levels, limit / 100, wheel, b.getShort(14).toInt() and 65535)
        }
    }
}
