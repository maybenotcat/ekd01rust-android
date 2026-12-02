package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class BondListTest {
    @Test fun listAndRevocationUseIdentityNotMutableRowIndex() {
        val list = BondList.decode(byteArrayOf(4, 3, 2, 1, 1, 0, 1, 2, 3, 4, 5, 6))
        assertEquals("06:05:04:03:02:01", list.clients.single().displayAddress)
        assertArrayEquals(byteArrayOf(1, 4, 3, 2, 1, 0, 1, 2, 3, 4, 5, 6), list.revoke(list.clients.single()))
        assertThrows(IllegalArgumentException::class.java) { BondList.decode(byteArrayOf(0, 0, 0, 0, 11)) }
        assertThrows(IllegalArgumentException::class.java) { list.revoke(BondIdentity(1, List(6) { 0 })) }
    }
}
