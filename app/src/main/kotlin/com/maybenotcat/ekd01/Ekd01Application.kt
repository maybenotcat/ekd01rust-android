package com.maybenotcat.ekd01

import android.app.Application
import com.maybenotcat.ekd01.device.DeviceRepository
import com.maybenotcat.ekd01.device.ProfileStore
import com.maybenotcat.ekd01.device.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class Ekd01Application : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val profiles by lazy { ProfileStore(this) }
    val devices by lazy { DeviceRepository(this, profiles, applicationScope) }
    private val updates = mutableMapOf<ProfileId, FirmwareUpdater>()
    fun forgetUpdater(id: ProfileId) { updates.remove(id)?.detach() }
    fun updater(id: ProfileId): FirmwareUpdater = updates.getOrPut(id) {
        FirmwareUpdater(object : UpdateConnection {
            override fun ready() = devices.snapshots.value[id]?.connection?.state == ConnectionState.READY
            override fun buildId() = devices.snapshots.value[id]?.buildId
            override fun sessionGeneration() = devices.snapshots.value[id]?.sessionGeneration ?: 0L
            override suspend fun request(opcode: Int, payload: ByteArray) = devices.request(id, opcode, payload)
            override fun bulk(active: Boolean) = devices.bulk(id, active)
            override suspend fun stream(token: Long, offset: Int, bytes: ByteArray, packets: Int) =
                devices.stream(id, token, offset, bytes, packets)
        }, applicationScope)
    }
}
