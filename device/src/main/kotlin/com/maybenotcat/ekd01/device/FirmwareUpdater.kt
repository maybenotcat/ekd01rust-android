package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FirmwareStage { EMPTY, SELECTED, WAITING, UPLOADING, VERIFYING, READY, REBOOTING, COMPLETE, FAILED }
data class FirmwareState(val stage: FirmwareStage = FirmwareStage.EMPTY,
    val buildId: String? = null, val bytes: Int = 0, val progress: UpdateProgress? = null,
    val busy: Boolean = false, val error: String? = null)

/** Bound to one profile by its caller. It never follows UI selection. */
interface UpdateConnection {
    fun ready(): Boolean
    fun buildId(): String?
    suspend fun request(opcode: Int, payload: ByteArray): ByteArray
}

class FirmwareUpdater(private val connection: UpdateConnection, private val scope: CoroutineScope) {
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
            var firstAttempt = true
            while (true) {
                waitReady()
                try { transfer(candidate, firstAttempt); break }
                catch (error: Exception) {
                    if (error is CancellationException || error is RemoteOperationException) throw error
                    delay(300) // Let a closed GATT propagate to the repository.
                    if (connection.ready()) throw error
                    firstAttempt = false
                    // BEGIN is explicitly idempotent for this owner and full manifest.
                    mutableState.value = state.value.copy(stage = FirmwareStage.WAITING)
                }
            }
        }
    }
    private suspend fun waitReady() = withTimeout(120_000) {
        while (!connection.ready()) delay(250)
    }
    private suspend fun transfer(candidate: FirmwarePackage, allowNew: Boolean) {
        val capabilities = UpdateCapabilities.decode(connection.request(Opcode.UPDATE_CAPABILITIES, byteArrayOf(0)))
        check(capabilities.available && capabilities.hardware == candidate.hardware) { "Display cannot accept this update" }
        val previous = UpdateProgress.decode(connection.request(Opcode.UPDATE_STATUS, byteArrayOf(0)))
        check(allowNew || previous.phase != UpdatePhase.IDLE) { "Staged update was cancelled or replaced; start it again explicitly" }
        if (previous.phase != UpdatePhase.IDLE) mutableState.value = state.value.copy(progress = previous)
        if (previous.phase != UpdatePhase.IDLE && !previous.matches(candidate)) {
            mutableState.value = state.value.copy(progress = previous)
            error("Another image is staged for this profile; cancel it before starting a different update")
        }
        var progress = progress(Opcode.UPDATE_BEGIN, candidate.manifest(), candidate)
        check(progress.phase != UpdatePhase.FAILED && progress.phase != UpdatePhase.ACTIVATED) { "Cancel the previous update before restarting" }
        while (progress.phase == UpdatePhase.RECEIVING && progress.received < candidate.size) {
            mutableState.value = state.value.copy(stage = FirmwareStage.UPLOADING)
            val offset = progress.received
            val payload = UpdateProgress.chunk(candidate, offset, capabilities.chunkBytes)
            val next = progress(Opcode.UPDATE_CHUNK, payload, candidate)
            check(next.received == offset + payload.size - 37) { "Unexpected transfer offset" }
            progress = next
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
        mutableState.value = state.value.copy(progress = value)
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
            try {
                val accepted = progress(Opcode.UPDATE_ACTIVATE, UpdateProgress.identify(candidate), candidate)
                check(accepted.phase == UpdatePhase.ACTIVATED)
            } catch (error: Exception) {
                if (error is CancellationException || error is RemoteOperationException) throw error
                // The marker may already be durable when the reply is lost. Do
                // not repeat activation: observe the reboot and target identity.
            }
            withTimeout(120_000) {
                while (connection.ready()) delay(100)
                while (!connection.ready()) delay(250)
                check(connection.buildId() == candidate.buildId) { "Display restarted with a different build; update may have rolled back" }
            }
            mutableState.value = state.value.copy(stage = FirmwareStage.COMPLETE)
        }
    }
    private fun launch(stage: FirmwareStage, action: suspend () -> Unit) {
        val ticket = ++generation
        mutableState.value = state.value.copy(stage = stage, busy = true, error = null)
        job = scope.launch {
            try { action() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (ticket == generation) mutableState.value = state.value.copy(stage = FirmwareStage.FAILED, error = error.message)
            }
            finally { if (ticket == generation) mutableState.value = state.value.copy(busy = false) }
        }
    }
}
