package com.maybenotcat.ekd01.device

import com.maybenotcat.ekd01.protocol.Telemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/** Navigation observes connection/identity changes, not four packets per second. */
fun Flow<Map<ProfileId, DeviceSnapshot>>.navigationSnapshots(): Flow<Map<ProfileId, DeviceSnapshot>> =
    map { snapshots -> snapshots.mapValues { (_, snapshot) -> snapshot.copy(telemetry = null, receivedMillis = 0) } }
        .distinctUntilChanged()

/** Freshness expires even when packets stop. A fresh packet renews the deadline
 * without forcing Compose to redraw unchanged values or run its own timer. */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<Map<ProfileId, DeviceSnapshot>>.liveTelemetry(
    profile: ProfileId,
    nowMillis: () -> Long,
): Flow<Telemetry?> = map { it[profile] }.distinctUntilChanged().transformLatest { snapshot ->
    val now = nowMillis()
    if (snapshot == null || snapshot.telemetry == null || !snapshot.fresh(now)) {
        emit(null)
    } else {
        emit(snapshot.telemetry)
        delay(3001 - (now - snapshot.receivedMillis))
        emit(null)
    }
}.distinctUntilChanged { previous, next ->
    // The device tick is transport metadata, not a displayed measurement.
    previous?.copy(deviceTick = 0) == next?.copy(deviceTick = 0)
}
