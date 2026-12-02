package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Telemetry(
    val active: Boolean,
    val motorProtocol: Int,
    val deviceTick: Long,
    val speedKmh: Double?,
    val powerWatts: Int?,
    val voltageVolts: Double?,
    val currentAmps: Double?,
    val batteryPercent: Int?,
    val assist: Int,
    val levels: Int,
    val lights: Boolean,
    val tripMetres: Long,
    val odometerMetres: Long,
    val rangeRaw: Int?,
    val cadenceRpm: Int?,
    val motorCelsius: Int?,
    val controllerCelsius: Int?,
    val error: Long,
    val sinceServiceMetres: Long,
    val serviceIntervalKm: Long,
    val imperial: Boolean = false,
) {
    companion object {
        fun decode(payload: ByteArray): Telemetry {
            require(payload.size == 56 && payload[0] == 1.toByte()) { "Unsupported telemetry schema" }
            val b = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            fun u8(offset: Int) = payload[offset].toInt() and 255
            fun u16(offset: Int) = b.getShort(offset).toInt() and 65535
            fun u32(offset: Int) = b.getInt(offset).toLong() and 0xffff_ffffL
            val flags = b.getInt(4)
            fun present(bit: Int) = flags and (1 shl bit) != 0
            val charge = if (present(4)) u8(14).also { require(it <= 100) } else null
            return Telemetry(
                active = u8(1) != 0, motorProtocol = u8(2), deviceTick = u32(8),
                speedKmh = if (present(0)) u16(12) / 100.0 else null,
                powerWatts = if (present(1)) b.getInt(20) else null,
                voltageVolts = if (present(2)) u32(24) / 1000.0 else null,
                currentAmps = if (present(3)) b.getShort(18) / 100.0 else null,
                batteryPercent = charge, assist = u8(15), levels = u8(16), lights = u8(17) != 0,
                tripMetres = u32(28), odometerMetres = u32(32),
                rangeRaw = if (present(5)) u16(36) else null,
                cadenceRpm = if (present(6)) u8(38) else null,
                motorCelsius = if (present(7)) b.getShort(40).toInt() else null,
                controllerCelsius = if (present(8)) b.getShort(42).toInt() else null,
                error = u32(44), sinceServiceMetres = u32(48), serviceIntervalKm = u32(52),
                imperial = u8(3) and 1 != 0,
            )
        }
    }
}

class RemoteOperationException(val status: ResponseStatus) : Exception("Remote operation failed: $status")
object ResponseCodec {
    fun payload(frame: Frame): ByteArray {
        require(frame.kind == FrameKind.RESPONSE && frame.payload.size >= 2)
        val code = (frame.payload[0].toInt() and 255) or ((frame.payload[1].toInt() and 255) shl 8)
        val status = requireNotNull(ResponseStatus.entries.find { it.id == code }) { "Unknown response status" }
        if (status != ResponseStatus.OK) throw RemoteOperationException(status)
        return frame.payload.copyOfRange(2, frame.payload.size)
    }
}
