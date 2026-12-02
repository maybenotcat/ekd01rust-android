package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class BatteryField { VOLTAGE_UV, CHARGE_PERCENT, CURRENT_MA, TEMPERATURE_TENTHS_C, REMAINING_MAH, FULL_MAH, ABSOLUTE_PERCENT, CYCLES }
data class BatterySnapshot(
    val bmsMeasurements: Boolean, val cellsSupported: Boolean, val versionsSupported: Boolean,
    val fields: Map<BatteryField, Long?>, val cellsFresh: Boolean, val cellsMillivolts: List<Int?>,
    val software: String?, val hardware: String?,
) {
    companion object {
        fun decode(payload: ByteArray): BatterySnapshot {
            require(payload.size == 120 && payload[0] == 1.toByte()) { "Unsupported battery schema" }
            fun u8(offset: Int) = payload[offset].toInt() and 255
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val caps = u8(1); val supported = u8(2); val valid = u8(3)
            val cellsFresh = u8(4) == 1; val count = u8(5)
            require(caps and 7 == caps && valid and supported == valid && u8(4) in 0..1)
            require(count <= 20 && (caps and 2 != 0 || count == 0 && !cellsFresh))
            require(u8(6) <= 20 && u8(7) <= 20 && (caps and 4 != 0 || u8(6) == 0 && u8(7) == 0))
            val fields = mutableMapOf<BatteryField, Long?>()
            for (field in BatteryField.entries) {
                val mask = 1 shl field.ordinal
                if (supported and mask == 0) continue
                val raw = b.getInt(8 + field.ordinal * 4)
                val signed = field == BatteryField.CURRENT_MA || field == BatteryField.TEMPERATURE_TENTHS_C
                val value = if (valid and mask == 0) null else if (signed) raw.toLong() else raw.toLong() and 0xffff_ffffL
                if ((field == BatteryField.CHARGE_PERCENT || field == BatteryField.ABSOLUTE_PERCENT) && value != null) require(value <= 100)
                fields[field] = value
            }
            fun version(index: Int): String? {
                val length = u8(6 + index)
                if (length == 0) return null
                return payload.copyOfRange(80 + index * 20, 80 + index * 20 + length)
                    .decodeToString(throwOnInvalidSequence = true).also { text -> require(text.none { it.isISOControl() }) }
            }
            return BatterySnapshot(caps and 1 != 0, caps and 2 != 0, caps and 4 != 0, fields, cellsFresh,
                (0 until count).map { if (cellsFresh) b.getShort(40 + it * 2).toInt() and 65535 else null }, version(0), version(1))
        }
    }
}
