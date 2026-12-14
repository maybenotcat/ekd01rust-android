package com.maybenotcat.ekd01

import android.app.Application
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.maybenotcat.ekd01.device.DeviceRepository
import com.maybenotcat.ekd01.device.ProfileStore
import com.maybenotcat.ekd01.device.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class Ekd01Application : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val profiles by lazy { ProfileStore(this) }
    val devices by lazy { DeviceRepository(this, profiles, applicationScope) }
    private val updates = mutableMapOf<ProfileId, FirmwareUpdater>()
    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON) {
                        reconcileForgottenBonds()
                    }
                } else if (intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1) == BluetoothDevice.BOND_BONDED &&
                    intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) == BluetoothDevice.BOND_NONE
                ) {
                    @Suppress("DEPRECATION")
                    val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    device?.let { reconcileForgottenBonds(it.address) }
                }
            }
        }, filter, ContextCompat.RECEIVER_EXPORTED)
        reconcileForgottenBonds()
    }

    @SuppressLint("MissingPermission")
    private fun reconcileForgottenBonds(changedAddress: String? = null) {
        applicationScope.launch {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return@launch
            for (profile in profiles.profiles.first()) {
                if (changedAddress == null && profile.stableIdentity == null) continue
                if (changedAddress != null && !profile.address.equals(changedAddress, ignoreCase = true)) continue
                val forgotten = try {
                    adapter.isEnabled && adapter.getRemoteDevice(profile.address).bondState == BluetoothDevice.BOND_NONE
                } catch (_: SecurityException) {
                    false
                }
                if (!forgotten) continue
                forgetUpdater(profile.id)
                profiles.remove(profile.id)
                if (Build.VERSION.SDK_INT >= 36) runCatching {
                    val manager = getSystemService(CompanionDeviceManager::class.java)
                    manager?.myAssociations?.filter {
                        it.deviceMacAddress?.toString()?.equals(profile.address, ignoreCase = true) == true
                    }?.forEach { manager.disassociate(it.id) }
                }
            }
        }
    }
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
