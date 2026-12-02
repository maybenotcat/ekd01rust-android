package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.Telemetry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryFlowsTest {
    private val id = ProfileId("display-a")
    private fun sample(tick: Int, speed: Int = 2530): Telemetry {
        val bytes = ByteArray(56)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            .put(0, 1.toByte()).put(1, 1.toByte()).putInt(4, 1).putInt(8, tick).putShort(12, speed.toShort())
        return Telemetry.decode(bytes)
    }
    private fun snapshot(tick: Int, received: Long, speed: Int = 2530) = DeviceSnapshot(
        connection = ConnectionStatus(ConnectionState.READY), telemetry = sample(tick, speed), receivedMillis = received)

    @Test fun packetRenewalDoesNotRedrawIdenticalValuesButStillExpiresWithoutPackets() = runTest {
        val packets = MutableStateFlow(mapOf(id to snapshot(1, 0)))
        val values = mutableListOf<Telemetry?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            packets.liveTelemetry(id) { testScheduler.currentTime }.collect { values += it }
        }
        assertEquals(1, values.size)
        advanceTimeBy(250)
        packets.value = mapOf(id to snapshot(2, 250))
        runCurrent()
        assertEquals(1, values.size)
        advanceTimeBy(3000); runCurrent()
        assertEquals(1, values.size)
        advanceTimeBy(1); runCurrent()
        assertEquals(2, values.size)
        assertNull(values.last())
        packets.value = mapOf(id to snapshot(3, testScheduler.currentTime, 3000))
        runCurrent()
        assertEquals(30.0, values.last()!!.speedKmh!!, .001)
    }

    @Test fun otherProfilesCannotRenewFreshnessAndDisconnectClearsValuesImmediately() = runTest {
        val packets = MutableStateFlow(mapOf(id to snapshot(1, 0)))
        val values = mutableListOf<Telemetry?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            packets.liveTelemetry(id) { testScheduler.currentTime }.collect { values += it }
        }
        advanceTimeBy(2000)
        packets.value = packets.value + (ProfileId("display-b") to snapshot(2, 2000))
        runCurrent()
        advanceTimeBy(1001); runCurrent()
        assertNull(values.last())
        packets.value = mapOf(id to snapshot(3, testScheduler.currentTime))
        runCurrent()
        assertNotNull(values.last())
        packets.value = mapOf(id to packets.value.getValue(id).copy(connection = ConnectionStatus(ConnectionState.DISCONNECTED)))
        runCurrent()
        assertNull(values.last())
    }

    @Test fun navigationIgnoresPacketTicksAndMeasurementsButObservesConnectionChanges() = runTest {
        val packets = MutableStateFlow(mapOf(id to snapshot(1, 0)))
        val values = mutableListOf<Map<ProfileId, DeviceSnapshot>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            packets.navigationSnapshots().collect { values += it }
        }
        repeat(40) { packets.value = mapOf(id to snapshot(it + 2, it * 250L, 3000 + it)) }
        runCurrent()
        assertEquals(1, values.size)
        assertNull(values.single().getValue(id).telemetry)
        packets.value = mapOf(id to snapshot(50, 10000).copy(connection = ConnectionStatus(ConnectionState.DISCONNECTED)))
        runCurrent()
        assertEquals(2, values.size)
    }
}
