package com.maybenotcat.ekd01.device

/** A transport connection cannot authorize commands for an unverified profile. */
internal class ProfileReadiness(private val expectedIdentity: String?) {
    private var verified = false
    private var ended = false
    fun transport(status: ConnectionStatus): ConnectionStatus? {
        if (ended) return null
        if (status.state == ConnectionState.FAILED || status.state == ConnectionState.DISCONNECTED) {
            ended = true
            return status
        }
        if (status.state == ConnectionState.READY) return null
        if (verified) return null
        return status
    }
    fun verify(identity: String, claimedByAnotherProfile: Boolean): ConnectionStatus {
        check(!ended) { "Display disconnected during identity verification" }
        require(identity.isNotBlank()) { "Display identity is missing" }
        require(expectedIdentity == null || expectedIdentity == identity) { "Connected display does not match this profile" }
        require(!claimedByAnotherProfile) { "Display already belongs to another profile" }
        verified = true
        return ConnectionStatus(ConnectionState.READY)
    }
}
