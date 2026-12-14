package com.maybenotcat.ekd01

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

@SuppressLint("MissingPermission")
internal fun forgetSystemBond(
    context: Context,
    address: String,
    forgotten: () -> Unit,
    failed: () -> Unit,
) {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    if (adapter?.isEnabled != true) {
        failed()
        return
    }
    val device = adapter.getRemoteDevice(address)
    if (device.bondState == BluetoothDevice.BOND_NONE) {
        forgotten()
        return
    }
    val manager = context.getSystemService(CompanionDeviceManager::class.java)
    if (Build.VERSION.SDK_INT < 36 || manager == null) {
        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        return
    }
    val existing = manager.myAssociations.firstOrNull {
        it.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
    }
    if (existing == null || !runCatching { manager.removeBond(existing.id) }.getOrDefault(false)) {
        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }
}
