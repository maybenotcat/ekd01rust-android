package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class CanSettingsTarget(val id: Int) { BASIC(0), ASSIST_LIMITS(1), START_RESPONSE(2) }
enum class MotorOperationState(val id: Int) {
    UNAVAILABLE(0), READING(1), LOADED(2), WRITING(3), VERIFYING(4), VERIFIED(5),
    TIMEOUT(6), REJECTED(7), MISMATCH(8), OFFLINE(9), BUSY(10),
}
data class CanBasicSettings(val speedLimitX100: Int, val wheelX10: Int, val circumferenceMm: Int)
class CanMotorSettings private constructor(
    val target: CanSettingsTarget, val state: MotorOperationState, val revision: Long,
    val valid: Boolean, val levels: Int, val basic: CanBasicSettings?, private val block: ByteArray?,
) {
    val editable: Boolean get() = valid && state in setOf(MotorOperationState.LOADED, MotorOperationState.VERIFIED)
    fun parameter(parameter: Int, level: Int): Int {
        require(valid && block != null)
        return block[offset(parameter, level)].toInt() and 255
    }
    private fun offset(parameter: Int, level: Int): Int {
        require(level in 1..levels)
        val index = when (levels) { 3 -> listOf(2, 4, 8)[level - 1]; 5 -> listOf(1, 3, 5, 7, 8)[level - 1]; else -> level - 1 }
        val base = when (target) {
            CanSettingsTarget.ASSIST_LIMITS -> when (parameter) { 0 -> 40; 1 -> 49; else -> error("Unknown assist parameter") }
            CanSettingsTarget.START_RESPONSE -> { require(parameter == 0); 1 }
            else -> error("Not an advanced block")
        }
        return base + index
    }
    fun writeBasic(values: CanBasicSettings): ByteArray {
        require(editable && target == CanSettingsTarget.BASIC)
        require(values.speedLimitX100 in 100..9900 && values.wheelX10 in 60..340 && values.circumferenceMm in 400..3000)
        return ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(0.toByte()).put(0.toByte()).putInt(revision.toInt())
            .putShort(values.speedLimitX100.toShort()).putShort(values.wheelX10.toShort()).putShort(values.circumferenceMm.toShort()).array()
    }
    fun writeParameter(parameter: Int, level: Int, value: Int): ByteArray {
        require(editable && target != CanSettingsTarget.BASIC)
        offset(parameter, level)
        require(value in 1..(if (target == CanSettingsTarget.START_RESPONSE) 8 else 100))
        return ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put(0.toByte()).put(target.id.toByte()).putInt(revision.toInt())
            .put(levels.toByte()).put(parameter.toByte()).put(level.toByte()).put(value.toByte()).array()
    }
    companion object {
        fun read(target: CanSettingsTarget, refresh: Boolean): ByteArray = byteArrayOf(0, target.id.toByte(), if (refresh) 1 else 0)
        fun decode(payload: ByteArray): CanMotorSettings {
            require(payload.size >= 10 && payload[0] == 1.toByte() && payload[1] == 0.toByte())
            val target = requireNotNull(CanSettingsTarget.entries.find { it.id == payload[2].toInt() })
            val state = requireNotNull(MotorOperationState.entries.find { it.id == payload[3].toInt() })
            require(payload.size == if (target == CanSettingsTarget.BASIC) 16 else 74)
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val valid = payload[8].toInt(); require(valid in 0..1)
            val levels = payload[9].toInt(); require(levels in listOf(3, 5, 9))
            val values = if (target == CanSettingsTarget.BASIC) CanBasicSettings(
                b.getShort(10).toInt() and 65535, b.getShort(12).toInt() and 65535, b.getShort(14).toInt() and 65535) else null
            return CanMotorSettings(target, state, b.getInt(4).toLong() and 0xffff_ffffL, valid == 1, levels, values,
                if (values == null) payload.copyOfRange(10, 74) else null)
        }
    }
}
