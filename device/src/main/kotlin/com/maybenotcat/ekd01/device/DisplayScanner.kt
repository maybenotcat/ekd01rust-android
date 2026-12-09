package com.maybenotcat.ekd01.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.location.LocationManager
import android.os.Build
import com.maybenotcat.ekd01.protocol.WireProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoveredDisplay(val address: String, val name: String, val rssi: Int)

@SuppressLint("MissingPermission")
class DisplayScanner(private val context: Context, private val scope: CoroutineScope) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val mutableDevices = MutableStateFlow<List<DiscoveredDisplay>>(emptyList())
    val devices = mutableDevices.asStateFlow()
    private val mutableScanning = MutableStateFlow(false)
    val scanning = mutableScanning.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private var timeout: Job? = null
    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!mutableScanning.value) return
            val name = result.scanRecord?.deviceName ?: result.device.name ?: ""
            val appService = result.scanRecord?.serviceUuids?.any { it.uuid == WireProtocol.SERVICE } == true
            if (!appService && !name.startsWith("EKD01")) return
            val display = DiscoveredDisplay(result.device.address, name.ifBlank { "EKD01" }, result.rssi)
            // The picker shows names and addresses. RSSI noise must not move a
            // row under the user's finger or recompose the dashboard.
            mutableDevices.update { entries ->
                val index = entries.indexOfFirst { it.address == display.address }
                when {
                    index < 0 -> entries + display
                    entries[index].name == display.name -> entries
                    else -> entries.toMutableList().apply { set(index, display) }
                }
            }
        }
        override fun onScanFailed(errorCode: Int) {
            mutableError.value = "BLE scan failed ($errorCode)"
            mutableScanning.value = false
        }
    }
    fun start() {
        stop()
        mutableError.value = null
        mutableDevices.value = emptyList()
        try {
            check(adapter?.isEnabled == true) { "Bluetooth is disabled" }
            // Android 10/11 can silently return no BLE results with location off.
            if (Build.VERSION.SDK_INT <= 30) {
                check(context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true) {
                    context.getString(R.string.scan_location_required)
                }
            }
            val scanner = checkNotNull(adapter.bluetoothLeScanner)
            mutableScanning.value = true
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            timeout = scope.launch { delay(20_000); stop() }
        } catch (error: Exception) {
            mutableScanning.value = false
            mutableError.value = error.message
        }
    }
    fun stop() {
        timeout?.cancel(); timeout = null
        if (mutableScanning.value) runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
        mutableScanning.value = false
    }
}
