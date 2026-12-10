package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FirmwareStage { EMPTY, SELECTED, WAITING, UPLOADING, EXPANDING, VERIFYING, READY, REBOOTING, COMPLETE, FAILED }
data class FirmwareState(val stage: FirmwareStage = FirmwareStage.EMPTY,
    val buildId: String? = null, val bytes: Int = 0, val progress: UpdateProgress? = null,
    val busy: Boolean = false, val error: String? = null,
    val bytesPerSecond: Long = 0, val remainingSeconds: Long? = null)

/** Bound to one profile by its caller. It never follows UI selection. */
interface UpdateConnection {
    fun ready(): Boolean
    fun buildId(): String?
    fun sessionGeneration(): Long
    suspend fun request(opcode: Int, payload: ByteArray): ByteArray
    fun bulk(active: Boolean) {}
    suspend fun stream(token: Long, offset: Int, bytes: ByteArray, packets: Int): Int = error("OTA streaming unavailable")
}

class FirmwareUpdater(private val connection: UpdateConnection, private val scope: CoroutineScope,
    private val compressionDispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val mutableState = MutableStateFlow(FirmwareState())
    val state = mutableState.asStateFlow()
    private var file: FirmwarePackage? = null
    private var job: Job? = null
    private var generation = 0L
    /** Forgetting a phone profile stops its local work, not the display's journal. */
    fun detach() {
        generation++
        job?.cancel(); job = null
        file = null
        mutableState.value = FirmwareState()
    }

    fun select(candidate: FirmwarePackage) {
        check(!state.value.busy)
        file = candidate
        mutableState.value = FirmwareState(FirmwareStage.SELECTED, candidate.buildId, candidate.size)
    }
    fun fileError(error: String?) {
        if (!state.value.busy) mutableState.value = state.value.copy(error = error)
    }
    fun upload() {
        val candidate = file ?: return
        if (state.value.busy) return
        launch(FirmwareStage.WAITING) {
            var began = false
            while (true) {
                waitReady()
                val session = connection.sessionGeneration()
                try {
                    connection.bulk(true)
                    transfer(candidate, !began) { began = true }
                    break
                }
                catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (error is RemoteOperationException) throw error
                    delay(300) // Let a closed GATT propagate to the repository.
                    if (connection.ready() && connection.sessionGeneration() == session) throw error
                    // BEGIN is explicitly idempotent for this owner and full manifest.
                    mutableState.value = state.value.copy(stage = FirmwareStage.WAITING, error = error.message ?: error.javaClass.simpleName)
                }
                finally { connection.bulk(false) }
            }
        }
    }
    private suspend fun waitReady() = withTimeout(120_000) {
        while (!connection.ready()) delay(250)
    }
    private suspend fun transfer(selected: FirmwarePackage, allowNew: Boolean, onBegin: () -> Unit) {
        val encoded = try { connection.request(Opcode.UPDATE_CAPABILITIES, byteArrayOf(0, 2)) }
        catch (error: RemoteOperationException) {
            if (error.status != ResponseStatus.UNSUPPORTED) throw error
            connection.request(Opcode.UPDATE_CAPABILITIES, byteArrayOf(0))
        }
        val capabilities = UpdateCapabilities.decode(encoded)
        val candidate = withContext(compressionDispatcher) { if (capabilities.gzipStream) selected.gzip() else selected.uncompressed() }
        mutableState.value = state.value.copy(bytes = candidate.size, bytesPerSecond = 0, remainingSeconds = null)
        check(capabilities.available && capabilities.hardware == candidate.hardware) { "Display cannot accept this update" }
        val previous = UpdateProgress.decode(connection.request(Opcode.UPDATE_STATUS, byteArrayOf(0)))
        check(allowNew || previous.phase != UpdatePhase.IDLE) { "Staged update was cancelled or replaced; start it again explicitly" }
        if (previous.phase != UpdatePhase.IDLE) mutableState.value = state.value.copy(progress = previous)
        if (previous.phase != UpdatePhase.IDLE && !previous.matches(candidate)) {
            mutableState.value = state.value.copy(progress = previous)
            error("Another image is staged for this profile; cancel it before starting a different update")
        }
        var progress = progress(Opcode.UPDATE_BEGIN, candidate.manifest(), candidate)
        onBegin()
        check(progress.phase != UpdatePhase.FAILED && progress.phase != UpdatePhase.ACTIVATED) { "Cancel the previous update before restarting" }
        var noProgress = 0
        var sampleTime = System.nanoTime()
        var sampleBytes = progress.received
        while (progress.phase == UpdatePhase.RECEIVING && progress.received < candidate.size) {
            mutableState.value = state.value.copy(stage = FirmwareStage.UPLOADING)
            val offset = progress.received
            val next = if (capabilities.gzipStream) {
                check(progress.token != 0L && progress.windowPackets in 1..capabilities.windowPackets)
                val data = candidate.streamChunk(offset, 236 * progress.windowPackets)
                val sent = connection.stream(progress.token, offset, data, progress.windowPackets)
                check(sent in 1..data.size)
                val ack = progress(Opcode.UPDATE_STATUS, byteArrayOf(0), candidate)
                check(ack.received in offset..offset + sent) { "Invalid stream acknowledgement" }
                ack
            } else {
                val payload = UpdateProgress.chunk(candidate, offset, capabilities.chunkBytes)
                progress(Opcode.UPDATE_CHUNK, payload, candidate).also {
                    check(it.received == offset + payload.size - 37) { "Unexpected transfer offset" }
                }
            }
            noProgress = if (next.received == offset) noProgress + 1 else 0
            check(noProgress <= 3) { "OTA stream made no progress" }
            progress = next
            val now = System.nanoTime()
            if (now - sampleTime >= 500_000_000L && next.received > sampleBytes) {
                val rate = (next.received - sampleBytes) * 1_000_000_000L / (now - sampleTime)
                mutableState.value = state.value.copy(bytesPerSecond = rate,
                    remainingSeconds = if (rate > 0) (candidate.size - next.received + rate - 1) / rate else null)
                sampleTime = now; sampleBytes = next.received
            }
        }
        if (progress.phase != UpdatePhase.READY) {
            mutableState.value = state.value.copy(stage = FirmwareStage.VERIFYING)
            progress = progress(Opcode.UPDATE_FINISH, UpdateProgress.identify(candidate), candidate)
            withTimeout(180_000) {
                while (progress.phase == UpdatePhase.VERIFYING) {
                    delay(300)
                    progress = progress(Opcode.UPDATE_STATUS, byteArrayOf(0), candidate)
                }
            }
        }
        check(progress.phase == UpdatePhase.READY) { "Firmware verification failed: ${progress.error}" }
        mutableState.value = state.value.copy(stage = FirmwareStage.READY)
    }
    private suspend fun progress(opcode: Int, payload: ByteArray, file: FirmwarePackage): UpdateProgress {
        val value = UpdateProgress.decode(connection.request(opcode, payload))
        check(value.matches(file)) { "Update identity changed" }
        mutableState.value = state.value.copy(progress = value, error = null)
        if (value.phase == UpdatePhase.VERIFYING) mutableState.value = state.value.copy(
            stage = if (value.processing == 1) FirmwareStage.EXPANDING else FirmwareStage.VERIFYING,
            remainingSeconds = null)
        return value
    }
    fun cancel() {
        val candidate = file ?: return
        if (state.value.stage == FirmwareStage.REBOOTING) return
        val identity = state.value.progress?.takeIf { it.phase != UpdatePhase.IDLE }?.let { byteArrayOf(0) + it.hash }
            ?: UpdateProgress.identify(candidate)
        val preceding = job
        preceding?.cancel()
        launch(FirmwareStage.WAITING) {
            preceding?.join()
            waitReady()
            val reply = UpdateProgress.decode(connection.request(Opcode.UPDATE_CANCEL, identity))
            check(reply.phase == UpdatePhase.IDLE)
            mutableState.value = FirmwareState(FirmwareStage.SELECTED, candidate.buildId, candidate.size)
        }
    }
    fun activate() {
        val candidate = file ?: return
        if (state.value.busy || state.value.stage != FirmwareStage.READY) return
        launch(FirmwareStage.REBOOTING) {
            waitReady()
            val before = connection.sessionGeneration()
            val previousBuild = connection.buildId()
            try {
                val accepted = progress(Opcode.UPDATE_ACTIVATE, UpdateProgress.identify(candidate), candidate)
                check(accepted.phase == UpdatePhase.ACTIVATED)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error is RemoteOperationException) throw error
                // The marker may already be durable when the reply is lost. Do
                // not repeat activation: observe the reboot and target identity.
            }
            withTimeout(120_000) {
                while (!connection.ready() || connection.sessionGeneration() == before) delay(250)
                check(connection.buildId() == candidate.buildId) { "Display restarted with a different build; update may have rolled back" }
                while (true) {
                    val confirmed = try {
                        val receipt = connection.request(Opcode.UPDATE_STATUS, UpdateProgress.identify(candidate))
                        require(receipt.size == 1 && receipt[0].toInt() in 0..1)
                        receipt[0].toInt() == 1
                    } catch (error: RemoteOperationException) {
                        when (error.status) {
                            ResponseStatus.BUSY -> false
                            ResponseStatus.INVALID, ResponseStatus.UNSUPPORTED -> {
                                // Older firmware can prove a different build booted and released its rollback slot.
                                check(previousBuild != candidate.buildId) { "This firmware cannot confirm a same-build reinstall" }
                                val caps = UpdateCapabilities.decode(connection.request(Opcode.UPDATE_CAPABILITIES, byteArrayOf(0)))
                                caps.available && UpdateProgress.decode(connection.request(Opcode.UPDATE_STATUS, byteArrayOf(0))).phase == UpdatePhase.IDLE
                            }
                            else -> throw error
                        }
                    }
                    if (confirmed) break
                    delay(500)
                }
            }
            mutableState.value = state.value.copy(stage = FirmwareStage.COMPLETE)
        }
    }
    private fun launch(stage: FirmwareStage, action: suspend () -> Unit) {
        val ticket = ++generation
        mutableState.value = state.value.copy(stage = stage, busy = true, error = null)
        job = scope.launch {
            try { action() }
            catch (error: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                if (ticket == generation) mutableState.value = state.value.copy(stage = FirmwareStage.FAILED, error = error.message)
            }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (ticket == generation) mutableState.value = state.value.copy(stage = FirmwareStage.FAILED, error = error.message)
            }
            finally { if (ticket == generation) mutableState.value = state.value.copy(busy = false) }
        }
    }
}
