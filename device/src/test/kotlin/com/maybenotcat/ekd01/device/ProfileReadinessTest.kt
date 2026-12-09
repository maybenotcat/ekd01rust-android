package com.maybenotcat.ekd01.device

import org.junit.Assert.*
import org.junit.Test

class ProfileReadinessTest {
    @Test fun disconnectDuringIdentityLookupCannotResurrectTheSession() {
        val gate = ProfileReadiness("display")
        val lost = ConnectionStatus(ConnectionState.DISCONNECTED, "Link lost")
        assertEquals(lost, gate.transport(lost))
        assertNull(gate.transport(ConnectionStatus(ConnectionState.DISCOVERING)))
        assertThrows(IllegalStateException::class.java) { gate.verify("display", false) }
        assertEquals(ConnectionState.READY, ProfileReadiness("display").verify("display", false).state)
    }
    @Test fun transactionalProfileValidationRejectsDuplicateAddressesAndIdentities() {
        val a = DisplayProfile(ProfileId("a"), "A", "00:01:02:03:04:05", stableIdentity = "stable-a")
        val b = DisplayProfile(ProfileId("b"), "B", "00:01:02:03:04:06", stableIdentity = "stable-b")
        validateProfileIdentities(listOf(a, b))
        assertThrows(IllegalArgumentException::class.java) { validateProfileIdentities(listOf(a, b.copy(address = a.address))) }
        assertThrows(IllegalArgumentException::class.java) { validateProfileIdentities(listOf(a, b.copy(stableIdentity = a.stableIdentity))) }
    }
    @Test fun transportReadyCannotPublishProfileReadyAndLateCallbacksCannotRegressIt() {
        val gate = ProfileReadiness("a")
        assertNull(gate.transport(ConnectionStatus(ConnectionState.READY)))
        assertEquals(ConnectionState.DISCOVERING, gate.transport(ConnectionStatus(ConnectionState.DISCOVERING))!!.state)
        assertEquals(ConnectionState.READY, gate.verify("a", false).state)
        assertNull(gate.transport(ConnectionStatus(ConnectionState.PAIRING)))
        assertEquals(ConnectionState.DISCONNECTED, gate.transport(ConnectionStatus(ConnectionState.DISCONNECTED))!!.state)
    }
    @Test fun wrongOrDuplicateIdentityNeverBecomesReady() {
        val gate = ProfileReadiness("a")
        assertThrows(IllegalArgumentException::class.java) { gate.verify("b", false) }
        assertThrows(IllegalArgumentException::class.java) { gate.verify("a", true) }
        assertNull(gate.transport(ConnectionStatus(ConnectionState.READY)))
    }
}
