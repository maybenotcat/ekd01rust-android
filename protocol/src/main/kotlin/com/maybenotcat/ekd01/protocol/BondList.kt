package com.maybenotcat.ekd01.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class BondIdentity(val kind: Int, val address: List<Int>) {
    init { require(kind in 0..1 && address.size == 6 && address.all { it in 0..255 }) }
    val displayAddress: String get() = address.reversed().joinToString(":") { "%02X".format(it) }
}
data class BondList(val generation: Long, val clients: List<BondIdentity>) {
    fun revoke(client: BondIdentity): ByteArray {
        require(client in clients)
        return ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(1.toByte())
            .putInt(generation.toInt()).put(client.kind.toByte())
            .put(client.address.map { it.toByte() }.toByteArray()).array()
    }
    companion object {
        fun decode(payload: ByteArray): BondList {
            require(payload.size >= 5)
            val count = payload[4].toInt() and 255
            require(count <= 10 && payload.size == 5 + count * 7)
            val generation = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffff_ffffL
            val clients = (0 until count).map { index ->
                val offset = 5 + index * 7
                BondIdentity(payload[offset].toInt() and 255, (1..6).map { payload[offset + it].toInt() and 255 })
            }
            require(clients.distinct().size == clients.size)
            return BondList(generation, clients)
        }
    }
}
