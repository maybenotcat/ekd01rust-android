package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.Frame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.UUID

@JvmInline value class ProfileId(val value: String) {
    companion object { fun create() = ProfileId(UUID.randomUUID().toString()) }
}
enum class ConnectionState { DISCONNECTED, CONNECTING, PAIRING, DISCOVERING, READY, FAILED }
data class ConnectionStatus(val state: ConnectionState, val reason: String? = null)

/** Device-specific transport. Implementations never select another profile. */
interface DisplayTransport {
    suspend fun send(frame: Frame)
    suspend fun stream(token: Long, offset: Int, bytes: ByteArray, packets: Int): Int = error("OTA streaming unavailable")
    fun bulk(active: Boolean) {}
    fun close()
}

/** Request IDs and pending replies are scoped to one device, never to the UI tab. */
class DisplaySession(
    val profile: ProfileId,
    private val transport: DisplayTransport,
    parentScope: CoroutineScope,
) {
    val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    private val requests = Mutex()
    private val pending = mutableMapOf<Long, CompletableDeferred<Frame>>()
    private var nextRequest = 1L
    private var closed = false
    private val mutableStatus = MutableStateFlow(ConnectionStatus(ConnectionState.DISCONNECTED))
    val status: StateFlow<ConnectionStatus> = mutableStatus.asStateFlow()

    fun setStatus(status: ConnectionStatus) { mutableStatus.value = status }
    fun bulk(active: Boolean) = transport.bulk(active)
    suspend fun stream(token: Long, offset: Int, bytes: ByteArray, packets: Int): Int =
        transport.stream(token, offset, bytes, packets)

    suspend fun request(opcode: Int, payload: ByteArray, timeoutMillis: Long = 15_000): Frame {
        val result = CompletableDeferred<Frame>()
        val id = requests.withLock {
            check(!closed) { "Display session is closed" }
            check(nextRequest <= 0xffff_ffffL) { "Request IDs exhausted; reconnect this display" }
            var candidate = nextRequest
            while (pending.containsKey(candidate)) candidate = if (candidate == 0xffff_ffffL) 1 else candidate + 1
            nextRequest = candidate + 1
            pending[candidate] = result
            candidate
        }
        return try {
            withTimeout(timeoutMillis) {
                transport.send(Frame(com.maybenotcat.ekd01.protocol.FrameKind.REQUEST, id, opcode, payload.copyOf()))
                val response = result.await()
                require(response.opcode == opcode) { "Response operation mismatch" }
                response
            }
        } finally { requests.withLock { pending.remove(id) } }
    }

    suspend fun receive(frame: Frame) {
        if (frame.kind != com.maybenotcat.ekd01.protocol.FrameKind.RESPONSE) return
        requests.withLock { pending[frame.requestId]?.complete(frame) }
    }

    suspend fun disconnect(reason: String? = null) {
        requests.withLock {
            closed = true
            pending.values.forEach { it.cancel(CancellationException("Device disconnected")) }
            pending.clear()
        }
        transport.close()
        mutableStatus.value = ConnectionStatus(ConnectionState.DISCONNECTED, reason)
        scope.cancel()
    }
}

/** Selection changes presentation only; existing sessions retain their owners. */
class SessionRegistry {
    private val sessions = linkedMapOf<ProfileId, DisplaySession>()
    private val mutableSelected = MutableStateFlow<ProfileId?>(null)
    val selected: StateFlow<ProfileId?> = mutableSelected.asStateFlow()
    @Synchronized fun attach(session: DisplaySession) {
        check(session.profile !in sessions) { "Profile already has a session" }
        sessions[session.profile] = session
        if (mutableSelected.value == null) mutableSelected.value = session.profile
    }
    @Synchronized fun select(profile: ProfileId) {
        require(profile in sessions)
        mutableSelected.value = profile
    }
    @Synchronized fun get(profile: ProfileId): DisplaySession? = sessions[profile]
    @Synchronized fun all(): List<DisplaySession> = sessions.values.toList()
    @Synchronized fun detach(profile: ProfileId): DisplaySession? {
        val removed = sessions.remove(profile)
        if (mutableSelected.value == profile) mutableSelected.value = sessions.keys.firstOrNull()
        return removed
    }
}
