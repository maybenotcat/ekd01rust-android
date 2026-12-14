package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class StockGroup(val id: Int, val size: Int) {
    ID(0x50, 0), GENERAL(0x51, 16), BASIC(0x52, 24), PAS(0x53, 11), THROTTLE(0x54, 6), CALIBRATION(0xfe, 2);

    fun read(start: Boolean) = byteArrayOf(2, id.toByte(), if (start) 1 else 0)
}

enum class StockCalibration(val command: Int) { INCREASE(2), DECREASE(3), SAVE(4) }

data class StockField(val range: IntRange, val scale: Int = 1, val automatic: Boolean = false) {
    fun accepts(value: Int) = value in range || (automatic && value == 255)
}

enum class StockStatus(val code: Int) {
    READY(2), PENDING(3), VERIFIED(5), TIMEOUT(6), INVALID(7), MISMATCH(8)
}

class StockBafang private constructor(
    val group: StockGroup, val status: StockStatus, val revision: Int, val currentCap: Int?,
    val errorField: Int?, val values: List<Int>,
) {
    val ready get() = status == StockStatus.READY || status == StockStatus.VERIFIED
    val speedSensorType get() = if (ready && group == StockGroup.BASIC) values[23] shr 6 else null

    fun fieldValue(index: Int): Int =
        if (group == StockGroup.BASIC && index == 23) values[index] and 63 else values[index]

    fun field(index: Int, voltageClass: Int? = null): StockField {
        require(ready && index in values.indices)
        return when (group) {
            StockGroup.BASIC -> when (index) {
                0 -> StockField(when (voltageClass) {
                    0 -> 18..22
                    1 -> 28..32
                    null, 2 -> 38..43
                    3 -> 48..55
                    4 -> 18..43
                    else -> 18..55
                })
                1 -> StockField(0..(currentCap ?: 28))
                22 -> StockField(32..60, scale = 2)
                23 -> StockField(1..63)
                else -> StockField(0..100)
            }
            StockGroup.PAS -> when (index) {
                0 -> StockField(0..3)
                1 -> StockField(0..9, automatic = true)
                2 -> StockField(15..40, automatic = true)
                3 -> StockField(0..100)
                4, 8 -> StockField(1..8)
                5 -> StockField(1..20)
                6 -> StockField(10..80, automatic = true)
                7 -> StockField(1..255)
                9 -> StockField(0..255)
                else -> StockField(1..100)
            }
            StockGroup.THROTTLE -> when (index) {
                0, 1 -> StockField(0..50, scale = 10)
                2 -> StockField(0..1)
                3 -> StockField(0..9, automatic = true)
                4 -> StockField(15..40, automatic = true)
                else -> StockField(0..100)
            }
            else -> error("No editable fields")
        }
    }

    private fun header(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        .put(2.toByte()).put(group.id.toByte()).putInt(revision)

    fun write(index: Int, value: Int, voltageClass: Int? = null): ByteArray {
        require(field(index, voltageClass).accepts(value) && fieldValue(index) != value)
        return header(8).put(index.toByte()).put(value.toByte()).array()
    }

    fun calibrate(action: StockCalibration): ByteArray {
        require(ready && group == StockGroup.CALIBRATION)
        require(when (action) {
            StockCalibration.INCREASE -> values[1] < 32
            StockCalibration.DECREASE -> values[1] > -32
            StockCalibration.SAVE -> values[1] != values[0]
        })
        return header(7).put(action.command.toByte()).array()
    }

    companion object {
        fun decode(group: StockGroup, bytes: ByteArray): StockBafang {
            require(bytes.size >= 35)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun next() = buffer.get().toInt() and 255
            require(next() == 1 && next() == 2 && next() == group.id)
            val code = next()
            val status = StockStatus.entries.single { it.code == code }
            val revision = buffer.int
            val cap = next()
            val error = next().takeUnless { it == 255 }
            val size = next()
            val ready = status == StockStatus.READY || status == StockStatus.VERIFIED
            if (!ready) require(size == 0)
            else if (group != StockGroup.ID) require(size == group.size)
            require(bytes.size == maxOf(35, 11 + size))
            return StockBafang(group, status, revision, cap.takeIf { it != 0 }, error,
                List(size) { if (group == StockGroup.CALIBRATION) buffer.get().toInt() else next() })
        }
    }
}
