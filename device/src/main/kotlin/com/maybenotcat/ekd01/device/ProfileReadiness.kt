package com.maybenotcat.ekd01.device

/** A transport connection cannot authorize commands for an unverified profile. */
internal class ProfileReadiness(private val expectedIdentity: String?) {
    private var verified = false
    fun transport(status: ConnectionStatus): ConnectionStatus? {
        if (status.state == ConnectionState.READY) return null
        if (verified && status.state != ConnectionState.FAILED && status.state != ConnectionState.DISCONNECTED) return null
        return status
    }
    fun verify(identity: String, claimedByAnotherProfile: Boolean): ConnectionStatus {
        require(identity.isNotBlank()) { "Display identity is missing" }
        require(expectedIdentity == null || expectedIdentity == identity) { "Connected display does not match this profile" }
        require(!claimedByAnotherProfile) { "Display already belongs to another profile" }
        verified = true
        return ConnectionStatus(ConnectionState.READY)
    }
}
