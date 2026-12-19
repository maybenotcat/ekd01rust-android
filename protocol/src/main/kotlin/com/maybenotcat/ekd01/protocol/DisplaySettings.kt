package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class DisplaySetting(val id: Int) {
    THEME(1), BRIGHTNESS(2), IMPERIAL(3), ASSIST_LEVELS(4), AUTO_OFF_MINUTES(5),
    BLUETOOTH(6), LANGUAGE(7), FLIP_SCREEN(8), BATTERY_SOURCE(9), MOTOR_PROTOCOL(10),
    POWER_MODE(11), SERVICE_INTERVAL_KM(12), BBS_RANGE_MODE(13),
}

enum class DisplayAction(val id: Int) {
    RESET_TRIP(0), RESET_SERVICE(1), CLEAR_ERROR_HISTORY(2), RESET_DISPLAY_SETTINGS(3), SET_CLOCK(4),
}

data class DisplaySettings(val revision: Long, val values: Map<DisplaySetting, Int>) {
    fun action(action: DisplayAction, hour: Int = 0, minute: Int = 0): ByteArray {
        require(hour in 0..23 && minute in 0..59)
        val bytes = ByteBuffer.allocate(if (action == DisplayAction.SET_CLOCK) 8 else 6)
            .order(ByteOrder.LITTLE_ENDIAN).put(action.id.toByte()).put(1.toByte()).putInt(revision.toInt())
        if (action == DisplayAction.SET_CLOCK) bytes.put(hour.toByte()).put(minute.toByte())
        return bytes.array()
    }
    fun setClock(time: java.time.LocalTime): ByteArray =
        action(DisplayAction.SET_CLOCK, time.hour, time.minute) + time.second.toByte()

    fun write(field: DisplaySetting, value: Int): ByteArray = ByteBuffer.allocate(10)
        .order(ByteOrder.LITTLE_ENDIAN).putInt(revision.toInt()).putShort(field.id.toShort()).putInt(value).array()

    companion object {
        fun decode(payload: ByteArray): DisplaySettings {
            require(payload.size >= 6)
            val input = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val revision = input.int.toLong() and 0xffff_ffffL
            val count = input.short.toInt() and 0xffff
            require(payload.size == 6 + count * 6 && count <= 100)
            val fields = mutableMapOf<DisplaySetting, Int>()
            val seen = mutableSetOf<Int>()
            repeat(count) {
                val id = input.short.toInt() and 0xffff
                require(seen.add(id)) { "Duplicate setting" }
                val value = input.int
                DisplaySetting.entries.firstOrNull { it.id == id }?.let { fields[it] = value }
            }
            return DisplaySettings(revision, fields)
        }
    }
}
