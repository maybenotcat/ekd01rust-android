package com.maybenotcat.ekd01.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.util.Log
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.maybenotcat.ekd01.protocol.Frame
import com.maybenotcat.ekd01.protocol.Reassembler
import com.maybenotcat.ekd01.protocol.WireProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** One object owns one BluetoothGatt, one operation queue and one reassembler. */
@SuppressLint("MissingPermission")
internal class AndroidGattTransport(
    context: Context,
    private val device: BluetoothDevice,
    private val scope: CoroutineScope,
    private val failure: LinkFailure,
    private val onFrame: suspend (Frame) -> Unit,
    private val onStatus: (ConnectionStatus) -> Unit,
) : DisplayTransport {
    private val context = context.applicationContext
    private val operations = Mutex()
    private val sends = Mutex()
    private val connected = CompletableDeferred<Unit>()
    private val ended = CompletableDeferred<Unit>()
    private val incoming = Channel<ByteArray>(32)
    private val assembler = Reassembler()
    private var request: BluetoothGattCharacteristic? = null
    private var streamCharacteristic: BluetoothGattCharacteristic? = null
    private var streamId = 0
    @Volatile private var mtuPayload = 20
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var closed = false
    @Volatile private var pairing = false
    @Volatile private var completion: Completion? = null
    private val receiver: Job = scope.launch {
        try {
            for (bytes in incoming) assembler.push(bytes)?.let { onFrame(WireProtocol.decode(it)) }
        } catch (error: Exception) {
            if (!closed) {
                onStatus(ConnectionStatus(ConnectionState.FAILED, error.message))
                close()
            }
        } finally { assembler.reset() }
    }

    private enum class Operation { MTU, DISCOVER, DESCRIPTOR, WRITE }
    private data class Completion(val kind: Operation, val uuid: UUID?, val result: CompletableDeferred<Unit>)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(client: BluetoothGatt, status: Int, newState: Int) {
            if (closed || (gatt != null && gatt !== client)) return
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                gatt = client
                connected.complete(Unit)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                Log.w("Ekd01Gatt", "Disconnected: GATT $status")
                val stage = if (pairing) R.string.ble_pairing_ended else R.string.ble_link_ended
                val detail = when (status) {
                    5 -> R.string.ble_auth_failed
                    6 -> R.string.ble_missing_key
                    else -> R.string.ble_status
                }
                val reason = failure.record(context.getString(stage, context.getString(detail, status)))
                connected.completeExceptionally(IllegalStateException(reason))
                completion?.result?.completeExceptionally(IllegalStateException(reason))
                onStatus(ConnectionStatus(ConnectionState.DISCONNECTED, reason))
                close()
            }
        }
        override fun onServicesDiscovered(client: BluetoothGatt, status: Int) = complete(client, Operation.DISCOVER, null, status)
        override fun onMtuChanged(client: BluetoothGatt, mtu: Int, status: Int) {
            if (closed || client !== gatt || completion?.kind != Operation.MTU) return
            mtuPayload = if (status == BluetoothGatt.GATT_SUCCESS) (mtu - 3).coerceIn(20, 244) else 20
            // A rejected exchange keeps mandatory MTU 23; it is not a pairing downgrade.
            complete(client, Operation.MTU, null, BluetoothGatt.GATT_SUCCESS)
        }
        override fun onDescriptorWrite(client: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
            complete(client, Operation.DESCRIPTOR, descriptor.uuid, status)
        override fun onCharacteristicWrite(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
            complete(client, Operation.WRITE, characteristic.uuid, status)
        override fun onCharacteristicChanged(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            notification(client, characteristic, value)
        }
        @Deprecated("Required for Android 10–12")
        override fun onCharacteristicChanged(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val bytes = characteristic.value?.copyOf() ?: return
            notification(client, characteristic, bytes)
        }
    }

    suspend fun connect(consumePairingRequest: () -> Boolean) {
        check(gatt == null && !closed)
        onStatus(ConnectionStatus(ConnectionState.CONNECTING))
        try {
            synchronized(this) {
                check(!closed)
                gatt = requireNotNull(device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE))
            }
            withTimeoutOrNull(20_000) { connected.await() }
                ?: error(failure.record(context.getString(R.string.ble_connect_timeout)))
            val pairingRequested = consumePairingRequest()
            val alreadyBonded = device.bondState == BluetoothDevice.BOND_BONDED
            if (!alreadyBonded) {
                pairing = true
                onStatus(ConnectionStatus(ConnectionState.PAIRING))
                try {
                    withTimeoutOrNull(90_000) { pair(pairingRequested) }
                        ?: error(failure.record(context.getString(R.string.ble_pair_timeout)))
                } finally {
                    pairing = false
                }
            }
            check(!closed)
            execute(Operation.MTU, null) {
                if (!requireGatt().requestMtu(247)) completion?.result?.complete(Unit)
                true
            }
            onStatus(ConnectionStatus(ConnectionState.DISCOVERING))
            execute(Operation.DISCOVER, null) { requireGatt().discoverServices() }
            val service = requireNotNull(requireGatt().getService(WireProtocol.SERVICE)) { "Application protocol v2 is unavailable" }
            request = requireNotNull(service.getCharacteristic(WireProtocol.REQUEST))
            streamCharacteristic = service.getCharacteristic(WireProtocol.STREAM)
            val response = requireNotNull(service.getCharacteristic(WireProtocol.RESPONSE))
            check(requireGatt().setCharacteristicNotification(response, true))
            val cccd = requireNotNull(response.getDescriptor(CCCD))
            execute(Operation.DESCRIPTOR, CCCD, retrySecurity = alreadyBonded) {
                if (Build.VERSION.SDK_INT >= 33) {
                    requireGatt().writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == 0
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    requireGatt().writeDescriptor(cccd)
                }
            }
            onStatus(ConnectionStatus(ConnectionState.READY))
        } catch (error: Exception) {
            close()
            onStatus(ConnectionStatus(ConnectionState.FAILED, failure.reason(error.message)))
            throw error
        }
    }

    private suspend fun pair(pairingRequested: Boolean) {
        var bondReceiver: BroadcastReceiver? = null
        try {
            val bonded = CompletableDeferred<Unit>()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    @Suppress("DEPRECATION")
                    val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    if (changed?.address != device.address) return
                    val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                    // Delivery can lag behind a subsequent pairing attempt.
                    if (state != device.bondState) return
                    Log.d("Ekd01Gatt", "Bond state: $previous -> $state")
                    when (state) {
                        BluetoothDevice.BOND_BONDED -> bonded.complete(Unit)
                        BluetoothDevice.BOND_NONE -> if (previous == BluetoothDevice.BOND_BONDING) bonded.completeExceptionally(
                            IllegalStateException(failure.record(context.getString(R.string.ble_pair_failed)))
                        )
                    }
                }
            }
            bondReceiver = receiver
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            if (device.bondState == BluetoothDevice.BOND_BONDED) bonded.complete(Unit)
            else if (device.bondState != BluetoothDevice.BOND_BONDING) {
                if (!pairingRequested) {
                    error(failure.record(context.getString(R.string.ble_pair_manual)))
                }
                if (!device.createBond() && device.bondState !in listOf(BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_BONDED)) {
                    error(failure.record(context.getString(R.string.ble_pair_start_failed)))
                }
                if (device.bondState == BluetoothDevice.BOND_BONDED) bonded.complete(Unit)
            }
            select<Unit> {
                ended.onAwait { error(failure.record(context.getString(R.string.ble_pair_closed))) }
                bonded.onAwait { }
            }
        } finally {
            bondReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        }
    }

    override suspend fun send(frame: Frame) = sends.withLock {
        check(!closed)
        val characteristic = requireNotNull(request)
        streamId = (streamId + 1) and 0xffff
        // Negotiated ATT size is independent of controller DLE. MTU 23 remains valid.
        for (packet in WireProtocol.fragment(WireProtocol.encode(frame), streamId, mtuPayload)) {
            execute(Operation.WRITE, characteristic.uuid) {
                startWrite(characteristic, packet, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            }
        }
    }

    override fun bulk(active: Boolean) {
        if (!closed) gatt?.requestConnectionPriority(if (active) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
    }

    override suspend fun stream(token: Long, offset: Int, bytes: ByteArray, packets: Int): Int = sends.withLock {
        check(!closed)
        require(token in 1..0xffff_ffffL && offset >= 0 && packets in 1..8 && bytes.isNotEmpty())
        // A bonded phone may cache the older service without the dedicated stream.
        // New firmware also accepts stream Write Commands on the original request.
        val characteristic = requireNotNull(streamCharacteristic ?: request) { "OTA stream characteristic unavailable" }
        var sent = 0
        repeat(packets) {
            if (sent == bytes.size) return@repeat
            val size = minOf(mtuPayload - 8, bytes.size - sent)
            val packet = java.nio.ByteBuffer.allocate(8 + size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putInt(token.toInt()).putInt(offset + sent).put(bytes, sent, size).array()
            // The callback throttles Android's local queue, not a remote ATT response.
            execute(Operation.WRITE, characteristic.uuid) {
                startWrite(characteristic, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            }
            sent += size
        }
        sent
    }

    private fun startWrite(characteristic: BluetoothGattCharacteristic, packet: ByteArray, type: Int): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val status = requireGatt().writeCharacteristic(characteristic, packet, type)
            if (status == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) throw GattWriteBusy("GATT write busy ($status)")
            check(status == BluetoothStatusCodes.SUCCESS) { "GATT write rejected ($status)" }
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = packet
            characteristic.writeType = type
            @Suppress("DEPRECATION")
            if (!requireGatt().writeCharacteristic(characteristic)) throw GattWriteBusy("GATT write not accepted")
        }
        return true
    }

    private suspend fun execute(
        kind: Operation,
        uuid: UUID?,
        retrySecurity: Boolean = false,
        start: () -> Boolean,
    ) = operations.withLock {
        check(!closed)
        val caller = currentCoroutineContext()
        try {
            suspend fun submit() = retryGattWrite {
                caller.ensureActive()
                check(!closed)
                val pending = Completion(kind, uuid, CompletableDeferred())
                completion = pending
                try {
                    check(start()) { "GATT $kind operation was not accepted" }
                    // Keep the queue occupied until the submitted operation settles.
                    withContext(NonCancellable) {
                        withTimeout(10_000) { pending.result.await() }
                    }
                } finally { if (completion === pending) completion = null }
            }
            try {
                submit()
            } catch (error: GattOperationRejected) {
                if (!retrySecurity || closed ||
                    (error.status != BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION &&
                        error.status != BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION)
                ) throw error
                // Retry only a rejected subscription on the same connection.
                delay(1_500)
                submit()
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException &&
                error !is kotlinx.coroutines.TimeoutCancellationException
            ) throw error
            // A late callback must never satisfy a subsequent operation.
            val reason = "GATT $kind/$uuid: ${error.message ?: error.javaClass.simpleName}"
            Log.w("Ekd01Gatt", reason)
            // close() ignores late callbacks, so publish failure before closing.
            if (!closed) onStatus(ConnectionStatus(ConnectionState.FAILED, reason))
            close()
            throw error
        }
        caller.ensureActive()
    }

    private fun complete(client: BluetoothGatt, kind: Operation, uuid: UUID?, status: Int) {
        if (closed || client !== gatt) return
        val pending = completion ?: return
        if (pending.kind != kind || pending.uuid != uuid) return
        if (status == BluetoothGatt.GATT_SUCCESS) pending.result.complete(Unit)
        else if (kind == Operation.WRITE && status == BluetoothGatt.GATT_CONNECTION_CONGESTED)
            pending.result.completeExceptionally(GattWriteBusy("GATT write congested ($status)"))
        else pending.result.completeExceptionally(GattOperationRejected(status))
    }
    private fun notification(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray) {
        if (closed || client !== gatt || characteristic.uuid != WireProtocol.RESPONSE) return
        if (!incoming.trySend(bytes.copyOf()).isSuccess) {
            onStatus(ConnectionStatus(ConnectionState.FAILED, "Notification queue overflow"))
            close()
        }
    }
    private fun requireGatt(): BluetoothGatt = checkNotNull(gatt).also { check(!closed) }
    @Synchronized override fun close() {
        if (closed) return
        closed = true
        ended.complete(Unit)
        connected.cancel()
        completion?.result?.cancel()
        incoming.close()
        receiver.cancel()
        gatt?.let { it.disconnect(); it.close() }
        gatt = null
    }
    private class GattOperationRejected(val status: Int) :
        IllegalStateException("GATT operation failed ($status)")

    private companion object { val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb") }
}
