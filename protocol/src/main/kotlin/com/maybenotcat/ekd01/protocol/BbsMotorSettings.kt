package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class BbsField(val id: Int) {
    UNITS(0), MAX_CURRENT(1), CURRENT_RAMP(2), MAX_VOLTAGE(3), LOW_VOLTAGE(4), MAX_SPEED(5),
    SPEED_SENSOR(6), SHIFT_SENSOR(7), WALK_ENABLED(8), TEMPERATURE_SENSORS(9), LIGHTS_MODE(10),
    PRETENSION(11), PRETENSION_CUTOFF(12), WHEEL(13), WHEEL_SIGNALS(14), PAS_START(15), PAS_STOP(16),
    KEEP_CURRENT(17), KEEP_CADENCE(18), THROTTLE_START(19), THROTTLE_END(20), THROTTLE_START_PERCENT(21),
    THROTTLE_SPEED_MODE(22), THROTTLE_SPEED_PERCENT(23), SHIFT_DURATION(24), SHIFT_THRESHOLD(25),
    WALK_DATA(26), MODE_SELECTION(27), STARTUP_LEVEL(28), LEGACY_DISPLAY(29), PAS(30), THROTTLE(31),
    CRUISE(32), VARIABLE_PAS(33), TORQUE_PAS(34), OVERRIDE_CADENCE(35), OVERRIDE_SPEED(36),
    LEVEL_CURRENT(37), LEVEL_THROTTLE(38), LEVEL_CADENCE(39), LEVEL_SPEED(40), TORQUE_AMPLIFICATION(41),
}
enum class BbsOperationState(val id: Int) {
    UNAVAILABLE(0), READING(1), LOADED(2), WRITING(3), VERIFYING(4), VERIFIED(5), TIMEOUT(6),
    REJECTED(7), MISMATCH(8), OFFLINE(9), BUSY(10), UNCONFIRMED(11), UNSUPPORTED(12),
}
data class BbsFirmware(val major: Int, val minor: Int, val patch: Int, val schema: Int, val controller: Int)
data class BbsParameter(val field: BbsField, val value: Int, val minimum: Int, val maximum: Int)
data class BbsMotorSettings(
    val state: BbsOperationState, val revision: Long, val known: Boolean, val restartRequired: Boolean,
    val bank: Int, val level: Int, val firmware: BbsFirmware?, val nativeRevision: Long,
    val verifiedRevision: Long, val parameters: List<BbsParameter>,
) {
    val editable: Boolean get() = known && state in setOf(BbsOperationState.LOADED, BbsOperationState.VERIFIED)
    fun write(edits: Map<BbsField, Int>): ByteArray {
        require(editable && edits.isNotEmpty() && edits.size <= 42)
        val b = ByteBuffer.allocate(9 + edits.size * 3).order(ByteOrder.LITTLE_ENDIAN)
            .put(3.toByte()).put(3.toByte()).putInt(revision.toInt()).put(bank.toByte()).put(level.toByte()).put(edits.size.toByte())
        for ((field, value) in edits.toSortedMap(compareBy { it.id })) {
            val parameter = requireNotNull(parameters.singleOrNull { it.field == field })
            require(value in parameter.minimum..parameter.maximum)
            b.put(field.id.toByte()).putShort(value.toShort())
        }
        return b.array()
    }
    companion object {
        fun read(bank: Int, level: Int, refresh: Boolean): ByteArray {
            require(bank in 0..1 && level in 0..9)
            return byteArrayOf(3, 3, if (refresh) 1 else 0, bank.toByte(), level.toByte())
        }
        fun decode(payload: ByteArray): BbsMotorSettings {
            require(payload.size >= 26 && payload[0] == 1.toByte() && payload[1] == 3.toByte() && payload[2] == 3.toByte())
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            fun u8(offset: Int) = payload[offset].toInt() and 255
            fun u32(offset: Int) = b.getInt(offset).toLong() and 0xffff_ffffL
            val state = requireNotNull(BbsOperationState.entries.find { it.id == u8(3) })
            val count = b.getShort(16).toInt() and 65535
            require(count <= 64 && payload.size == 26 + count * 8 && u8(9) <= 1 && u8(10) <= 9)
            val flags = u8(8)
            val firmware = if (flags and 16 != 0) BbsFirmware(u8(13), u8(14), u8(15), u8(11), u8(12)) else null
            val fields = mutableSetOf<Int>()
            val parameters = mutableListOf<BbsParameter>()
            repeat(count) { index ->
                val offset = 26 + index * 8
                val id = u8(offset); require(fields.add(id))
                val scope = u8(offset + 1); require(scope in 0..1)
                val value = b.getShort(offset + 2).toInt() and 65535
                val minimum = b.getShort(offset + 4).toInt() and 65535
                val maximum = b.getShort(offset + 6).toInt() and 65535
                require(minimum <= maximum)
                BbsField.entries.find { it.id == id }?.let { field ->
                    require(scope == if (id >= 30) 1 else 0)
                    parameters += BbsParameter(field, value, minimum, maximum)
                }
            }
            return BbsMotorSettings(state, u32(4), flags and 1 != 0, flags and 2 != 0,
                u8(9), u8(10), firmware, u32(18), u32(22), parameters)
        }
    }
}

data class BbsEvent(val code: Int, val value: Int?)
enum class BbsTool(val id: Int) { RESET(0), CALIBRATE_VOLTAGE(1), LOGGING(2) }
data class BbsTools(
    val state: BbsOperationState, val revision: Long, val configKnown: Boolean, val restartRequired: Boolean,
    val firmware: BbsFirmware?, val logging: Boolean?, val calibration: Int?, val event: BbsEvent?,
    val eventCount: Long, val rangeRaw: Int?, val rangeAgeTicks: Long, val resetSerial: Long,
    val nativeRevision: Long, val verifiedRevision: Long, val rangeMode: Int, val powerMode: Int,
) {
    fun write(tool: BbsTool, value: Int): ByteArray {
        require(when (tool) { BbsTool.RESET -> value == 1; BbsTool.CALIBRATE_VOLTAGE -> value in 100..10000; BbsTool.LOGGING -> value in 0..1 })
        return ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN).put(3.toByte()).put(4.toByte())
            .putInt(revision.toInt()).put(tool.id.toByte()).putShort(value.toShort()).array()
    }
    companion object {
        fun read(refresh: Boolean = false): ByteArray = byteArrayOf(3, 4, if (refresh) 1 else 0)
        fun decode(payload: ByteArray): BbsTools {
            require(payload.size == 44 && payload[0] == 1.toByte() && payload[1] == 3.toByte() && payload[2] == 4.toByte())
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            fun u8(offset: Int) = payload[offset].toInt() and 255
            fun u32(offset: Int) = b.getInt(offset).toLong() and 0xffff_ffffL
            val state = requireNotNull(BbsOperationState.entries.find { it.id == u8(3) })
            val flags = u8(8); require(u8(15) <= 1 && u8(42) <= 3 && u8(43) <= 3)
            return BbsTools(state, u32(4), flags and 1 != 0, flags and 2 != 0,
                if (flags and 16 != 0) BbsFirmware(u8(9), u8(10), u8(11), u8(12), u8(13)) else null,
                if (flags and 4 != 0) flags and 8 != 0 else null,
                if (flags and 32 != 0) b.getShort(18).toInt() and 65535 else null,
                if (flags and 64 != 0) BbsEvent(u8(14), if (u8(15) == 1) b.getShort(16).toInt() else null) else null,
                u32(20), if (flags and 128 != 0) b.getShort(24).toInt() and 65535 else null,
                u32(26), u32(30), u32(34), u32(38), u8(42), u8(43))
        }
    }
}
