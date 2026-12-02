package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Diagnostics(
    val clockHour: Int?, val clockMinute: Int?, val flashWritable: Boolean,
    val motorOnline: Boolean, val deviceTick: Long, val jedec: Long,
    val motorRx: Long, val motorTx: Long, val mcuRx: Long, val adcMillivolts: Long?,
    val uartErrors: Long, val malformedFrames: Long, val lastCanId: Long,
    val errors: List<Long>, val odometerMetres: Long, val tripMetres: Long,
    val serviceMetres: Long, val serviceIntervalKm: Long,
) {
    companion object {
        fun decode(payload: ByteArray): Diagnostics {
            require(payload.size == 96 && payload[0] == 1.toByte()) { "Unsupported diagnostics schema" }
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            fun u32(offset: Int) = b.getInt(offset).toLong() and 0xffff_ffffL
            val flags = payload[3].toInt() and 255
            val clock = flags and 4 != 0
            val hour = payload[1].toInt() and 255
            val minute = payload[2].toInt() and 255
            require(!clock || hour < 24 && minute < 60)
            return Diagnostics(if (clock) hour else null, if (clock) minute else null,
                flags and 1 != 0, flags and 8 != 0, u32(4), u32(8), u32(12), u32(16), u32(20),
                if (flags and 2 != 0) u32(24) else null, u32(28), u32(32), u32(36),
                (0 until 10).map { u32(40 + it * 4) }.filter { it != 0L },
                u32(80), u32(84), u32(88), u32(92))
        }
    }
}
