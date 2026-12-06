package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** v2 envelopes are independent of BLE MTU, Android state and backend schemas. */
object WireProtocol {
    const val VERSION = 2
    const val HEADER_BYTES = 12
    const val MAX_PAYLOAD = 2048
    const val MAX_FRAME = HEADER_BYTES + MAX_PAYLOAD
    const val FRAGMENT_HEADER = 6
    val SERVICE: UUID = UUID.fromString("7b8d0010-6f53-4ea1-9b66-734b1dd1e001")
    val REQUEST: UUID = UUID.fromString("7b8d0011-6f53-4ea1-9b66-734b1dd1e001")
    val RESPONSE: UUID = UUID.fromString("7b8d0012-6f53-4ea1-9b66-734b1dd1e001")
    val STREAM: UUID = UUID.fromString("7b8d0013-6f53-4ea1-9b66-734b1dd1e001")

    fun encode(frame: Frame): ByteArray {
        require(frame.requestId in 0..0xffff_ffffL)
        require(frame.opcode in 0..0xffff)
        require(frame.payload.size <= MAX_PAYLOAD)
        return ByteBuffer.allocate(HEADER_BYTES + frame.payload.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put(0x45.toByte()).put(0x4b.toByte()).put(VERSION.toByte()).put(frame.kind.id.toByte())
            .putInt(frame.requestId.toInt()).putShort(frame.opcode.toShort())
            .putShort(frame.payload.size.toShort()).put(frame.payload).array()
    }

    fun decode(bytes: ByteArray): Frame {
        require(bytes.size >= HEADER_BYTES) { "Truncated envelope" }
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(input.get() == 0x45.toByte() && input.get() == 0x4b.toByte()) { "Invalid magic" }
        require(input.get().toInt() == VERSION) { "Unsupported protocol" }
        val kindId = input.get().toInt()
        val kind = requireNotNull(FrameKind.entries.singleOrNull { it.id == kindId }) { "Invalid frame kind" }
        val request = input.int.toLong() and 0xffff_ffffL
        val opcode = input.short.toInt() and 0xffff
        val length = input.short.toInt() and 0xffff
        require(length <= MAX_PAYLOAD && bytes.size == HEADER_BYTES + length) { "Invalid payload size" }
        return Frame(kind, request, opcode, ByteArray(length).also(input::get))
    }

    fun fragment(frame: ByteArray, stream: Int, mtuPayload: Int): List<ByteArray> {
        require(frame.size in HEADER_BYTES..MAX_FRAME && stream in 0..0xffff)
        require(mtuPayload > FRAGMENT_HEADER)
        return frame.asList().chunked(mtuPayload - FRAGMENT_HEADER).mapIndexed { index, data ->
            ByteBuffer.allocate(FRAGMENT_HEADER + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(stream.toShort())
                .putShort((index * (mtuPayload - FRAGMENT_HEADER)).toShort())
                .putShort(frame.size.toShort()).put(data.toByteArray()).array()
        }
    }
}

enum class FrameKind(val id: Int) { REQUEST(0), RESPONSE(1), EVENT(2) }
data class Frame(val kind: FrameKind, val requestId: Long, val opcode: Int, val payload: ByteArray)

object Opcode {
    const val IDENTITY = 1
    const val TELEMETRY = 2
    const val SETTINGS_READ = 3
    const val SETTINGS_WRITE = 4
    const val CONTROLS = 5
    const val BATTERY = 6
    const val DIAGNOSTICS = 7
    const val MOTOR_READ = 8
    const val MOTOR_WRITE = 9
    const val ACTION = 10
    const val BONDS = 11
    const val UPDATE_CAPABILITIES = 0x100
    const val UPDATE_BEGIN = 0x101
    const val UPDATE_CHUNK = 0x102
    const val UPDATE_STATUS = 0x103
    const val UPDATE_FINISH = 0x104
    const val UPDATE_ACTIVATE = 0x105
    const val UPDATE_CANCEL = 0x106
}

enum class ResponseStatus(val id: Int) {
    OK(0), UNSUPPORTED(1), INVALID(2), BUSY(3), CONFLICT(4), OFFLINE(5),
    TIMEOUT(6), STORAGE(7), INTEGRITY(8), UNAUTHORIZED(9), PENDING(10)
}
enum class UpdateTarget(val id: Int) { DISPLAY_APPLICATION(0), MOTOR(1) }

/** One instance per connection. Never reuse partial messages after disconnect. */
class Reassembler {
    private val bytes = ByteArray(WireProtocol.MAX_FRAME)
    private var stream: Int? = null
    private var total = 0
    private var received = 0

    fun reset() {
        bytes.fill(0)
        stream = null
        total = 0
        received = 0
    }

    fun push(packet: ByteArray): ByteArray? {
        require(packet.size > WireProtocol.FRAGMENT_HEADER) { "Truncated fragment" }
        val input = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        val incomingStream = input.short.toInt() and 0xffff
        val offset = input.short.toInt() and 0xffff
        val incomingTotal = input.short.toInt() and 0xffff
        val count = input.remaining()
        require(incomingTotal in WireProtocol.HEADER_BYTES..WireProtocol.MAX_FRAME)
        require(offset <= incomingTotal && count <= incomingTotal - offset)
        if (stream == null || (received == total && stream != incomingStream)) {
            require(offset == 0) { "Missing first fragment" }
            stream = incomingStream
            total = incomingTotal
            received = 0
        }
        require(stream == incomingStream && total == incomingTotal) { "Different stream" }
        val end = offset + count
        if (offset < received) {
            require(end <= received) { "Overlapping fragment" }
            for (index in offset until end) require(bytes[index] == input.get()) { "Conflicting retransmission" }
        } else {
            require(offset == received) { "Fragment gap" }
            input.get(bytes, offset, count)
            received = end
        }
        return if (received == total) bytes.copyOf(total) else null
    }
}
