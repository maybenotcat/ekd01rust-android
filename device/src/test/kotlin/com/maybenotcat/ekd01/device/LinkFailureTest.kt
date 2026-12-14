package com.maybenotcat.ekd01.device

import org.junit.Assert.*
import org.junit.Test

class LinkFailureTest {
    @Test fun disconnectSurvivesPairingClosureAndRepositoryCleanup() {
        val failure = LinkFailure()
        assertEquals("GATT 5", failure.record("GATT 5"))
        assertEquals("GATT 5", failure.record("Pairing closed"))
        assertEquals("GATT 5", failure.reason("Device disconnected"))
    }

    @Test fun nextAttemptDoesNotInheritAnEarlierFailure() {
        val first = LinkFailure()
        first.record("GATT 5")
        val next = LinkFailure()
        assertNull(next.reason(null))
        assertEquals("Timeout", next.reason("Timeout"))
    }
}
