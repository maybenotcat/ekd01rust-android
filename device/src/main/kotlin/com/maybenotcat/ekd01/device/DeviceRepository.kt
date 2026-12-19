package com.maybenotcat.ekd01.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.SystemClock
import com.maybenotcat.ekd01.protocol.DisplaySettings
import com.maybenotcat.ekd01.protocol.Opcode
import com.maybenotcat.ekd01.protocol.ResponseCodec
import com.maybenotcat.ekd01.protocol.RemoteOperationException
import com.maybenotcat.ekd01.protocol.ResponseStatus
import com.maybenotcat.ekd01.protocol.Telemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class DeviceSnapshot(
    val connection: ConnectionStatus = ConnectionStatus(ConnectionState.DISCONNECTED),
    val telemetry: Telemetry? = null,
    val receivedMillis: Long = 0,
    val buildId: String? = null,
    val commitId: String? = null,
    val modifiedBuild: Boolean = false,
    val hardware: String? = null,
    val motorProtocol: Int? = null,
    val capabilities: Set<String> = emptySet(),
    val sessionGeneration: Long = 0,
) {
    fun fresh(now: Long): Boolean = connection.state == ConnectionState.READY && now - receivedMillis in 0..3000
}

/** The service starts connection ownership; UI selection never selects a transport. */
@SuppressLint("MissingPermission")
class DeviceRepository(
    context: Context,
    val profiles: ProfileStore,
    private val scope: CoroutineScope,
) {
    private val context = context.applicationContext
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val registry = SessionRegistry()
    private val connections = mutableMapOf<ProfileId, Job>()
    private val retries = mutableMapOf<ProfileId, Channel<Unit>>()
    private val bleDispatcher = Dispatchers.IO.limitedParallelism(1)
    fun retryNow(id: ProfileId) {
        if (snapshots.value[id]?.connection?.state != ConnectionState.READY) {
            retries.getOrPut(id) { Channel(Channel.CONFLATED) }.trySend(Unit)
        }
    }
    private var profileMonitor: Job? = null
    private val mutableSnapshots = MutableStateFlow<Map<ProfileId, DeviceSnapshot>>(emptyMap())
    val snapshots = mutableSnapshots.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private val bulkProfiles = MutableStateFlow<Set<ProfileId>>(emptySet())
    fun bulk(id: ProfileId, active: Boolean) {
        bulkProfiles.update { if (active) it + id else it - id }
        registry.get(id)?.bulk(active)
    }
    suspend fun stream(id: ProfileId, token: Long, offset: Int, bytes: ByteArray, packets: Int): Int =
        withContext(bleDispatcher) { requireNotNull(registry.get(id)).stream(token, offset, bytes, packets) }

    fun start() {
        if (profileMonitor != null) return
        profileMonitor = scope.launch {
            profiles.profiles.catch { mutableError.value = it.message }.collect { entries ->
                val wanted = entries.filter { it.reconnect }.map { it.id }.toSet()
                for (id in connections.keys.toList().filterNot { it in wanted }) {
                    connections.remove(id)?.cancelAndJoin()
                    retries.remove(id)?.close()
                }
                for (profile in entries.filter { it.reconnect }) {
                    if (connections[profile.id]?.isActive != true) {
                        val retry = retries.getOrPut(profile.id) { Channel(Channel.CONFLATED) }
                        connections[profile.id] = scope.launch(bleDispatcher) { maintain(profile.id, retry) }
                    }
                }
            }
        }
    }
    fun stop() {
        profileMonitor?.cancel(); profileMonitor = null
        connections.values.forEach { it.cancel() }; connections.clear()
        retries.values.forEach { it.close() }; retries.clear()
    }
    suspend fun disconnect(id: ProfileId) { profiles.update(id) { it.copy(reconnect = false) } }
    suspend fun request(id: ProfileId, opcode: Int, payload: ByteArray = byteArrayOf()): ByteArray = withContext(bleDispatcher) {
        val session = requireNotNull(registry.get(id)) { "Display is disconnected" }
        check(session.status.value.state == ConnectionState.READY) { "Display is not ready" }
        ResponseCodec.payload(session.request(opcode, payload))
    }
    private fun update(id: ProfileId, block: (DeviceSnapshot) -> DeviceSnapshot) {
        mutableSnapshots.update { old -> old + (id to block(old[id] ?: DeviceSnapshot())) }
    }
    private suspend fun maintain(id: ProfileId, retrySignal: Channel<Unit>) {
        var retry = 2000L
        var manualRetry = false
        while (currentCoroutineContext().isActive) {
            val profile = profiles.profiles.first().firstOrNull { it.id == id && it.reconnect } ?: return
            var session: DisplaySession? = null
            val failure = LinkFailure()
            try {
                val adapter = requireNotNull(manager?.adapter) { "Bluetooth LE unavailable" }
                check(adapter.isEnabled) { "Bluetooth is disabled" }
                val readiness = ProfileReadiness(profile.stableIdentity)
                lateinit var ownedSession: DisplaySession
                val linkScope = CoroutineScope(currentCoroutineContext())
                val transport = AndroidGattTransport(context, adapter.getRemoteDevice(profile.address), linkScope,
                    failure = failure, onFrame = { ownedSession.receive(it) },
                    onStatus = { status ->
                        linkScope.launch {
                            if (registry.get(id) !== ownedSession) return@launch
                            val accepted = readiness.transport(status) ?: return@launch
                            ownedSession.setStatus(accepted)
                            update(id) { it.copy(connection = accepted) }
                            if (status.state == ConnectionState.DISCONNECTED || status.state == ConnectionState.FAILED) {
                                ownedSession.disconnect(status.reason)
                            }
                        }
                    })
                ownedSession = DisplaySession(id, transport, scope)
                session = ownedSession
                registry.attach(ownedSession)
                transport.connect {
                    val requested = retrySignal.tryReceive().isSuccess || manualRetry
                    manualRetry = false
                    requested
                }
                val identity = JSONObject(ResponseCodec.payload(ownedSession.request(Opcode.IDENTITY, byteArrayOf())).decodeToString())
                require(identity.getInt("protocol") == 2)
                val stable = identity.getString("id")
                val claimed = profiles.profiles.first().any { it.id != id && it.stableIdentity == stable }
                require(!claimed && stable.isNotBlank())
                if (profile.stableIdentity == null) profiles.update(id) { it.copy(stableIdentity = stable) }
                val caps = identity.getJSONArray("capabilities")
                val capabilities = (0 until caps.length()).map { caps.getString(it) }.toSet()
                val ready = readiness.verify(stable, claimed)
                ownedSession.setStatus(ready)
                update(id) { it.copy(connection = ready, sessionGeneration = it.sessionGeneration + 1, buildId = identity.getString("build"), commitId = identity.optString("commit").takeIf { value -> value.isNotBlank() }, modifiedBuild = identity.optBoolean("modified"), hardware = identity.getString("hardware"), motorProtocol = identity.getInt("motor"),
                    capabilities = capabilities) }
                retry = 2000
                retrySignal.tryReceive()
                ownedSession.bulk(id in bulkProfiles.value)
                var clockAttempts = if ("clock-seconds" in capabilities) 3 else 0
                while (currentCoroutineContext().isActive && ownedSession.status.value.state == ConnectionState.READY) {
                    if (id in bulkProfiles.value) { delay(250); continue }
                    if (clockAttempts > 0) {
                        clockAttempts--
                        try {
                            val settings = DisplaySettings.decode(ResponseCodec.payload(
                                ownedSession.request(Opcode.SETTINGS_READ, byteArrayOf())))
                            val command = settings.setClock(java.time.LocalTime.now())
                            ResponseCodec.payload(ownedSession.request(Opcode.ACTION, command))
                            clockAttempts = 0
                        } catch (error: RemoteOperationException) {
                            if (error.status != ResponseStatus.BUSY && error.status != ResponseStatus.CONFLICT) {
                                clockAttempts = 0
                            }
                        }
                    }
                    try {
                        val telemetry = Telemetry.decode(ResponseCodec.payload(ownedSession.request(Opcode.TELEMETRY, byteArrayOf())))
                        update(id) { it.copy(telemetry = telemetry, receivedMillis = SystemClock.elapsedRealtime()) }
                    } catch (error: RemoteOperationException) {
                        if (error.status != ResponseStatus.BUSY) throw error
                    }
                    delay(250)
                }
            } catch (error: Exception) {
                if (error is CancellationException && !currentCoroutineContext().isActive) throw error
                update(id) { it.copy(connection = ConnectionStatus(ConnectionState.FAILED, failure.reason(error.message))) }
            } finally {
                withContext(NonCancellable) {
                    if (session != null && registry.get(id) === session) {
                        registry.detach(id)
                        update(id) { it.copy(connection = ConnectionStatus(ConnectionState.DISCONNECTED, it.connection.reason)) }
                    }
                    session?.disconnect()
                }
            }
            val signal = withTimeoutOrNull(retry) { retrySignal.receiveCatching() }
            if (signal?.isClosed == true) return
            manualRetry = signal?.isSuccess == true
            retry = (retry * 2).coerceAtMost(30_000)
        }
    }
}
